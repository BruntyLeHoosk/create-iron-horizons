package cz.brunty.railgen.runtime;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackGraph;

import cz.brunty.railgen.CreateRailgen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.attachment.AttachmentHolder;

/**
 * While this mod builds Create's track graph, Create walks along the track reading blocks, and a walk into an
 * unloaded chunk would load or even generate it. During such a walk:
 * <ul>
 * <li>a chunk whose track is already part of the graph is loaded from disk, so the walk sees the real track and
 * never cuts an existing connection it cannot rebuild;</li>
 * <li>any other unloaded chunk looks empty: its track is not in the graph yet, and when that chunk is loaded for the
 * first time its own walk joins it to its neighbours.</li>
 * </ul>
 * Which chunks are on the graph comes from {@link GraphedChunks}, without touching the disk: reading a saved chunk on
 * the server thread waits behind all chunk saves queued for the disk, seconds while the world is being generated.
 */
public final class PropagationGuard {

	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");

	private static final boolean DEBUG = System.getProperty("railgen.debugGuard") != null;

	private static ServerLevel activeLevel;
	private static Thread activeThread;
	private static Map<Long, Boolean> readable;
	private static GraphedChunks graphed;
	/** Signals on all track graphs when the guarded walks began. They add none, so fewer mean one was cut off. */
	private static int signals;

	private PropagationGuard() {}

	public static void run(ServerLevel level, Runnable action) {
		if (activeLevel != null)
			throw new IllegalStateException("graph propagation is already guarded");
		activeLevel = level;
		activeThread = Thread.currentThread();
		readable = new HashMap<>();
		graphed = GraphedChunks.of(level);
		signals = signals();
		try {
			action.run();
		} finally {
			activeLevel = null;
			activeThread = null;
			readable = null;
			graphed = null;
		}
	}

	/** {@code world} itself, or a view of it without ungraphed unloaded chunks while a guarded walk runs. */
	public static BlockGetter wrap(BlockGetter world) {
		ServerLevel level = activeLevel;
		if (level == null || Thread.currentThread() != activeThread || world != level)
			return world;
		return new Guarded(level);
	}

	/**
	 * Stands in for the walk Create makes over the signals of {@code graph} for every node a guarded walk added to it,
	 * where that walk has nothing to do; false where Create has to make it.
	 *
	 * <p>Create's walk follows every edge it reaches without crossing a signal, puts it back into the graph's passive
	 * signal group, sends its data to all clients and has the trains on it look up their signal blocks again. On a
	 * graph without signals that is the whole connected network, for every chunk that joins it, and it changes
	 * nothing: every edge is in the passive group already. Only trains have something to look up, when the graph
	 * under them was merged into another. A signal cut off by these very walks leaves its group on the edges it
	 * guarded, which Create's walk clears, so then Create walks.
	 */
	public static boolean spareSignalWalk(TrackGraph graph) {
		if (activeLevel == null || Thread.currentThread() != activeThread
			|| !graph.getPoints(EdgePointType.SIGNAL).isEmpty() || signals() != signals)
			return false;
		for (Train train : Create.RAILWAYS.trains.values())
			if (train.graph == graph)
				train.updateSignalBlocks = true;
		return true;
	}

	private static int signals() {
		int count = 0;
		for (TrackGraph graph : Create.RAILWAYS.trackNetworks.values())
			count += graph.getPoints(EdgePointType.SIGNAL).size();
		return count;
	}

	private static boolean readable(ServerLevel level, BlockPos pos) {
		int cx = pos.getX() >> 4;
		int cz = pos.getZ() >> 4;
		if (level.getChunkSource().getChunkNow(cx, cz) != null)
			return true;
		long key = ChunkPos.asLong(cx, cz);
		Boolean known = readable.get(key);
		if (known != null)
			return known;
		boolean onGraph = graphed.contains(key);
		// a world from before the record: only the saved chunk knows, and what it says is kept
		if (!onGraph && !graphed.complete() && graphedOnDisk(level, new ChunkPos(key))) {
			graphed.add(key);
			onGraph = true;
		}
		if (DEBUG)
			LOGGER.info("Guarded walk reached unloaded chunk {}: {}", new ChunkPos(key), onGraph ? "loading it"
				: "treated as empty");
		// loading runs other work of the server thread, which must not find the map in the middle of an update
		if (onGraph)
			level.getChunk(cx, cz);
		readable.put(key, onGraph);
		return onGraph;
	}

	/** Whether the saved chunk says its generated track was built into Create's graph; for worlds older than the record. */
	private static boolean graphedOnDisk(ServerLevel level, ChunkPos pos) {
		Optional<CompoundTag> saved = level.getChunkSource().chunkMap.read(pos).join();
		if (saved.isEmpty())
			return false;
		CompoundTag attachments = saved.get().getCompound(AttachmentHolder.ATTACHMENTS_NBT_KEY);
		CompoundTag data = attachments.getCompound(CreateRailgen.RAIL_CHUNK_ID.toString());
		return data.getBoolean(RailChunkData.PROPAGATED);
	}

	private record Guarded(ServerLevel level) implements BlockGetter {

		@Override
		public BlockEntity getBlockEntity(BlockPos pos) {
			return readable(level, pos) ? level.getBlockEntity(pos) : null;
		}

		@Override
		public BlockState getBlockState(BlockPos pos) {
			return readable(level, pos) ? level.getBlockState(pos) : Blocks.AIR.defaultBlockState();
		}

		@Override
		public FluidState getFluidState(BlockPos pos) {
			return readable(level, pos) ? level.getFluidState(pos) : Fluids.EMPTY.defaultFluidState();
		}

		@Override
		public int getHeight() {
			return level.getHeight();
		}

		@Override
		public int getMinBuildHeight() {
			return level.getMinBuildHeight();
		}
	}
}
