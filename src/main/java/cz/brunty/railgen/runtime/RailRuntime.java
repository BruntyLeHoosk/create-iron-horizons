package cz.brunty.railgen.runtime;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.simibubi.create.content.trains.station.GlobalStation;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.ITrackBlock;
import com.simibubi.create.content.trains.track.TrackPropagator;

import cz.brunty.railgen.CreateRailgen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.common.world.chunk.ForcedChunkManager;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Builds Create's track graph for generated track once its chunk is loaded. Track that crosses a chunk border is
 * joined the first time both chunks are loaded together; every chunk remembers which neighbours it has been joined
 * with, so a border missed once is repaired the next time both sides are loaded.
 */
public final class RailRuntime {

	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");
	private static final int CHUNKS_PER_TICK = 16;
	private static final long TICK_BUDGET_NANOS = 8_000_000;
	private static final int NAMING_ATTEMPTS = 1200;
	private static final long SLOW_MILLIS = 50;
	/** Air kept above the bottom of the track for trains, as the generator clears it. */
	private static final int TRACK_CLEARANCE = 5;
	/** Create's default name for a station that nobody has named yet. */
	private static final String DEFAULT_STATION_NAME = "Track Station";

	private static final ArrayDeque<Long> queue = new ArrayDeque<>();
	private static final Set<Long> queued = new HashSet<>();
	private static final List<PendingName> naming = new ArrayList<>();
	/** Chunks that must put track back beside a neighbour that is not loaded yet; they are tried again now and then. */
	private static final Set<Long> waiting = new HashSet<>();
	private static final int WAITING_RETRY_TICKS = 40;
	/**
	 * Block changes that reach the clients but no neighbour: notifying a neighbour in a chunk that is not loaded yet
	 * makes the server generate that chunk on the spot, on its own thread, which takes seconds while the world is being
	 * generated.
	 */
	private static final int LOCAL_UPDATE = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

	private record PendingName(long chunk, BlockPos pos, String name, int[] attempts) {}

	private RailRuntime() {}

	/** Opens the record of graphed chunks while the level is new, so that a new world's record is complete. */
	public static void onLevelLoad(LevelEvent.Load event) {
		if (event.getLevel() instanceof ServerLevel level && level.dimension() == Level.OVERWORLD)
			GraphedChunks.of(level);
	}

