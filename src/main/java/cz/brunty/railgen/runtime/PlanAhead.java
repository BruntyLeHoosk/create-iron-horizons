package cz.brunty.railgen.runtime;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cz.brunty.railgen.plan.Dir;
import cz.brunty.railgen.plan.NetworkPlan;
import cz.brunty.railgen.world.Plans;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Plans the network ahead of world generation, on most cores. Planning a route samples the terrain generator for a
 * second or so, and Minecraft runs the feature step of all chunks on a single "worldgen" thread: a route first planned
 * there holds up every chunk being generated. So the hubs and routes that chunks around each player may need, those
 * around spawn when the world loads and those along a line that is generated for a train are planned in the
 * background, many at once. Generation then finds them ready, or waits only for the one it needs while the others are
 * planned beside it; a line's chunks are not even asked for before theirs are {@link #planned}.
 */
public final class PlanAhead {

	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");
	private static final int INTERVAL_TICKS = 20;
	/** Forget what was requested beyond this many plans; the plan's own caches keep what was computed. */
	private static final int MAX_REQUESTED = 20_000;
	/**
	 * Cores left to the server thread and to Minecraft's own chunk generation. The planning threads' lower priority
	 * does not do that: on Linux the JVM does not pass it on.
	 */
	private static final int SPARED_CORES = 2;
	/** The most planning threads, however many cores there are. */
	private static final int MAX_THREADS = 8;
	private static final int THREADS = threads(Runtime.getRuntime().availableProcessors());
	/**
	 * The feature step runs this many chunks beyond a chunk that a line's ticket asks for: a station's ticket loads
	 * two chunks around its own, and a loaded chunk needs the features of its neighbours.
	 */
	private static final int FEATURE_MARGIN = 3;

	/** What was requested, done once it is planned or planning it failed. */
	private static final Map<Want, CompletableFuture<Void>> requested = new HashMap<>();
	private static ExecutorService pool;
	private static NetworkPlan requestedFor;

	private PlanAhead() {}

	public static void onLevelLoad(LevelEvent.Load event) {
		if (event.getLevel() instanceof ServerLevel level && level.dimension() == Level.OVERWORLD)
			around(level, level.getSharedSpawnPos());
	}

