package cz.brunty.railgen.runtime;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.station.GlobalStation;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.ITrackBlock;
import com.simibubi.create.content.trains.track.TrackPropagator;

import cz.brunty.railgen.CreateRailgen;
import cz.brunty.railgen.plan.HubPlan;
import cz.brunty.railgen.plan.NetworkPlan;
import cz.brunty.railgen.world.Plans;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.world.chunk.ForcedChunkManager;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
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
	/** Stations waiting to join the graph, by their position, so that they can be named. */
	private static final Map<BlockPos, PendingName> naming = new HashMap<>();
	/** Chunks whose stations are looked up in the plan, as their data does not list them all; once per run. */
	private static final Set<Long> lookedUp = new HashSet<>();
	private static final Map<Long, CompletableFuture<List<RailChunkData.Station>>> lookups = new HashMap<>();
	/**
	 * Chunks that must put track back, or clear a block entity out of the gauge, beside a neighbour that is not loaded
	 * yet; they are tried again now and then.
	 */
	private static final Set<Long> waiting = new HashSet<>();
	/** Chunks whose track waits for the chunks on the graph beside it, which were asked for; tried again with those. */
	private static final Set<Long> asked = new HashSet<>();
	private static final int WAITING_RETRY_TICKS = 40;
	/**
	 * Block changes that reach the clients but no neighbour: notifying a neighbour in a chunk that is not loaded yet
	 * makes the server generate that chunk on the spot, on its own thread, which takes seconds while the world is being
	 * generated.
	 */
	private static final int LOCAL_UPDATE = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
	/** Leaves measure their distance to a trunk again this many ticks after a neighbour changed, as vanilla's do. */
	private static final int LEAVES_DELAY = 1;
	/** TerraFirmaCraft looks this far around a block for a beam that supports it. */
	private static final int SUPPORT_RANGE = 4;

	private record PendingName(long chunk, String name, int[] attempts) {}

	/**
	 * Create had no graph when the server started, in a world whose record cannot tell whether any track had joined
	 * one: the first chunk that says it had decides.
	 */
	private static boolean graphMaybeLost;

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
		if (level.getGameTime() % WAITING_RETRY_TICKS == 0)
			for (Set<Long> retried : List.of(waiting, asked)) {
				for (long key : retried)
					if (queued.add(key))
						queue.add(key);
				retried.clear();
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
		PropagationGuard.settle(level);
		takeLookups(level);
		nameStations(level);
	}

	public static void onServerStopped(ServerStoppedEvent event) {
		queue.clear();
		queued.clear();
		naming.clear();
		lookedUp.clear();
		lookups.clear();
		waiting.clear();
		asked.clear();
		graphMaybeLost = false;
		PropagationGuard.clear();
	}

	/**
	 * Create's track data can be lost on its own, deleted or reset while this mod's word that chunks have joined the
	 * graph survives; their track would then never join again. Before the first tick, Create's graphs are what it
	 * saved: if it has none while chunks count as joined, it lost them. Where the record is older than the world's
	 * track, the first chunk that says it has joined decides.
	 */
	public static void onServerStarted(ServerStartedEvent event) {
		ServerLevel level = event.getServer().overworld();
		if (!Create.RAILWAYS.trackNetworks.isEmpty())
			return;
		GraphedChunks graphed = GraphedChunks.of(level);
		if (graphed.listsAny())
			graphLost(level, "Chunks count");
		else
			graphMaybeLost = !graphed.complete();
	}

	private static void graphLost(ServerLevel level, String joined) {
		int[] forgotten = regraph(level);
		LOGGER.warn("{} as joined to Create's track graph, and Create has no graph: its track data was lost or reset. "
			+ "The generated track joins it again, {} chunks now and the others as they load", joined, forgotten[1]);
	}

	/**
	 * A walk cut the chunk's track off where it was joined to its neighbours: the chunk joins again, now if it is
	 * loaded, else once it is, which it is asked for.
	 */
	static void rejoin(ServerLevel level, long chunk) {
		GraphedChunks.of(level).cut(chunk);
		if (level.getChunkSource().getChunkNow(ChunkPos.getX(chunk), ChunkPos.getZ(chunk)) == null)
			PropagationGuard.ask(level, chunk);
		else if (queued.add(chunk))
			queue.add(chunk);
	}

	/**
	 * Forgets which chunks have joined Create's graph, so that all generated track joins it again: the chunks loaded
	 * now within the next ticks, the others when they are next loaded. Where the track is on the graph already, Create
	 * takes its nodes out and puts them back: a train there loses the track and a station its place on the graph, and
	 * both find them again within seconds. Returns how many chunks were forgotten and how many of them are loaded.
	 */
	public static int[] regraph(ServerLevel level) {
		long[] forgotten = GraphedChunks.of(level).forget();
		int loaded = 0;
		for (long key : forgotten)
			if (level.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key)) != null) {
				loaded++;
				if (queued.add(key))
					queue.add(key);
			}
		return new int[] { forgotten.length, loaded };
	}

	/** Chunks queued to join the graph, chunks waiting for a neighbour, and stations waiting for their names. */
	public static int[] load() {
		return new int[] { queue.size(), waiting.size(), naming.size() };
	}

	/**
	 * No chunk is queued to be connected or waits for the chunks it asked for, and no station in a ticking chunk is
	 * waiting for its name. Chunks waiting for a neighbour to put track back beside do not count: that neighbour may
	 * never be loaded.
	 */
	public static boolean idle(ServerLevel level) {
		return queue.isEmpty() && asked.isEmpty() && lookups.isEmpty() && !PropagationGuard.settling()
			&& (!ticksBlockEntities(level) || naming.values().stream().noneMatch(p -> level
				.shouldTickBlocksAt(p.chunk)));
	}

	/**
	 * Whether the level ticks block entities: without players it stops 300 ticks after the last one left, unless a
	 * chunk is forced. This errs on the side of waiting during those 300 ticks.
	 */
	public static boolean ticksBlockEntities(ServerLevel level) {
		return !level.players().isEmpty() || ForcedChunkManager.hasForcedChunks(level);
	}

	private static void process(ServerLevel level, ChunkPos pos) {
		LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
		if (chunk == null)
			return;
		RailChunkData data = chunk.getExistingDataOrNull(CreateRailgen.RAIL_CHUNK);
		if (data == null)
			return;
		if (data.onlyWorks()) {
			restoreWorks(level, chunk, data);
			chunk.removeData(CreateRailgen.RAIL_CHUNK);
			chunk.setUnsaved(true);
			return;
		}
		GraphedChunks graphed = GraphedChunks.of(level);
		if (graphMaybeLost && data.propagated() && !data.starts().isEmpty() && !graphed.contains(pos.toLong())) {
			graphMaybeLost = false;
			graphLost(level, "Chunk " + pos + " counts");
		}
		// a world from before the record: the chunk's own word is all there is
		if (!graphed.complete() && data.propagated() && !graphed.mustRejoin(pos.toLong()))
			graphed.add(pos.toLong());
		// a chunk that says it is on the graph but is not recorded was saved after the graph, before a crash; one that
		// is recorded but does not say so lost its own save: join again
		if (!graphed.contains(pos.toLong()) || !data.propagated()) {
			if (!PropagationGuard.neighboursReady(level, pos)) {
				asked.add(pos.toLong());
				return;
			}
			long started = System.nanoTime();
			// only before the first join: after it the world is the players', who may have taken track away
			if (!data.propagated()) {
				if (!restoreTrack(level, chunk, data)) {
					waiting.add(pos.toLong());
					return;
				}
				restoreWorks(level, chunk, data);
				if (!sweepGauge(level, chunk, data)) {
					waiting.add(pos.toLong());
					return;
				}
			}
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
		queueNames(chunk, data);
		lookUpStations(level, chunk, data);
	}

	/**
	 * Neighbouring chunks may run their features after this chunk built its track, and a boulder or a tree of theirs
	 * can land on it. A chunk is loaded only once all its neighbours have finished their features, so whatever they
	 * built over the track is final by then: track blocks they replaced are put back, and anything left standing on
	 * the track is cleared. Nothing of the network's own stands within the clearance right above a track block.
	 *
	 * <p>Placing track makes Create look at the blocks beside it for girders, so a track block is put back only once
	 * the chunks beside it are loaded; until then nothing is changed and false is returned. False is returned too while
	 * a block with a block entity above the track waits for the chunks it has the level look into.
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
		boolean cleared = true;
		BlockPos.MutableBlockPos above = new BlockPos.MutableBlockPos();
		for (CompoundTag record : data.track()) {
			BlockPos pos = BlockPos.of(record.getLong("pos"));
			for (int dy = 1; dy <= TRACK_CLEARANCE; dy++) {
				BlockState state = chunk.getBlockState(above.setWithOffset(pos, 0, dy, 0));
				if (state.isAir() || !state.getFluidState().isEmpty())
					continue;
				if (!entityRemovable(level, state, pos.getX(), pos.getZ())) {
					cleared = false;
					continue;
				}
				level.setBlock(above, Blocks.AIR.defaultBlockState(), LOCAL_UPDATE);
				restored++;
			}
		}
		if (restored > 0)
			LOGGER.info("Put back the track of chunk {} where neighbouring features had built over it ({} blocks)",
				chunk.getPos(), restored);
		return cleared;
	}

	/**
	 * A neighbouring chunk can also carve away what this chunk built: with a lake, or with the hollow around a
	 * ruined portal, which is built whole from the chunk of its middle. What the generator built in the columns of
	 * the formation and is gone is put back, the blocks of a column from the bottom up, so that the bed lies under the
	 * track again and a bridge has its deck and its railing. Like the track, this is done before the chunk first
	 * joins the graph.
	 */
	private static void restoreWorks(ServerLevel level, LevelChunk chunk, RailChunkData data) {
		RailChunkData.Works works = data.works();
		List<BlockState> states = works.blockStates();
		BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
		int restored = 0;
		for (long run : works.runs()) {
			BlockState built = states.get(RailChunkData.runState(run));
			// a block of a mod that is gone
			if (built.isAir())
				continue;
			int x = chunk.getPos().getMinBlockX() + RailChunkData.runX(run);
			int z = chunk.getPos().getMinBlockZ() + RailChunkData.runZ(run);
			int bottom = RailChunkData.runY(run);
			BlockState below = chunk.getBlockState(at.set(x, bottom - 1, z));
			for (int y = bottom; y < bottom + RailChunkData.runLength(run); y++) {
				BlockState now = chunk.getBlockState(at.set(x, y, z));
				BlockState mended = mend(built, now, below);
				if (mended != null) {
					BlockPos pos = at.immutable();
					// a railing post put back joins the posts beside it, and they join it, once those are loaded
					if (!besideLoaded(level, pos))
						level.setBlock(pos, mended, LOCAL_UPDATE);
					else if (supportsLoaded(level, x, z))
						level.setBlock(pos, Block.updateFromNeighbourShapes(mended, level, pos), Block.UPDATE_CLIENTS);
					else
						joinQuietly(level, pos, Block.updateFromNeighbourShapes(mended, level, pos));
					restored++;
				}
				below = mended != null ? mended : now;
			}
		}
		if (restored > 0)
			LOGGER.info("Put back the works of chunk {} where a neighbouring chunk had carved them away ({} blocks)",
				chunk.getPos(), restored);
	}

	private static boolean besideLoaded(ServerLevel level, BlockPos pos) {
		for (Direction direction : Direction.Plane.HORIZONTAL)
			if (!level.hasChunkAt(pos.relative(direction)))
				return false;
		return true;
	}

	/**
	 * Puts a block back where telling the blocks beside it could set TerraFirmaCraft's ground sliding: only the walls,
	 * fences and bars beside it are told, which join it.
	 */
	private static void joinQuietly(ServerLevel level, BlockPos pos, BlockState state) {
		level.setBlock(pos, state, LOCAL_UPDATE);
		for (Direction direction : Direction.Plane.HORIZONTAL) {
			BlockPos beside = pos.relative(direction);
			BlockState was = level.getBlockState(beside);
			if (!(was.getBlock() instanceof WallBlock) && !(was.getBlock() instanceof CrossCollisionBlock))
				continue;
			BlockState joined = was.updateShape(direction.getOpposite(), state, level, beside, pos);
			if (joined != was)
				level.setBlock(beside, joined, LOCAL_UPDATE);
		}
	}

	/**
	 * Whether a block of this column can change and tell the blocks beside it without TerraFirmaCraft waiting for a
	 * chunk. Ground that is told may slide, and before it does TerraFirmaCraft looks for a support beam around it,
	 * through the level, which waits for a chunk that is not loaded; a plant that gives way beside the block tells the
	 * ground a block farther.
	 */
	public static boolean supportsLoaded(ServerLevel level, int x, int z) {
		if (!ModList.get().isLoaded("tfc"))
			return true;
		return loadedWithin(level, x, z, 2 + SUPPORT_RANGE);
	}

	/**
	 * Whether a block of this column can go without the level waiting for a chunk. A block entity that goes has the
	 * level look at the blocks beside its block and one beyond, as a comparator may read it; the chunks there that
	 * are not loaded are asked for, so that it can go soon.
	 */
	private static boolean entityRemovable(ServerLevel level, BlockState state, int x, int z) {
		if (!state.hasBlockEntity() || loadedWithin(level, x, z, 2))
			return true;
		for (int cx = (x - 2) >> 4; cx <= (x + 2) >> 4; cx++)
			for (int cz = (z - 2) >> 4; cz <= (z + 2) >> 4; cz++)
				if (level.getChunkSource().getChunkNow(cx, cz) == null)
					PropagationGuard.ask(level, ChunkPos.asLong(cx, cz));
		return false;
	}

	private static boolean loadedWithin(ServerLevel level, int x, int z, int reach) {
		for (int cx = (x - reach) >> 4; cx <= (x + reach) >> 4; cx++)
			for (int cz = (z - reach) >> 4; cz <= (z + reach) >> 4; cz++)
				if (level.getChunkSource().getChunkNow(cx, cz) == null)
					return false;
		return true;
	}

	/**
	 * What to put in the place of a block the generator built, where {@code now} stands on {@code below}, or null to
	 * leave it: a block that no longer blocks motion was carved away and is put back, while whatever solid stands in
	 * its place stays, be it an ore or the netherrack around a ruined portal. Gravel and sand that would fall into a
	 * hollow carved under them, put back or still there, give way to tuff: the generator's record holds none that it
	 * laid over a hollow itself.
	 */
	public static BlockState mend(BlockState built, BlockState now, BlockState below) {
		boolean falls = built.getBlock() instanceof Fallable && !below.blocksMotion();
		if (now.blocksMotion() && !(falls && now == built))
			return null;
		return falls ? Blocks.TUFF.defaultBlockState() : built;
	}

	private static BlockState stateOf(CompoundTag record) {
		return NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), record.getCompound("state"));
	}

	/**
	 * Neighbouring chunks finish their own features after this chunk built its track, and their trees and cave
	 * decorations can reach into the cleared gauge; by the time a chunk is loaded all of them are done, so what they
	 * put there is cleared once more. This happens before the track first joins the graph, so nobody has built there.
	 *
	 * <p>A block with a block entity is cleared only once the chunks it has the level look into are loaded; until then
	 * it stays and false is returned. None of the game's own blocks cleared here has one; TerraFirmaCraft's berry
	 * bushes have.
	 */
	private static boolean sweepGauge(ServerLevel level, LevelChunk chunk, RailChunkData data) {
		boolean swept = true;
		BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
		for (int column : data.gauge()) {
			int x = chunk.getPos().getMinBlockX() + RailChunkData.gaugeX(column);
			int z = chunk.getPos().getMinBlockZ() + RailChunkData.gaugeZ(column);
			int y = RailChunkData.gaugeY(column);
			int top = y + RailChunkData.gaugeHeight(column);
			for (int yy = y; yy <= top; yy++) {
				BlockState state = chunk.getBlockState(at.set(x, yy, z));
				if (!overgrowth(state))
					continue;
				if (!entityRemovable(level, state, x, z)) {
					swept = false;
					continue;
				}
				level.setBlock(at, state.getFluidState().createLegacyBlock(), LOCAL_UPDATE);
				if (state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS))
					wakeLeaves(level, at.immutable());
			}
			// the rest of a boulder cut off there, which would come down on the track when something stirs it
			for (int yy = top + 1; chunk.getBlockState(at.set(x, yy, z)).is(LOOSE); yy++)
				level.setBlock(at, Blocks.AIR.defaultBlockState(), LOCAL_UPDATE);
		}
		return swept;
	}

	/**
	 * Has the leaves beside a removed block of a tree measure their distance to a trunk again, which the local update
	 * does not ask of them: a block tick each, which runs when their chunk ticks and so loads nothing. Ticks can only
	 * be scheduled into loaded chunks.
	 */
	private static void wakeLeaves(ServerLevel level, BlockPos removed) {
		for (Direction direction : Direction.values()) {
			BlockPos pos = removed.relative(direction);
			if (level.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(pos.getX()),
				SectionPos.blockToSectionCoord(pos.getZ())) == null)
				continue;
			BlockState state = level.getBlockState(pos);
			if (state.getBlock() instanceof LeavesBlock)
				level.scheduleTick(pos, state.getBlock(), LEAVES_DELAY);
		}
	}

	/**
	 * What the features of other mods leave in the gauge from a neighbouring chunk, which is none of the works' own
	 * blocks: of TerraFirmaCraft its plants, bushes and stunted trees, what lies loose on its ground, the rock and
	 * the cobble of its boulders and sea stacks, and the spikes of its caves.
	 */
	private static final TagKey<Block> OVERGROWTH = TagKey.create(Registries.BLOCK, CreateRailgen.id("overgrowth"));
	/** TerraFirmaCraft's ground that slides and falls once it is told of a change beside it. */
	private static final TagKey<Block> LOOSE = TagKey.create(Registries.BLOCK,
		ResourceLocation.fromNamespaceAndPath("tfc", "can_landslide"));

	/**
	 * Whether a block in the gauge grew there from a neighbouring chunk: trees with their mangrove roots, cocoa pods
	 * and the moss on them, the dirt that trees lay under their trunks, huge mushrooms, forest rocks, ice spikes and
	 * icebergs, dripstone, and plants, those a train would hit too: big dripleaf, azalea bushes and bamboo; and what
	 * the like of other mods is. Water they stood in stays.
	 */
	public static boolean overgrowth(BlockState state) {
		return state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS) || state.is(Blocks.VINE) || state.is(Blocks.COCOA)
			|| state.is(Blocks.MANGROVE_ROOTS) || state.is(Blocks.MUDDY_MANGROVE_ROOTS) || state.is(Blocks.MOSS_CARPET)
			|| state.is(Blocks.RED_MUSHROOM_BLOCK) || state.is(Blocks.BROWN_MUSHROOM_BLOCK)
			|| state.is(Blocks.MUSHROOM_STEM) || state.is(Blocks.MOSSY_COBBLESTONE) || state.is(Blocks.PACKED_ICE)
			|| state.is(Blocks.BLUE_ICE)
			|| state.is(Blocks.DRIPSTONE_BLOCK) || state.is(Blocks.POINTED_DRIPSTONE)
			|| state.is(Blocks.BIG_DRIPLEAF) || state.is(Blocks.BIG_DRIPLEAF_STEM) || state.is(Blocks.AZALEA)
			|| state.is(Blocks.FLOWERING_AZALEA) || state.is(Blocks.BAMBOO) || state.is(Blocks.DIRT)
			|| state.is(Blocks.ROOTED_DIRT) || state.is(Blocks.COARSE_DIRT) || state.is(OVERGROWTH)
			|| state.canBeReplaced() && state.getFluidState().isEmpty() && !state.isAir();
	}

	private static void addRail(ServerLevel level, BlockPos at) {
		BlockState state = level.getBlockState(at);
		if (state.getBlock() instanceof ITrackBlock)
			TrackPropagator.onRailAdded(level, at, state);
	}

	/**
	 * Has the chunk's stations named, every time the chunk is loaded: Create keeps a station's name only in its graph,
	 * and a station that joins the graph anew, after a crash lost the graph's last minutes or after {@link #regraph},
	 * is back to the default name. A station that has a name of its own by now needs nothing.
	 */
	private static void queueNames(LevelChunk chunk, RailChunkData data) {
		for (RailChunkData.Station station : data.stations()) {
			BlockPos at = BlockPos.of(station.pos());
			if (chunk.getBlockEntity(at) instanceof StationBlockEntity be && be.getStation() != null
				&& !DEFAULT_STATION_NAME.equals(be.getStation().name))
				continue;
			naming.putIfAbsent(at, new PendingName(chunk.getPos().toLong(), station.name(), new int[1]));
		}
	}

	/**
	 * Looks up the stations of a chunk in the plan once its data does not list all its stations, as version 0.1.0 left
	 * it, so that they get their names back after Create lost them. A station somebody built there stays unlisted.
	 */
	private static void lookUpStations(ServerLevel level, LevelChunk chunk, RailChunkData data) {
		long key = chunk.getPos().toLong();
		NetworkPlan plan = Plans.get(level);
		if (plan == null || lookedUp.contains(key))
			return;
		boolean unlisted = false;
		for (BlockEntity be : chunk.getBlockEntities().values())
			if (be instanceof StationBlockEntity && data.stations().stream().noneMatch(s -> s.pos() == be.getBlockPos()
				.asLong()))
				unlisted = true;
		if (!unlisted)
			return;
		lookedUp.add(key);
		ChunkPos pos = chunk.getPos();
		lookups.put(key, CompletableFuture.supplyAsync(() -> {
			HubPlan hub = plan.hubPlan(NetworkPlan.cellOf(pos.getMinBlockX()), NetworkPlan.cellOf(pos.getMinBlockZ()));
			return hub == null ? List.<RailChunkData.Station>of() : RailChunkData.stationsIn(hub, pos.x, pos.z);
		}, PlanAhead.executor()));
	}

	/** Adds the stations the plan has for a chunk and that stand there to its data, and has them named. */
	private static void takeLookups(ServerLevel level) {
		for (Iterator<Map.Entry<Long, CompletableFuture<List<RailChunkData.Station>>>> it = lookups.entrySet()
			.iterator(); it.hasNext(); ) {
			Map.Entry<Long, CompletableFuture<List<RailChunkData.Station>>> entry = it.next();
			if (!entry.getValue().isDone())
				continue;
			it.remove();
			ChunkPos pos = new ChunkPos(entry.getKey());
			LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
			RailChunkData data = chunk == null ? null : chunk.getExistingDataOrNull(CreateRailgen.RAIL_CHUNK);
			if (data == null) {
				lookedUp.remove(entry.getKey());
				continue;
			}
			List<RailChunkData.Station> planned;
			try {
				planned = entry.getValue().join();
			} catch (RuntimeException e) {
				LOGGER.error("Looking up the stations of chunk {} in the plan failed", pos, e);
				continue;
			}
			// a station somebody took away is not missing
			RailChunkData with = data.withStations(planned.stream().filter(s -> chunk.getBlockEntity(BlockPos.of(s
				.pos())) instanceof StationBlockEntity).toList());
			if (with == data)
				continue;
			chunk.setData(CreateRailgen.RAIL_CHUNK, with);
			chunk.setUnsaved(true);
			LOGGER.info("Chunk {} did not list {} of its stations; their names come from the plan", pos,
				with.stations().size() - data.stations().size());
			queueNames(chunk, with);
		}
	}

	/** Create registers a station on the graph a tick after its block entity finds the track; name it then. */
	private static void nameStations(ServerLevel level) {
		if (naming.isEmpty() || !ticksBlockEntities(level))
			return;
		for (Iterator<Map.Entry<BlockPos, PendingName>> it = naming.entrySet().iterator(); it.hasNext(); ) {
			Map.Entry<BlockPos, PendingName> entry = it.next();
			BlockPos pos = entry.getKey();
			PendingName pending = entry.getValue();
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
				LOGGER.warn("Station at {} has not joined the track graph and has no name yet; it is tried again when "
					+ "its chunk is next loaded", pos);
				it.remove();
				continue;
			}
			if (!(chunk.getBlockEntity(pos) instanceof StationBlockEntity station)) {
				LOGGER.warn("Expected a station at {} but found {}; it is no longer named", pos,
					chunk.getBlockState(pos));
				RailChunkData data = chunk.getExistingDataOrNull(CreateRailgen.RAIL_CHUNK);
				if (data != null) {
					chunk.setData(CreateRailgen.RAIL_CHUNK, data.withoutStation(pos.asLong()));
					chunk.setUnsaved(true);
				}
				it.remove();
				continue;
			}
			GlobalStation global = station.getStation();
			if (global == null)
				continue;
			// a station somebody already renamed keeps its name
			if (DEFAULT_STATION_NAME.equals(global.name) && !station.updateName(pending.name))
				continue;
			it.remove();
		}
	}
}
