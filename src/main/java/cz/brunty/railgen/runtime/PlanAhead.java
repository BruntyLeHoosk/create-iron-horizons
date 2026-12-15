package cz.brunty.railgen.runtime;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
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
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Plans the network ahead of world generation, on most cores. Planning a route samples the terrain generator for a
 * second or so, and Minecraft runs the feature step of all chunks on a single "worldgen" thread: a route first planned
 * there holds up every chunk being generated. So the hubs and routes that chunks around each player may need, and those
 * around spawn when the world loads, are planned in the background, many at once. Generation then finds them ready, or
 * waits only for the one it needs while the others are planned beside it.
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

	private static final Set<Long> requested = ConcurrentHashMap.newKeySet();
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
		if (plan != requestedFor || requested.size() > MAX_REQUESTED) {
			requested.clear();
			requestedFor = plan;
		}
		int pcx = NetworkPlan.cellOf(at.getX());
		int pcz = NetworkPlan.cellOf(at.getZ());
		List<int[]> wanted = new ArrayList<>();
		// a chunk of cell (cx, cz) needs its hub and the routes keyed by (cx - 1, cz) east and (cx, cz - 1) south
		for (int cx = pcx - 2; cx <= pcx + 1; cx++)
			for (int cz = pcz - 2; cz <= pcz + 1; cz++) {
				if (Math.abs(cx - pcx) <= 1 && Math.abs(cz - pcz) <= 1)
					wanted.add(new int[] { cx, cz, 0 });
				wanted.add(new int[] { cx, cz, 1 });
				wanted.add(new int[] { cx, cz, 2 });
			}
		wanted.sort(Comparator.comparingInt(w -> Math.max(Math.abs(w[0] - pcx), Math.abs(w[1] - pcz)) * 3 + w[2]));
		for (int[] w : wanted) {
			long key = ((long) w[0] << 34) ^ (((long) w[1] & 0xFFFFFFFFL) << 2) ^ w[2];
			if (!requested.add(key))
				continue;
			pool().execute(() -> {
				try {
					switch (w[2]) {
					case 0 -> plan.hubPlan(w[0], w[1]);
					case 1 -> plan.route(w[0], w[1], Dir.E);
					default -> plan.route(w[0], w[1], Dir.S);
					}
				} catch (RuntimeException e) {
					LOGGER.error("Planning ahead failed for cell {},{}", w[0], w[1], e);
				}
			});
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
