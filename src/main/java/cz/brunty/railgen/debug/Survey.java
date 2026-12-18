package cz.brunty.railgen.debug;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import javax.imageio.ImageIO;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cz.brunty.railgen.plan.Dir;
import cz.brunty.railgen.plan.Earthworks;
import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.plan.Layout;
import cz.brunty.railgen.plan.Move;
import cz.brunty.railgen.plan.NetworkPlan;
import cz.brunty.railgen.plan.PlanDigest;
import cz.brunty.railgen.plan.PlanRules;
import cz.brunty.railgen.plan.Route;
import cz.brunty.railgen.plan.RouteSummary;
import cz.brunty.railgen.plan.Terrain;
import cz.brunty.railgen.world.McTerrain;
import cz.brunty.railgen.world.StationStyles;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;

/**
 * Plans a square of cells around spawn by every version of the planning rules, on the terrain of the level's real
 * generator and without generating a chunk, and reports what the stations and routes are like and what planning them
 * costs: a table per seed and an overview image per seed and version, in {@code railgen-selftest/} of the server
 * directory. Started with {@code -Drailgen.selftest=survey}; {@code railgen.survey.cells} sets the side of the
 * square (11), {@code railgen.survey.seeds} a list of seeds to plan instead of the world's own,
 * {@code railgen.survey.versions} a list of versions to plan by instead of all, and {@code railgen.survey.threads}
 * the planning threads (4).
 */
public final class Survey {

	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");
	/** Blocks per pixel of the overview image. */
	private static final int SCALE = 4;
	/** The overview's land and water come from terrain columns this far apart, the planner's own lattice. */
	private static final int LATTICE = 32;
	/** The ground under a station is judged on columns this far apart. */
	private static final int FOOTPRINT_GRID = 8;
	private static final double WET_FOOTPRINT = 0.05;
	/** As far along either axis as the game lets a village's streets and houses reach from its centre. */
	private static final int VILLAGE_REACH = 80;
	/** A bridge or a tunnel shorter than this is counted as a stub. */
	private static final int SHORT_WORKS = 12;
	/** A cutting is counted as deep from this many blocks of ground above the bottom of the track. */
	private static final int DEEP_CUTTING = 5;
	private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

	private final ServerLevel level;
	private final int radius;
	private final List<PlanRules> versions;
	private final ExecutorService pool;
	private final Path dir;

	private Survey(ServerLevel level, int radius, List<PlanRules> versions, ExecutorService pool, Path dir) {
		this.level = level;
		this.radius = radius;
		this.versions = versions;
		this.pool = pool;
		this.dir = dir;
	}

	/** Runs the survey beside the server and stops the server when it is done. */
	public static void start(ServerLevel level) {
		int cells = Integer.parseInt(System.getProperty("railgen.survey.cells", "11"));
		int threads = Integer.parseInt(System.getProperty("railgen.survey.threads", "4"));
		String seedList = System.getProperty("railgen.survey.seeds", "");
		List<Long> seeds = new ArrayList<>();
		for (String s : seedList.split(","))
			if (!s.isBlank())
				seeds.add(Long.parseLong(s.trim()));
		if (seeds.isEmpty())
			seeds.add(level.getSeed());
		List<PlanRules> versions = new ArrayList<>();
		for (String v : System.getProperty("railgen.survey.versions", "").split(","))
			if (!v.isBlank()) {
				PlanRules rules = PlanRules.of(Integer.parseInt(v.trim()));
				if (rules == null)
					throw new IllegalArgumentException("no version " + v + " of the planning rules");
				versions.add(rules);
			}
		if (versions.isEmpty())
			versions.addAll(PlanRules.all());
		Path dir = level.getServer().getServerDirectory().resolve("railgen-selftest");
		writeClimates(level, dir.resolve("climates.txt"));
		Thread thread = new Thread(() -> {
			AtomicInteger count = new AtomicInteger();
			ExecutorService pool = Executors.newFixedThreadPool(threads, task -> {
				Thread worker = new Thread(task, "railgen-survey-" + count.incrementAndGet());
				worker.setDaemon(true);
				return worker;
			});
			boolean done = false;
			try {
				Files.createDirectories(dir);
				Survey survey = new Survey(level, cells / 2, versions, pool, dir);
				for (long seed : seeds)
					survey.run(seed);
				done = true;
			} catch (Exception e) {
				LOGGER.error("The survey crashed", e);
			} finally {
				pool.shutdownNow();
			}
			LOGGER.info(done ? "RAILGEN SURVEY DONE" : "RAILGEN SURVEY FAIL");
			SelfTest.finish(level, done);
		}, "railgen-survey");
		thread.setDaemon(true);
		thread.start();
	}