	public static void onChunkLoad(ChunkEvent.Load event) {
		if (!(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD)
			return;
		if (!(event.getChunk() instanceof LevelChunk chunk) || !chunk.hasData(CreateRailgen.RAIL_CHUNK))
			return;
		long key = chunk.getPos().toLong();
		if (queued.add(key))
			queue.add(key);
	}

	public static void onLevelTick(LevelTickEvent.Post event) {
		if (!(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD)
			return;
		if (!waiting.isEmpty() && level.getGameTime() % WAITING_RETRY_TICKS == 0) {
			for (long key : waiting)
				if (queued.add(key))
					queue.add(key);
			waiting.clear();
		}
		long deadline = System.nanoTime() + TICK_BUDGET_NANOS;
		for (int done = 0; done < CHUNKS_PER_TICK && !queue.isEmpty() && System.nanoTime() < deadline; done++) {
			long key = queue.poll();
			queued.remove(key);
			try {
				process(level, new ChunkPos(key));
			} catch (RuntimeException e) {
				LOGGER.error("Failed to connect the generated track in chunk {}", new ChunkPos(key), e);
			}
		}
		nameStations(level);
	}

	public static void onServerStopped(ServerStoppedEvent event) {
		queue.clear();
		queued.clear();
		naming.clear();
		waiting.clear();
	}

	/** Chunks queued to join the graph, chunks waiting for a neighbour, and stations waiting for their names. */
	public static int[] load() {
		return new int[] { queue.size(), waiting.size(), naming.size() };
	}

	/**
	 * No chunk is queued to be connected and no station in a ticking chunk is waiting for its name. Chunks waiting
	 * for a neighbour do not count: that neighbour may never be loaded.
	 */
	public static boolean idle(ServerLevel level) {
		return queue.isEmpty() && (!ticksBlockEntities(level) || naming.stream().noneMatch(p -> level
			.shouldTickBlocksAt(p.chunk)));
	}

	/**
	 * Whether the level ticks block entities: without players it stops 300 ticks after the last one left, unless a
	 * chunk is forced. This errs on the side of waiting during those 300 ticks.
	 */
	private static boolean ticksBlockEntities(ServerLevel level) {
		return !level.players().isEmpty() || ForcedChunkManager.hasForcedChunks(level);
	}

	private static void process(ServerLevel level, ChunkPos pos) {
		LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
		if (chunk == null)
			return;
		RailChunkData data = chunk.getExistingDataOrNull(CreateRailgen.RAIL_CHUNK);
		if (data == null)
			return;
		GraphedChunks graphed = GraphedChunks.of(level);
		// a world from before the record: the chunk's own word is all there is
		if (!graphed.complete() && data.propagated())
			graphed.add(pos.toLong());
		// a chunk that says it is on the graph but is not recorded was saved after the graph, before a crash: join again
		if (!graphed.contains(pos.toLong())) {
			long started = System.nanoTime();
			if (!restoreTrack(level, chunk, data)) {
				waiting.add(pos.toLong());
				return;
			}
			sweepGauge(level, chunk, data);
			PropagationGuard.run(level, () -> {
				for (long start : data.starts())
					addRail(level, BlockPos.of(start));
			});
			if (!data.propagated()) {
				chunk.setData(CreateRailgen.RAIL_CHUNK, data.withPropagated());
				chunk.setUnsaved(true);
			}
			graphed.add(pos.toLong());
			long millis = (System.nanoTime() - started) / 1_000_000;
			if (millis > SLOW_MILLIS)
				LOGGER.warn("Connecting the track of chunk {} to Create's graph took {} ms", pos, millis);
		}
		queueNames(pos, data);
	}

	/**
	 * Neighbouring chunks may run their features after this chunk built its track, and a boulder or a tree of theirs
	 * can land on it. A chunk is loaded only once all its neighbours have finished their features, so whatever they
	 * built over the track is final by then: track blocks they replaced are put back, and anything left standing on
	 * the track is cleared. Nothing of the network's own stands within the clearance right above a track block.
	 *
	 * <p>Placing track makes Create look at the blocks beside it for girders, so a track block is put back only once
	 * the chunks beside it are loaded; until then nothing is changed and false is returned.
	 */
	private static boolean restoreTrack(ServerLevel level, LevelChunk chunk, RailChunkData data) {
		List<CompoundTag> missing = new ArrayList<>();
		for (CompoundTag record : data.track()) {
			BlockPos pos = BlockPos.of(record.getLong("pos"));
			if (!chunk.getBlockState(pos).equals(stateOf(record)))
				missing.add(record);
		}
		for (CompoundTag record : missing) {
			BlockPos pos = BlockPos.of(record.getLong("pos"));
			for (Direction side : Direction.Plane.HORIZONTAL) {
				BlockPos beside = pos.relative(side);
				if (level.getChunkSource().getChunkNow(beside.getX() >> 4, beside.getZ() >> 4) == null)
					return false;
			}
		}
		int restored = 0;
		for (CompoundTag record : missing) {
			BlockPos pos = BlockPos.of(record.getLong("pos"));
			BlockState want = stateOf(record);
			level.setBlock(pos, want, LOCAL_UPDATE);
			// placing track schedules Create's own graph update, which would walk into unloaded chunks unguarded
			level.getBlockTicks().clearArea(new BoundingBox(pos));
			if (record.contains("be") && level.getBlockEntity(pos) instanceof BlockEntity be) {
				be.loadWithComponents(record.getCompound("be"), level.registryAccess());
				be.setChanged();
				level.sendBlockUpdated(pos, want, want, Block.UPDATE_CLIENTS);
			}
			restored++;
		}
		BlockPos.MutableBlockPos above = new BlockPos.MutableBlockPos();
		for (CompoundTag record : data.track()) {
			BlockPos pos = BlockPos.of(record.getLong("pos"));
			for (int dy = 1; dy <= TRACK_CLEARANCE; dy++) {
				BlockState state = chunk.getBlockState(above.setWithOffset(pos, 0, dy, 0));
				if (!state.isAir() && state.getFluidState().isEmpty()) {
					level.setBlock(above, Blocks.AIR.defaultBlockState(), LOCAL_UPDATE);
					restored++;
				}
			}
		}
		if (restored > 0)
			LOGGER.info("Put back the track of chunk {} where neighbouring features had built over it ({} blocks)",
				chunk.getPos(), restored);
		return true;
	}

	private static BlockState stateOf(CompoundTag record) {
		return NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), record.getCompound("state"));
	}

