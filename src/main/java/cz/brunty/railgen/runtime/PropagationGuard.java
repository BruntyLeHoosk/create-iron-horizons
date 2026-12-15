package cz.brunty.railgen.runtime;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.track.TrackBlock;

import cz.brunty.railgen.CreateRailgen;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.attachment.AttachmentHolder;

/**
 * While this mod builds Create's track graph, Create walks along the track reading blocks, and a walk into an
 * unloaded chunk would load or even generate it, with the whole server waiting. During such a walk every unloaded
 * chunk looks empty. Where it matters, a chunk whose track is already part of the graph is loaded first instead:
 * <ul>
 * <li>a chunk joins the graph only once the chunks within {@link #REACH} of it that are on the graph are loaded; those
 * that are not are asked for, and the chunk waits;</li>
 * <li>a walk that still finds such a chunk unloaded cuts the connection there; that chunk joins the graph again once
 * it is loaded, which puts the connection back, and it is asked for.</li>
 * </ul>
 * What a walk reads around a node that is on the graph already does not matter: it ends there. A chunk that is not
 * on the graph yet joins it when it is loaded for the first time, its own walk joining it to its neighbours. Which
 * chunks are on the graph comes from {@link GraphedChunks}; for a world older than that record, from the saved chunk,
 * read without waiting for it.
 */
public final class PropagationGuard {

	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");

	private static final boolean DEBUG = System.getProperty("railgen.debugGuard") != null;
	/**
	 * How many chunks from a joining chunk its walk may read track on the graph: up to the next node beyond the one it
	 * takes apart, a chunk border on straight track and the end of a curve, which reaches two chunks.
	 */
	private static final int REACH = 2;
	/** Keeps a chunk asked for loaded this long after it was last asked for, so the track beside it can join. */
	private static final TicketType<ChunkPos> NEIGHBOUR = TicketType.create("create_railgen_neighbour",
		Comparator.comparingLong(ChunkPos::toLong), 20 * 30);

	private static ServerLevel activeLevel;
	private static Thread activeThread;
	/** Unloaded chunks the walks read where it mattered, and the portal tracks they read. */
	private static LongOpenHashSet missed;
	private static Set<BlockPos> portals;
	/** Signals on all track graphs when the guarded walks began. They add none, so fewer mean one was cut off. */
	private static int signals;
	/** For a world older than the record: whether a saved chunk says its track has joined the graph, as read. */
	private static final Map<Long, CompletableFuture<Boolean>> saved = new HashMap<>();
	/** Chunks a walk missed while their saved state was still being read; cut off once it says they are on the graph. */
	private static final LongOpenHashSet undecided = new LongOpenHashSet();

	private PropagationGuard() {}

	public static void run(ServerLevel level, Runnable action) {
		if (activeLevel != null)
			throw new IllegalStateException("graph propagation is already guarded");
		LongOpenHashSet reached = new LongOpenHashSet();
		Set<BlockPos> walkedPortals = new HashSet<>();
		activeLevel = level;
		activeThread = Thread.currentThread();
		missed = reached;
		portals = walkedPortals;
		signals = signals();
		try {
			action.run();
		} finally {
			activeLevel = null;
			activeThread = null;
			missed = null;
			portals = null;
		}
		GraphedChunks graphed = GraphedChunks.of(level);
		for (long chunk : reached) {
			Boolean on = onGraph(level, graphed, chunk);
			if (DEBUG)
				LOGGER.info("Guarded walk reached unloaded chunk {}: {}", new ChunkPos(chunk), on == null
					? "reading whether it is on the graph" : on ? "on the graph, it joins again" : "treated as empty");
			if (on == null)
				undecided.add(chunk);
			else if (on)
				RailRuntime.rejoin(level, chunk);
		}
		// Create joins a portal's track to the other side only through the level itself, not through this view of it:
		// it does so again on the track's next tick, as it does when the track is placed
		for (BlockPos pos : walkedPortals) {
			LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
			if (chunk != null && chunk.getBlockState(pos).getBlock() instanceof TrackBlock track)
				level.scheduleTick(pos, track, 1);
		}
	}

	/**
	 * {@code world} itself, or a view of it in which unloaded chunks look empty while a guarded walk runs; the walk
	 * reads around {@code location}, null where that is not a place on the track.
	 */
	public static BlockGetter wrap(BlockGetter world, TrackNodeLocation location) {
		ServerLevel level = activeLevel;
		if (level == null || Thread.currentThread() != activeThread || world != level)
			return world;
		return new Guarded(level, location != null && !Create.RAILWAYS.getGraphs(level, location).isEmpty());
	}