	/** Counts the generator's work per thread, so that each planning task knows its own share. */
	private static final class Counted implements Terrain {

		private final Terrain terrain;
		private final ThreadLocal<long[]> tally = ThreadLocal.withInitial(() -> new long[2]);

		Counted(Terrain terrain) {
			this.terrain = terrain;
		}

		long[] tally() {
			return tally.get();
		}

		@Override
		public int surface(int x, int z) {
			long started = THREADS.getCurrentThreadCpuTime();
			int y = terrain.surface(x, z);
			count(started);
			return y;
		}

		@Override
		public int floor(int x, int z) {
			long started = THREADS.getCurrentThreadCpuTime();
			int y = terrain.floor(x, z);
			count(started);
			return y;
		}

		@Override
		public int[] column(int x, int z) {
			long started = THREADS.getCurrentThreadCpuTime();
			int[] column = terrain.column(x, z);
			count(started);
			return column;
		}

		@Override
		public List<int[]> villages(int minX, int minZ, int maxX, int maxZ) {
			return terrain.villages(minX, minZ, maxX, maxZ);
		}

		private void count(long started) {
			long[] t = tally.get();
			t[0]++;
			t[1] += THREADS.getCurrentThreadCpuTime() - started;
		}

		@Override
		public int seaLevel() {
			return terrain.seaLevel();
		}

		@Override
		public int minY() {
			return terrain.minY();
		}

		@Override
		public int maxY() {
			return terrain.maxY();
		}
	}

	/** Asks for a column's two heights one by one, as a terrain does that has no faster way. */
	private record OneByOne(Terrain terrain) implements Terrain {

		@Override
		public int surface(int x, int z) {
			return terrain.surface(x, z);
		}

		@Override
		public int floor(int x, int z) {
			return terrain.floor(x, z);
		}

		@Override
		public int seaLevel() {
			return terrain.seaLevel();
		}

		@Override
		public int minY() {
			return terrain.minY();
		}

		@Override
		public int maxY() {
			return terrain.maxY();
		}
	}

	/** What one planning task took: calls of the generator, CPU time in all and CPU time inside the generator. */
	private record Cost(long calls, long nanos, long generatorNanos) {}

	private record Measured<T>(T value, Cost cost) {}

	private <T> List<Measured<T>> measure(Counted terrain, List<Callable<T>> tasks) throws InterruptedException,
		ExecutionException {
		List<Callable<Measured<T>>> wrapped = new ArrayList<>();
		for (Callable<T> task : tasks)
			wrapped.add(() -> {
				long[] tally = terrain.tally();
				long calls = tally[0];
				long generator = tally[1];
				long started = THREADS.getCurrentThreadCpuTime();
				T value = task.call();
				return new Measured<>(value, new Cost(tally[0] - calls, THREADS.getCurrentThreadCpuTime() - started,
					tally[1] - generator));
			});
		List<Measured<T>> results = new ArrayList<>();
		for (Future<Measured<T>> future : pool.invokeAll(wrapped))
			results.add(future.get());
		return results;
	}

	private static final class Samples {

		private final List<Double> values = new ArrayList<>();

		void add(double value) {
			values.add(value);
		}

		int count() {
			return values.size();
		}

		double sum() {
			return values.stream().mapToDouble(Double::doubleValue).sum();
		}

		double mean() {
			return values.stream().mapToDouble(Double::doubleValue).average().orElse(0);
		}

		double max() {
			return values.stream().mapToDouble(Double::doubleValue).max().orElse(0);
		}

		double p90() {
			if (values.isEmpty())
				return 0;
			double[] sorted = values.stream().mapToDouble(Double::doubleValue).sorted().toArray();
			return sorted[(int) Math.ceil(sorted.length * 0.9) - 1];
		}

		String meanWorst(String format) {
			return String.format(Locale.ROOT, "mean " + format + ", worst " + format, mean(), max());
		}

		String spread(String format) {
			return String.format(Locale.ROOT, "mean " + format + ", p90 " + format + ", max " + format, mean(), p90(),
				max());
		}
	}

	private record RouteKey(int cx, int cz, Dir dir) {}

	/** One version's plan of the square. */
	private record Planned(PlanRules rules, Map<Long, Hub> hubs, Map<RouteKey, Route> routes,
		Map<RouteKey, String> failures, Map<String, String> rows, String fingerprint) {}