	/**
	 * Neighbouring chunks finish their own features after this chunk built its track, and their trees can reach into
	 * the cleared gauge; by the time a chunk is loaded all of them are done, so plants are cleared once more.
	 */
	private static void sweepGauge(ServerLevel level, LevelChunk chunk, RailChunkData data) {
		BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
		for (int column : data.gauge()) {
			int x = chunk.getPos().getMinBlockX() + RailChunkData.gaugeX(column);
			int z = chunk.getPos().getMinBlockZ() + RailChunkData.gaugeZ(column);
			int y = RailChunkData.gaugeY(column);
			for (int yy = y; yy <= y + RailChunkData.gaugeHeight(column); yy++) {
				BlockState state = chunk.getBlockState(at.set(x, yy, z));
				if (state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS) || state.is(Blocks.VINE)
					|| state.canBeReplaced() && state.getFluidState().isEmpty() && !state.isAir())
					level.setBlock(at, Blocks.AIR.defaultBlockState(), LOCAL_UPDATE);
			}
		}
	}

	private static void addRail(ServerLevel level, BlockPos at) {
		BlockState state = level.getBlockState(at);
		if (state.getBlock() instanceof ITrackBlock)
			TrackPropagator.onRailAdded(level, at, state);
	}

	private static void queueNames(ChunkPos pos, RailChunkData data) {
		for (RailChunkData.Station station : data.stations()) {
			BlockPos at = BlockPos.of(station.pos());
			if (naming.stream().noneMatch(p -> p.pos.equals(at)))
				naming.add(new PendingName(pos.toLong(), at, station.name(), new int[1]));
		}
	}

	/** Create registers a station on the graph a tick after its block entity finds the track; name it then. */
	private static void nameStations(ServerLevel level) {
		if (naming.isEmpty() || !ticksBlockEntities(level))
			return;
		for (Iterator<PendingName> it = naming.iterator(); it.hasNext(); ) {
			PendingName pending = it.next();
			ChunkPos cp = new ChunkPos(pending.chunk);
			LevelChunk chunk = level.getChunkSource().getChunkNow(cp.x, cp.z);
			if (chunk == null) {
				it.remove();
				continue;
			}
			// block entities of chunks at the edge of the loaded area do not tick, so the station cannot register
			if (!level.shouldTickBlocksAt(cp.toLong()))
				continue;
			if (++pending.attempts[0] > NAMING_ATTEMPTS) {
				LOGGER.warn("Station at {} did not join the track graph; it keeps Create's default name", pending.pos);
				it.remove();
				continue;
			}
			if (!(level.getBlockEntity(pending.pos) instanceof StationBlockEntity station)) {
				LOGGER.warn("Expected a station at {} but found {}", pending.pos, level.getBlockState(pending.pos));
				it.remove();
				continue;
			}
			GlobalStation global = station.getStation();
			if (global == null)
				continue;
			// a station somebody already renamed keeps its name
			if (DEFAULT_STATION_NAME.equals(global.name) && !station.updateName(pending.name))
				continue;
			RailChunkData data = chunk.getExistingDataOrNull(CreateRailgen.RAIL_CHUNK);
			if (data != null) {
				chunk.setData(CreateRailgen.RAIL_CHUNK, data.withStationNamed(pending.pos.asLong()));
				chunk.setUnsaved(true);
			}
			it.remove();
		}
	}
}