	/**
	 * Whether the chunks within {@link #REACH} of {@code pos} that are on the graph are all loaded, so that the track
	 * of {@code pos} can join it. Those that are not are asked for, and false is returned until they are there.
	 */
	public static boolean neighboursReady(ServerLevel level, ChunkPos pos) {
		GraphedChunks graphed = GraphedChunks.of(level);
		boolean ready = true;
		for (int x = pos.x - REACH; x <= pos.x + REACH; x++)
			for (int z = pos.z - REACH; z <= pos.z + REACH; z++) {
				if (level.getChunkSource().getChunkNow(x, z) != null)
					continue;
				long chunk = ChunkPos.asLong(x, z);
				Boolean on = onGraph(level, graphed, chunk);
				if (on == Boolean.FALSE)
					continue;
				ready = false;
				if (on != null)
					ask(level, chunk);
			}
		return ready;
	}

	/** Has the chunk loaded without waiting for it, and keeps it loaded for a while. */
	static void ask(ServerLevel level, long chunk) {
		ChunkPos pos = new ChunkPos(chunk);
		level.getChunkSource().addRegionTicket(NEIGHBOUR, pos, 0, pos);
	}

	/** Cuts off the chunks missed by a walk whose saved state has been read since and says they are on the graph. */
	static void settle(ServerLevel level) {
		if (undecided.isEmpty())
			return;
		GraphedChunks graphed = GraphedChunks.of(level);
		for (LongIterator it = undecided.iterator(); it.hasNext(); ) {
			long chunk = it.nextLong();
			Boolean on = onGraph(level, graphed, chunk);
			if (on == null)
				continue;
			it.remove();
			if (on)
				RailRuntime.rejoin(level, chunk);
		}
	}

	/** Whether chunks missed by a walk wait for their saved state to tell whether they must join again. */
	static boolean settling() {
		return !undecided.isEmpty();
	}

	/** Forgets what was read of saved chunks; the server has stopped. */
	static void clear() {
		saved.clear();
		undecided.clear();
	}

	/** Whether the chunk's track has joined the graph; null while its saved state is still being read. */
	private static Boolean onGraph(ServerLevel level, GraphedChunks graphed, long chunk) {
		if (graphed.contains(chunk))
			return true;
		if (graphed.complete() || graphed.mustRejoin(chunk))
			return false;
		CompletableFuture<Boolean> read = saved.computeIfAbsent(chunk, c -> joinedOnDisk(level, new ChunkPos(c)));
		if (!read.isDone())
			return null;
		boolean on = read.join();
		if (on)
			graphed.add(chunk);
		return on;
	}

	/** Whether the saved chunk says its generated track was built into Create's graph; for worlds older than the record. */
	private static CompletableFuture<Boolean> joinedOnDisk(ServerLevel level, ChunkPos pos) {
		return level.getChunkSource().chunkMap.read(pos).thenApply(saved -> saved.map(tag -> {
			CompoundTag attachments = tag.getCompound(AttachmentHolder.ATTACHMENTS_NBT_KEY);
			return attachments.getCompound(CreateRailgen.RAIL_CHUNK_ID.toString()).getBoolean(RailChunkData.PROPAGATED);
		}).orElse(false)).exceptionally(e -> {
			LOGGER.warn("Could not read chunk {} to see whether its track has joined Create's graph", pos, e);
			return false;
		});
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

	/** A view of the level for one read of a walk; {@code atNode} where it reads around a node on the graph already. */
	private record Guarded(ServerLevel level, boolean atNode) implements BlockGetter {

		private boolean readable(BlockPos pos) {
			if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null)
				return true;
			if (!atNode)
				missed.add(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
			return false;
		}

		@Override
		public BlockEntity getBlockEntity(BlockPos pos) {
			return readable(pos) ? level.getBlockEntity(pos) : null;
		}

		@Override
		public BlockState getBlockState(BlockPos pos) {
			if (!readable(pos))
				return Blocks.AIR.defaultBlockState();
			BlockState state = level.getBlockState(pos);
			if (state.getBlock() instanceof TrackBlock && state.getValue(TrackBlock.SHAPE).isPortal())
				portals.add(pos.immutable());
			return state;
		}

		@Override
		public FluidState getFluidState(BlockPos pos) {
			return readable(pos) ? level.getFluidState(pos) : Fluids.EMPTY.defaultFluidState();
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