	private void run(long seed) throws Exception {
		McTerrain terrain = McTerrain.of(level, seed);
		BlockPos centre = seed == level.getSeed() ? level.getSharedSpawnPos() : terrain.spawnTarget();
		int scx = NetworkPlan.cellOf(centre.getX());
		int scz = NetworkPlan.cellOf(centre.getZ());
		int side = 2 * radius + 1;
		List<String> report = new ArrayList<>();
		report.add("Survey of " + side + "x" + side + " cells around cell " + scx + "," + scz + ", seed " + seed
			+ (seed == level.getSeed() ? " (this world's)" : ""));
		LOGGER.info("Survey: seed {}, sampling the terrain of {}x{} cells", seed, side, side);
		int[][] lattice = lattice(terrain, scx, scz, report);
		report.add("fingerprint of the terrain: " + fingerprint(lattice));
		List<Planned> plans = new ArrayList<>();
		for (PlanRules rules : versions) {
			LOGGER.info("Survey: seed {}, planning by version {}", seed, rules.version());
			Planned planned = plan(seed, rules, terrain, scx, scz);
			plans.add(planned);
			ImageIO.write(overview(terrain, lattice, planned, scx, scz), "png", dir.resolve("survey-" + seed + "-v"
				+ rules.version() + ".png").toFile());
		}
		Map<String, String[]> table = new LinkedHashMap<>();
		for (int i = 0; i < plans.size(); i++)
			for (Map.Entry<String, String> row : plans.get(i).rows().entrySet())
				table.computeIfAbsent(row.getKey(), k -> new String[plans.size()])[i] = row.getValue();
		StringBuilder head = new StringBuilder(String.format("%-44s", ""));
		for (Planned planned : plans)
			head.append(String.format("| %-44s", "version " + planned.rules().version()));
		report.add(head.toString());
		for (Map.Entry<String, String[]> row : table.entrySet()) {
			StringBuilder line = new StringBuilder(String.format("%-44s", row.getKey()));
			for (String value : row.getValue())
				line.append(String.format("| %-44s", value == null ? "-" : value));
			report.add(line.toString());
		}
		for (Planned planned : plans)
			report.add("fingerprint of version " + planned.rules().version() + ": " + planned.fingerprint());
		report.forEach(LOGGER::info);
		Files.write(dir.resolve("survey-" + seed + ".txt"), report);
	}

	/**
	 * {surface, floor} of every lattice node of the square, row by row from its north-west corner. Every eighth node
	 * is also asked for its heights one by one, to report what the terrain's own {@link Terrain#column} saves and to
	 * check that it answers the same.
	 */
	private int[][] lattice(Terrain terrain, int scx, int scz, List<String> report) throws InterruptedException,
		ExecutionException {
		int n = (2 * radius + 1) * NetworkPlan.CELL / LATTICE + 1;
		int x0 = (scx - radius) * NetworkPlan.CELL;
		int z0 = (scz - radius) * NetworkPlan.CELL;
		int[][] nodes = new int[2][n * n];
		Terrain oneByOne = new OneByOne(terrain);
		List<Callable<long[]>> rows = new ArrayList<>();
		for (int row = 0; row < n; row++) {
			int j = row;
			rows.add(() -> {
				// columns compared, of them under water, CPU time of column(), CPU time one by one, differences
				long[] tally = new long[5];
				for (int i = 0; i < n; i++) {
					int x = x0 + i * LATTICE, z = z0 + j * LATTICE;
					long started = THREADS.getCurrentThreadCpuTime();
					int[] column = terrain.column(x, z);
					long between = THREADS.getCurrentThreadCpuTime();
					nodes[0][j * n + i] = column[0];
					nodes[1][j * n + i] = column[1];
					if ((i + 3 * j) % 8 != 0)
						continue;
					int[] slow = oneByOne.column(x, z);
					tally[0]++;
					tally[1] += column[0] > column[1] ? 1 : 0;
					tally[2] += between - started;
					tally[3] += THREADS.getCurrentThreadCpuTime() - between;
					tally[4] += Arrays.equals(column, slow) ? 0 : 1;
				}
				return tally;
			});
		}
		long[] sum = new long[5];
		for (Future<long[]> future : pool.invokeAll(rows)) {
			long[] tally = future.get();
			for (int k = 0; k < sum.length; k++)
				sum[k] += tally[k];
		}
		report.add(String.format(Locale.ROOT, "terrain: %d lattice columns, %d %% of them under water; a column's two"
			+ " heights take %.2f ms of CPU, asked for one by one %.2f ms (%d columns compared, %d differ)", n * n, sum[0]
				== 0 ? 0 : 100 * sum[1] / sum[0], sum[2] / 1e6 / Math.max(1, sum[0]), sum[3] / 1e6 / Math.max(1, sum[0]),
			sum[0], sum[4]));
		if (sum[4] > 0)
			throw new IllegalStateException(sum[4] + " columns have other heights when asked for both at once");
		return nodes;
	}