	public static void onLevelTick(LevelTickEvent.Post event) {
		if (!(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD
			|| level.getGameTime() % INTERVAL_TICKS != 0)
			return;
		for (ServerPlayer player : level.players())
			around(level, player.blockPosition());
	}

	public static synchronized void onServerStopped(ServerStoppedEvent event) {
		if (pool != null)
			pool.shutdownNow();
		pool = null;
		requested.clear();
		requestedFor = null;
	}

	/**
	 * Requests everything that chunks generated within a cell of {@code at} can need: the hub plans of the 3 by 3 cells
	 * around it and every route that can reach into them, nearest first.
	 */
	private static synchronized void around(ServerLevel level, BlockPos at) {
		NetworkPlan plan = Plans.get(level);
		if (plan == null)
			return;
		int pcx = NetworkPlan.cellOf(at.getX());
		int pcz = NetworkPlan.cellOf(at.getZ());
		List<Want> wanted = new ArrayList<>();
		// a chunk of cell (cx, cz) needs its hub and the routes keyed by (cx - 1, cz) east and (cx, cz - 1) south
		for (int cx = pcx - 2; cx <= pcx + 1; cx++)
			for (int cz = pcz - 2; cz <= pcz + 1; cz++) {
				if (Math.abs(cx - pcx) <= 1 && Math.abs(cz - pcz) <= 1)
					wanted.add(new Want(cx, cz, Want.HUB));
				wanted.add(new Want(cx, cz, Want.EAST));
				wanted.add(new Want(cx, cz, Want.SOUTH));
			}
		wanted.sort(Comparator.comparingInt(w -> Math.max(Math.abs(w.cx - pcx), Math.abs(w.cz - pcz)) * 3 + w.kind));
		request(plan, wanted);
	}

	/**
	 * Requests everything that generating the given chunks can need. The chunks of a train's line are generated far
	 * from any player and from spawn, where nothing has asked for the routes that cross the line.
	 */
	public static synchronized void along(ServerLevel level, Collection<Long> chunks) {
		NetworkPlan plan = Plans.get(level);
		if (plan != null)
			request(plan, wants(chunks));
	}

	/**
	 * Whether everything is planned that generating a chunk of a line can need, with the chunks a ticket loads around
	 * it; what is not requested yet is requested now. A chunk generated before that has the generation thread wait
	 * for the planning thread that works on its route, or plan the route itself if none has begun.
	 */
	public static synchronized boolean planned(ServerLevel level, long chunk) {
		NetworkPlan plan = Plans.get(level);
		return plan == null || planned(plan, wants(List.of(chunk)));
	}

	static synchronized boolean planned(NetworkPlan plan, Collection<Want> wanted) {
		request(plan, wanted);
		for (Want w : wanted)
			if (!requested.get(w).isDone())
				return false;
		return true;
	}

	/**
	 * What generating {@code chunks} can ask the plan for: the hub plan of every cell that they or the chunks around
	 * them lie in, and the four routes that meet at it.
	 */
	static Set<Want> wants(Collection<Long> chunks) {
		Set<Want> wanted = new LinkedHashSet<>();
		Set<Long> cells = new HashSet<>();
		for (long chunk : chunks)
			for (int dx = -FEATURE_MARGIN; dx <= FEATURE_MARGIN; dx += 2 * FEATURE_MARGIN)
				for (int dz = -FEATURE_MARGIN; dz <= FEATURE_MARGIN; dz += 2 * FEATURE_MARGIN) {
					int cx = NetworkPlan.cellOf((ChunkPos.getX(chunk) + dx << 4) + 7);
					int cz = NetworkPlan.cellOf((ChunkPos.getZ(chunk) + dz << 4) + 7);
					if (!cells.add(ChunkPos.asLong(cx, cz)))
						continue;
					wanted.add(new Want(cx, cz, Want.HUB));
					wanted.add(new Want(cx - 1, cz, Want.EAST));
					wanted.add(new Want(cx, cz, Want.EAST));
					wanted.add(new Want(cx, cz - 1, Want.SOUTH));
					wanted.add(new Want(cx, cz, Want.SOUTH));
				}
		return wanted;
	}

	private static void request(NetworkPlan plan, Collection<Want> wanted) {
		if (plan != requestedFor || requested.size() > MAX_REQUESTED) {
			requested.clear();
			requestedFor = plan;
		}
		for (Want w : wanted) {
			if (requested.containsKey(w))
				continue;
			CompletableFuture<Void> done = new CompletableFuture<>();
			requested.put(w, done);
			pool().execute(() -> {
				try {
					w.plan(plan);
				} catch (RuntimeException e) {
					LOGGER.error("Planning ahead failed for cell {},{}", w.cx, w.cz, e);
				} finally {
					done.complete(null);
				}
			});
		}
	}

	/** A cell's hub plan, or its route to the east or to the south. */
	record Want(int cx, int cz, int kind) {
		static final int HUB = 0;
		static final int EAST = 1;
		static final int SOUTH = 2;

		void plan(NetworkPlan plan) {
			switch (kind) {
			case HUB -> plan.hubPlan(cx, cz);
			case EAST -> plan.route(cx, cz, Dir.E);
			default -> plan.route(cx, cz, Dir.S);
			}
		}
	}

	/** How many planning threads there are, for those who share them out. */
	public static int threads() {
		return THREADS;
	}

	static int threads(int cores) {
		return Math.clamp(cores - SPARED_CORES, 1, MAX_THREADS);
	}

	/** The planning threads, for other planning that should run beside the server too: maps, journeys, look-ups. */
	public static synchronized Executor executor() {
		return pool();
	}

	/** Planning tasks running now and waiting to run, for a status report. */
	public static synchronized int[] load() {
		if (!(pool instanceof ThreadPoolExecutor executor))
			return new int[] { 0, 0, 0 };
		return new int[] { executor.getActiveCount(), executor.getQueue().size(), executor.getMaximumPoolSize() };
	}

	private static ExecutorService pool() {
		if (pool == null) {
			AtomicInteger count = new AtomicInteger();
			pool = Executors.newFixedThreadPool(THREADS, task -> {
				Thread thread = new Thread(task, "railgen-planner-" + count.incrementAndGet());
				thread.setDaemon(true);
				thread.setPriority(Thread.NORM_PRIORITY - 1);
				return thread;
			});
		}
		return pool;
	}
}