	/** Which climate the stations and the line take in every biome the game knows, to check those of other mods. */
	private static void writeClimates(ServerLevel level, Path file) {
		List<String> lines = new ArrayList<>();
		level.registryAccess().registryOrThrow(Registries.BIOME).holders()
			.sorted(Comparator.comparing(holder -> holder.key().location().toString()))
			.forEach(holder -> lines.add(holder.key().location() + " " + StationStyles.Climate.of(holder)));
		try {
			Files.createDirectories(file.getParent());
			Files.write(file, lines);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * A fingerprint of the lattice's heights. Two runs with equal ones were given the same terrain, whatever other
	 * mods took part in making it.
	 */
	private static String fingerprint(int[][] lattice) throws NoSuchAlgorithmException {
		ByteBuffer heights = ByteBuffer.allocate(2 * Integer.BYTES * lattice[0].length);
		for (int[] kind : lattice)
			for (int height : kind)
				heights.putInt(height);
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(heights.array()), 0, 8);
	}

	private Planned plan(long seed, PlanRules rules, Terrain raw, int scx, int scz) throws Exception {
		Counted terrain = new Counted(raw);
		NetworkPlan plan = new NetworkPlan(seed, terrain, rules);
		Map<String, String> rows = new LinkedHashMap<>();
		int minX = scx - radius, maxX = scx + radius, minZ = scz - radius, maxZ = scz + radius;

		List<int[]> cells = new ArrayList<>();
		for (int cx = minX; cx <= maxX; cx++)
			for (int cz = minZ; cz <= maxZ; cz++)
				cells.add(new int[] { cx, cz });
		List<Callable<Hub>> hubTasks = new ArrayList<>();
		for (int[] c : cells)
			hubTasks.add(() -> plan.hub(c[0], c[1]));
		List<Measured<Hub>> sited = measure(terrain, hubTasks);
		Map<Long, Hub> hubs = new LinkedHashMap<>();
		Samples hubCalls = new Samples(), hubMillis = new Samples();
		long generatorCalls = 0, generatorNanos = 0;
		for (int i = 0; i < cells.size(); i++) {
			Measured<Hub> m = sited.get(i);
			hubCalls.add(m.cost().calls());
			hubMillis.add(m.cost().nanos() / 1e6);
			generatorCalls += m.cost().calls();
			generatorNanos += m.cost().generatorNanos();
			if (m.value() != null)
				hubs.put(cell(cells.get(i)[0], cells.get(i)[1]), m.value());
		}
		rows.put("stations", hubs.size() + " of " + cells.size() + " cells");

		List<RouteKey> keys = new ArrayList<>();
		for (int[] c : cells)
			for (Dir dir : new Dir[] { Dir.E, Dir.S }) {
				int ox = c[0] + dir.dx, oz = c[1] + dir.dz;
				if (ox <= maxX && oz <= maxZ && hubs.containsKey(cell(c[0], c[1])) && hubs.containsKey(cell(ox, oz)))
					keys.add(new RouteKey(c[0], c[1], dir));
			}
		List<Callable<Route>> routeTasks = new ArrayList<>();
		for (RouteKey key : keys)
			routeTasks.add(() -> plan.route(key.cx(), key.cz(), key.dir()));
		List<Measured<Route>> routed = measure(terrain, routeTasks);
		Map<RouteKey, Route> routes = new LinkedHashMap<>();
		Map<RouteKey, Cost> costs = new LinkedHashMap<>();
		Map<RouteKey, String> failures = new LinkedHashMap<>();
		Map<String, Integer> reasons = new TreeMap<>();
		Samples routeCalls = new Samples(), routeMillis = new Samples(), routeOwnMillis = new Samples();
		for (int i = 0; i < keys.size(); i++) {
			RouteKey key = keys.get(i);
			Measured<Route> m = routed.get(i);
			routeCalls.add(m.cost().calls());
			routeMillis.add(m.cost().nanos() / 1e6);
			routeOwnMillis.add((m.cost().nanos() - m.cost().generatorNanos()) / 1e6);
			generatorCalls += m.cost().calls();
			generatorNanos += m.cost().generatorNanos();
			if (m.value() != null) {
				routes.put(key, m.value());
				costs.put(key, m.cost());
				continue;
			}
			String failure = plan.attempt(key.cx(), key.cz(), key.dir()).failure();
			failures.put(key, failure);
			reasons.merge(failure.replaceAll("-?\\d+", "#").replaceAll(" \\(.*|;.*", ""), 1, Integer::sum);
		}
		rows.put("links between two stations", String.valueOf(keys.size()));
		rows.put("routes", routes.size() + " (" + percent(routes.size(), keys.size()) + ")");
		for (Map.Entry<String, Integer> reason : reasons.entrySet())
			rows.put("  none: " + reason.getKey(), String.valueOf(reason.getValue()));

		Samples curves = new Samples(), ratio = new Samples(), climb = new Samples(), ramps = new Samples();
		Samples bridge = new Samples(), water = new Samples(), crossing = new Samples(), tunnel = new Samples();
		Samples reversals = new Samples(), bridges = new Samples(), tunnels = new Samples(), cuttings = new Samples();
		int[] byRadius = new int[Move.Radius.values().length];
		int turnedBack = 0, shortBridges = 0, shortDryBridges = 0, shortTunnels = 0;
		List<String> lines = new ArrayList<>();
		for (Map.Entry<RouteKey, Route> e : routes.entrySet()) {
			Shape shape = Shape.of(e.getValue().layout(), e.getKey().dir());
			RouteSummary summary = RouteSummary.of(e.getValue());
			curves.add(shape.curves());
			for (int r = 0; r < byRadius.length; r++)
				byRadius[r] += shape.byRadius()[r];
			if (shape.offCourse() > 2)
				turnedBack++;
			ratio.add(summary.length() / shape.beeline());
			climb.add(shape.climb());
			reversals.add(shape.reversals());
			ramps.add(shape.ramps());
			bridges.add(shape.bridges());
			shortBridges += shape.shortBridges();
			shortDryBridges += shape.shortDryBridges();
			tunnels.add(shape.tunnels());
			shortTunnels += shape.shortTunnels();
			cuttings.add(shape.deepCutting());
			bridge.add(summary.bridged());
			tunnel.add(summary.tunnelled());
			water.add(shape.water());
			crossing.add(shape.widestWater());
			lines.add(String.format(Locale.ROOT, "%d,%d %s: %d curves, %d blocks (%.2f of the straight line), climbs %d"
				+ " turning %d times, %d on %d bridges, %d over water, %d in %d tunnels, %d in deep cuttings, %d calls,"
				+ " %.0f ms: %s", e.getKey().cx(), e.getKey().cz(), e.getKey().dir(), shape.curves(), summary.length(),
				summary.length() / shape.beeline(), shape.climb(), shape.reversals(), summary.bridged(), shape.bridges(),
				shape.water(), summary.tunnelled(), shape.tunnels(), shape.deepCutting(), costs.get(e.getKey()).calls(),
				costs.get(e.getKey()).nanos() / 1e6, shape.moves()));
		}
		for (Map.Entry<RouteKey, String> e : failures.entrySet())
			lines.add(e.getKey().cx() + "," + e.getKey().cz() + " " + e.getKey().dir() + ": none, " + e.getValue());
		Files.write(dir.resolve("survey-" + seed + "-v" + rules.version() + "-routes.txt"), lines);
		int allCurves = Arrays.stream(byRadius).sum();
		rows.put("curves per route", curves.meanWorst("%.1f"));
		rows.put("  small / medium", percent(byRadius[Move.Radius.SMALL.ordinal()], allCurves) + " / " + percent(
			byRadius[Move.Radius.MEDIUM.ordinal()], allCurves));
		rows.put("routes heading more than 90 degrees off", turnedBack + " of " + routes.size());
		rows.put("length against the straight line", ratio.meanWorst("%.2f"));
		rows.put("climb plus descent per route", climb.meanWorst("%.0f"));
		rows.put("  turns between up and down", reversals.meanWorst("%.1f"));
		rows.put("ramps per route", ramps.meanWorst("%.0f"));
		rows.put("blocks on bridges per route", bridge.meanWorst("%.0f"));
		rows.put("  over water", water.meanWorst("%.0f"));
		rows.put("  widest water crossed", crossing.meanWorst("%.0f"));
		rows.put("bridges per route", bridges.meanWorst("%.1f"));
		rows.put("  bridges shorter than " + SHORT_WORKS + " blocks", shortBridges + " of " + Math.round(bridges.sum())
			+ ", " + shortDryBridges + " over dry land");
		rows.put("blocks in tunnels per route", tunnel.meanWorst("%.0f"));
		rows.put("tunnels per route", tunnels.meanWorst("%.1f"));
		rows.put("  tunnels shorter than " + SHORT_WORKS + " blocks", shortTunnels + " of " + Math.round(tunnels.sum()));
		rows.put("blocks in cuttings " + DEEP_CUTTING + " or deeper per route", cuttings.meanWorst("%.0f"));
		rows.put("generator calls per route", routeCalls.spread("%.0f"));
		rows.put("CPU ms per route", routeMillis.spread("%.0f"));
		rows.put("  outside the generator", routeOwnMillis.spread("%.0f"));
		rows.put("generator calls per station site", hubCalls.spread("%.0f"));
		rows.put("CPU ms per station site", hubMillis.spread("%.0f"));

		// the routes from outside that only decide which stations on the edge of the square have a branch
		List<Callable<Route>> edge = new ArrayList<>();
		for (int cx = minX; cx <= maxX; cx++) {
			int x = cx;
			edge.add(() -> plan.route(x, minZ - 1, Dir.S));
			edge.add(() -> plan.route(x, maxZ, Dir.S));
		}
		for (Future<Route> future : pool.invokeAll(edge))
			future.get();
		List<Callable<Void>> trackTasks = new ArrayList<>();
		for (Hub hub : hubs.values())
			trackTasks.add(() -> {
				plan.hubPlan(hub.cellX(), hub.cellZ());
				return null;
			});
		Samples trackCalls = new Samples(), trackMillis = new Samples();
		for (Measured<Void> m : measure(terrain, trackTasks)) {
			trackCalls.add(m.cost().calls());
			trackMillis.add(m.cost().nanos() / 1e6);
			generatorCalls += m.cost().calls();
			generatorNanos += m.cost().generatorNanos();
		}
		rows.put("generator calls per station's track", trackCalls.spread("%.0f"));
		rows.put("CPU ms per station's track", trackMillis.spread("%.0f"));
		rows.put("generator calls per cell, all told", String.format(Locale.ROOT, "%.0f", (double) generatorCalls / cells
			.size()));
		rows.put("CPU ms per generator call", String.format(Locale.ROOT, "%.2f", generatorNanos / 1e6 / Math.max(1,
			generatorCalls)));

		List<Callable<double[]>> footprints = new ArrayList<>();
		for (Hub hub : hubs.values())
			footprints.add(() -> footprint(raw, hub));
		Samples wet = new Samples(), deviation = new Samples(), cut = new Samples(), fill = new Samples();
		int wetHubs = 0;
		for (Future<double[]> future : pool.invokeAll(footprints)) {
			double[] f = future.get();
			wet.add(f[0] * 100);
			if (f[0] > WET_FOOTPRINT)
				wetHubs++;
			cut.add(f[1]);
			fill.add(f[2]);
			deviation.add(Math.max(f[1], f[2]));
		}
		List<int[]> villages = raw.villages((minX - 1) * NetworkPlan.CELL, (minZ - 1) * NetworkPlan.CELL, (maxX + 2)
			* NetworkPlan.CELL, (maxZ + 2) * NetworkPlan.CELL);
		int inVillage = 0, throughVillage = 0, villageBlocks = 0;
		for (Hub hub : hubs.values())
			if (villages.stream().anyMatch(v -> Math.abs(hub.x() - v[0]) <= hub.halfX() + VILLAGE_REACH && Math.abs(hub.z()
				- v[1]) <= hub.halfZ() + VILLAGE_REACH))
				inVillage++;
		for (Route route : routes.values()) {
			int blocks = 0;
			Layout.Block before = null;
			for (Layout.Block block : route.layout().blocks()) {
				// a curve and a ramp join two blocks some way apart: the track between them is taken as straight
				int gap = before == null ? 1 : Math.max(Math.abs(block.x() - before.x()), Math.abs(block.z() - before.z()));
				for (int i = 1; i <= gap; i++) {
					int x = before == null ? block.x() : before.x() + Math.round((float) (block.x() - before.x()) * i / gap);
					int z = before == null ? block.z() : before.z() + Math.round((float) (block.z() - before.z()) * i / gap);
					if (villages.stream().anyMatch(v -> Math.abs(x - v[0]) <= VILLAGE_REACH && Math.abs(z - v[1])
						<= VILLAGE_REACH))
						blocks++;
				}
				before = block;
			}
			villageBlocks += blocks;
			throughVillage += blocks > 0 ? 1 : 0;
		}
		rows.put("stations where a village will stand", inVillage + " of " + hubs.size());
		rows.put("routes through a village", throughVillage + " of " + routes.size() + ", " + villageBlocks
			+ " blocks of track");
		rows.put("water under a station's footprint", wet.meanWorst("%.1f %%"));
		rows.put("  stations with over 5 % of it", wetHubs + " of " + hubs.size() + " (" + percent(wetHubs, hubs.size())
			+ ")");
		rows.put("worst height off the platform's", deviation.meanWorst("%.1f"));
		rows.put("  ground above it", cut.meanWorst("%.1f"));
		rows.put("  ground below it", fill.meanWorst("%.1f"));
		return new Planned(rules, hubs, routes, failures, rows, PlanDigest.of(plan, minX, minZ, maxX, maxZ));
	}

	/**
	 * {share of the footprint under water, highest surface above the platform, lowest surface below it}; under water
	 * the surface is the water's.
	 */
	private static double[] footprint(Terrain terrain, Hub hub) {
		int columns = 0, wet = 0, above = 0, below = 0;
		for (int x = hub.x() - hub.halfX(); x <= hub.x() + hub.halfX(); x += FOOTPRINT_GRID)
			for (int z = hub.z() - hub.halfZ(); z <= hub.z() + hub.halfZ(); z += FOOTPRINT_GRID) {
				int[] column = terrain.column(x, z);
				columns++;
				if (column[0] > column[1])
					wet++;
				above = Math.max(above, column[0] - hub.y());
				below = Math.max(below, hub.y() - column[0]);
			}
		return new double[] { (double) wet / columns, above, below };
	}

	/** What a route's line is like. */
	private record Shape(int curves, int[] byRadius, int offCourse, double beeline, int climb, int reversals, int ramps,
		int water, int widestWater, int bridges, int shortBridges, int shortDryBridges, int tunnels, int shortTunnels,
		int deepCutting, String moves) {

		static Shape of(Layout layout, Dir course) {
			List<Layout.Block> blocks = layout.blocks();
			int curves = 0, offCourse = 0, climb = 0, reversals = 0, slope = 0, ramps = 0, run = 0;
			int[] byRadius = new int[Move.Radius.values().length];
			StringBuilder moves = new StringBuilder();
			for (int i = 0; i + 1 < blocks.size(); i++) {
				Layout.Block a = blocks.get(i);
				Layout.Block b = blocks.get(i + 1);
				offCourse = Math.max(offCourse, Math.abs(course.stepsTo(b.dir())));
				climb += Math.abs(b.y() - a.y());
				if (b.y() != a.y()) {
					if (Integer.signum(b.y() - a.y()) == -slope)
						reversals++;
					slope = Integer.signum(b.y() - a.y());
				}
				switch (layout.links().get(i)) {
				case ADJ -> run++;
				case RAMP -> {
					ramps++;
					run += Math.max(Math.abs(b.x() - a.x()), Math.abs(b.z() - a.z()));
				}
				case TURN -> {
					Move.Radius radius = Layout.radius(a, b);
					curves++;
					byRadius[radius.ordinal()]++;
					moves.append(a.dir()).append(run).append(' ').append(a.dir().stepsTo(b.dir()) > 0 ? 'R' : 'L')
						.append(radius.name().charAt(0)).append(' ');
					run = 0;
				}
				}
			}
			// block by block along the line: the water under it, and the ground above it where it runs on the ground
			List<Earthworks.Run> runs = layout.runs();
			int water = 0, span = 0, widest = 0, deepCutting = 0;
			int[] count = new int[Earthworks.Works.values().length], stubs = new int[count.length];
			int dryStubs = 0;
			for (Earthworks.Run r : runs) {
				count[r.works().ordinal()]++;
				if (r.length() < SHORT_WORKS)
					stubs[r.works().ordinal()]++;
				if (r.length() < SHORT_WORKS && r.works() == Earthworks.Works.BRIDGE && r.water() == 0)
					dryStubs++;
			}
			int r = 0;
			for (double at = 0.5; at < layout.length(); at++) {
				while (runs.get(r).to() < at)
					r++;
				span = layout.ground().water(at) > 0 ? span + 1 : 0;
				water += Math.min(span, 1);
				widest = Math.max(widest, span);
				if (runs.get(r).works() == Earthworks.Works.GROUND && layout.ground().surface(at) - layout.height(at)
					>= DEEP_CUTTING)
					deepCutting++;
			}
			Layout.Block first = blocks.getFirst();
			Layout.Block last = blocks.getLast();
			moves.append(last.dir()).append(run);
			return new Shape(curves, byRadius, offCourse, Math.hypot(last.x() - first.x(), last.z() - first.z()), climb,
				reversals, ramps, water, widest, count[Earthworks.Works.BRIDGE.ordinal()],
				stubs[Earthworks.Works.BRIDGE.ordinal()], dryStubs, count[Earthworks.Works.TUNNEL.ordinal()],
				stubs[Earthworks.Works.TUNNEL.ordinal()], deepCutting, moves.toString());
		}
	}

	/**
	 * The square from above: land shaded by height and water by depth as the lattice has them, the cells' borders,
	 * stations as their footprints, routes in black with bridges white and tunnels violet, every curve marked (large
	 * yellow, medium orange, small red), and a red line where two stations got no route.
	 */
	private BufferedImage overview(Terrain terrain, int[][] lattice, Planned planned, int scx, int scz) {
		int x0 = (scx - radius) * NetworkPlan.CELL;
		int z0 = (scz - radius) * NetworkPlan.CELL;
		int blocks = (2 * radius + 1) * NetworkPlan.CELL;
		int n = blocks / LATTICE + 1;
		int size = blocks / SCALE;
		BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
		for (int px = 0; px < size; px++)
			for (int pz = 0; pz < size; pz++) {
				double gx = (px + 0.5) * SCALE / LATTICE;
				double gz = (pz + 0.5) * SCALE / LATTICE;
				int i = Math.min(n - 2, (int) gx);
				int j = Math.min(n - 2, (int) gz);
				double fx = gx - i, fz = gz - j;
				int nearest = (int) Math.round(gz) * n + (int) Math.round(gx);
				double west = lattice[0][j * n + i] * (1 - fz) + lattice[0][(j + 1) * n + i] * fz;
				double east = lattice[0][j * n + i + 1] * (1 - fz) + lattice[0][(j + 1) * n + i + 1] * fz;
				int depth = lattice[0][nearest] - lattice[1][nearest];
				img.setRGB(px, pz, depth > 0 ? water(depth) : land(west * (1 - fx) + east * fx - terrain.seaLevel(), east
					- west));
			}
		Graphics2D g = img.createGraphics();
		g.setColor(new Color(0, 0, 0, 70));
		for (int k = 1; k <= 2 * radius; k++) {
			g.drawLine(k * NetworkPlan.CELL / SCALE, 0, k * NetworkPlan.CELL / SCALE, size);
			g.drawLine(0, k * NetworkPlan.CELL / SCALE, size, k * NetworkPlan.CELL / SCALE);
		}
		g.setStroke(new BasicStroke(2));
		g.setColor(new Color(0xE02020));
		for (RouteKey key : planned.failures().keySet()) {
			Hub a = planned.hubs().get(cell(key.cx(), key.cz()));
			Hub b = planned.hubs().get(cell(key.cx() + key.dir().dx, key.cz() + key.dir().dz));
			g.drawLine((a.x() - x0) / SCALE, (a.z() - z0) / SCALE, (b.x() - x0) / SCALE, (b.z() - z0) / SCALE);
		}
		for (Route route : planned.routes().values()) {
			Layout layout = route.layout();
			List<Layout.Block> track = layout.blocks();
			List<Earthworks.Run> runs = layout.runs();
			for (int i = 0, r = 0; i + 1 < track.size(); i++) {
				Layout.Block a = track.get(i);
				Layout.Block b = track.get(i + 1);
				while (runs.get(r).to() < (layout.arc(i) + layout.arc(i + 1)) / 2)
					r++;
				g.setColor(switch (runs.get(r).works()) {
				case GROUND -> Color.BLACK;
				case BRIDGE -> Color.WHITE;
				case TUNNEL -> new Color(0x9040D0);
				});
				g.drawLine((a.x() - x0) / SCALE, (a.z() - z0) / SCALE, (b.x() - x0) / SCALE, (b.z() - z0) / SCALE);
			}
			for (int i = 0; i + 1 < track.size(); i++) {
				if (layout.links().get(i) != Layout.Link.TURN)
					continue;
				Layout.Block a = track.get(i);
				Layout.Block b = track.get(i + 1);
				g.setColor(switch (Layout.radius(a, b)) {
				case LARGE -> new Color(0xFFE000);
				case MEDIUM -> new Color(0xFF8C00);
				case SMALL -> new Color(0xFF0000);
				});
				g.fillRect(((a.x() + b.x()) / 2 - x0) / SCALE - 2, ((a.z() + b.z()) / 2 - z0) / SCALE - 2, 4, 4);
			}
		}
		for (Hub hub : planned.hubs().values()) {
			int left = (hub.x() - hub.halfX() - x0) / SCALE;
			int top = (hub.z() - hub.halfZ() - z0) / SCALE;
			g.setColor(new Color(0xE010C0));
			g.drawRect(left, top, 2 * hub.halfX() / SCALE, 2 * hub.halfZ() / SCALE);
			g.setColor(Color.BLACK);
			g.drawLine(left, (hub.z() - z0) / SCALE, left + 2 * hub.halfX() / SCALE, (hub.z() - z0) / SCALE);
		}
		g.dispose();
		return img;
	}

	private static int land(double height, double slope) {
		double t = Math.max(0, Math.min(1, height / 90));
		double light = Math.max(0.75, Math.min(1.2, 1 - slope / 40));
		return rgb((108 + 120 * t) * light, (158 + 60 * t) * light, (86 + 130 * t) * light);
	}

	private static int water(int depth) {
		double t = Math.min(1, depth / 30.0);
		return rgb(84 - 50 * t, 134 - 70 * t, 214 - 60 * t);
	}

	private static int rgb(double r, double g, double b) {
		return ((int) Math.max(0, Math.min(255, r)) << 16) | ((int) Math.max(0, Math.min(255, g)) << 8) | (int) Math.max(0,
			Math.min(255, b));
	}

	private static String percent(int part, int whole) {
		return whole == 0 ? "-" : Math.round(100.0 * part / whole) + " %";
	}

	private static long cell(int cx, int cz) {
		return ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
	}
}
