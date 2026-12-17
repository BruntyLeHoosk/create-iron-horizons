package cz.brunty.railgen.plan;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The deterministic plan of the whole network for one world seed, by one version of the planning rules. Space is
 * split into square cells; each cell may hold a hub, and every hub connects to the hubs of the cells east and south of
 * it. Any chunk can ask which track passes through it without knowing what has been generated so far.
 *
 * <p>Routes never cross each other: east-west routes stay in their row of cells, north-south routes in their column,
 * and close to a hub every route keeps to its own quarter (the sector of its direction).
 */
public final class NetworkPlan {

	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");

	public static final int CELL = 1024;
	static final int HUB_MIN = 384;
	static final int HUB_RANGE = 257;
	static final int SECTOR_RADIUS = 480;
	static final int SECTOR_MARGIN = 12;
	static final int BAND_MARGIN = 160;
	static final int APPROACH = 64;
	static final int FOOTPRINT_MARGIN = 6;
	static final int MAX_WATER_BLOCKS = 400;
	static final int LATTICE = 32;
	static final int HUT_SPACING = 384;
	static final int HUT_OFFSET = 7;
	static final int HUT_HUB_DISTANCE = 200;
	static final int HUT_STRAIGHT = 8;
	static final int RUIN_SPACING = 700;
	static final int SPUR_SPACING = 900;
	static final int SPUR_LENGTH = 24;
	static final int SPUR_OFFSET = 6;
	/** Arc length kept free between two trackside structures. */
	static final int TRACKSIDE_GAP = 48;
	/** Trackside structures stand on the ground: none is looked for where the track is further than this from it. */
	static final int TRACKSIDE_MAX_EARTHWORK = 8;

	private final long seed;
	private final Terrain terrain;
	private final PlanRules rules;
	private final Lattice lattice;
	private final Memo<Long, Optional<Hub>> hubs = new Memo<>(4096);
	private final Memo<Long, Attempt> edges = new Memo<>(1024);
	private final Memo<Long, Optional<HubPlan>> hubPlans = new Memo<>(1024);

	public NetworkPlan(long seed, Terrain terrain, PlanRules rules) {
		this(seed, terrain, rules, Lattice.MAX_TILES);
	}

	/** A plan that keeps only {@code latticeTiles} tiles of terrain, to test that forgetting them changes nothing. */
	NetworkPlan(long seed, Terrain terrain, PlanRules rules, int latticeTiles) {
		this.seed = seed;
		this.terrain = terrain;
		this.rules = rules;
		this.lattice = new Lattice(terrain, LATTICE, latticeTiles);
	}

	public Terrain terrain() {
		return terrain;
	}

	public PlanRules rules() {
		return rules;
	}

	/**
	 * What planning a route came to: the route, or why the two cells are not joined and the words for it.
	 */
	public record Attempt(Route route, Missing reason, String failure) {

		public static Attempt of(Route route) {
			return new Attempt(route, null, null);
		}

		public static Attempt failed(Missing reason, String failure) {
			return new Attempt(null, reason, failure);
		}
	}

	/** Why two neighbouring cells have no line between them. */
	public enum Missing {
		/** One of the cells has no station: there is nothing to join. */
		NO_STATION,
		/** The line's ends lie outside the area it may run in. */
		NO_ROOM,
		/** The search found no way from one station to the other. */
		NO_WAY,
		/** No profile within the limits of the track joins the stations' heights along the way found. */
		NO_PROFILE,
		/** The line would bridge more open water than a line may. */
		OPEN_WATER,
		/** Planning it crashed; the log has the cause. */
		CRASHED
	}

	public static int cellOf(int blockCoord) {
		return Math.floorDiv(blockCoord, CELL);
	}

	public Hub hub(int cx, int cz) {
		return hubs.get(key(cx, cz, 0), k -> safely("hub of cell " + cx + "," + cz, () -> computeHub(cx, cz)))
			.orElse(null);
	}

	/**
	 * Planning is deterministic, so a failure would repeat for every chunk that asks; it is logged once and
	 * remembered as "nothing here".
	 */
	private static <T> Optional<T> safely(String what, java.util.function.Supplier<T> compute) {
		try {
			return Optional.ofNullable(compute.get());
		} catch (RuntimeException e) {
			LOGGER.error("Failed to plan the {}; the network leaves it out", what, e);
			return Optional.empty();
		}
	}

	/** The route from cell (cx, cz) to its neighbour in direction {@code dir} (E or S), or null. */
	public Route route(int cx, int cz, Dir dir) {
		return attempt(cx, cz, dir).route();
	}

	/** What planning the route from cell (cx, cz) to its neighbour in direction {@code dir} (E or S) came to. */
	public Attempt attempt(int cx, int cz, Dir dir) {
		if (dir != Dir.E && dir != Dir.S)
			throw new IllegalArgumentException("routes are keyed by their west or north end: " + dir);
		return edges.get(key(cx, cz, dir == Dir.E ? 1 : 2),
			k -> safely("route from cell " + cx + "," + cz + " " + dir, () -> computeRoute(cx, cz, dir))
				.orElseGet(() -> Attempt.failed(Missing.CRASHED, "planning it failed")));
	}

	/**
	 * The route between two neighbouring hubs, whichever way round they are given: the hub of cell (cx, cz) and its
	 * neighbour towards {@code side}, any of N, E, S or W. Null where they are not joined.
	 */
	public Route link(int cx, int cz, Dir side) {
		return switch (side) {
		case E -> route(cx, cz, Dir.E);
		case S -> route(cx, cz, Dir.S);
		case W -> route(cx - 1, cz, Dir.E);
		case N -> route(cx, cz - 1, Dir.S);
		default -> throw new IllegalArgumentException("hubs are joined only north, east, south and west: " + side);
		};
	}

	/**
	 * The station called {@code name} (see {@link StationNames#parse}) nearest to cell (nearX, nearZ), or null. Names
	 * repeat every 48 cells in x and 36 in z, so the cells that can carry it are tried nearest first, up to
	 * {@code cycles} repetitions away in each direction.
	 */
	public Hub locate(String name, int nearX, int nearZ, int cycles) {
		StationNames.Parsed parsed = StationNames.parse(seed, name);
		if (parsed == null)
			return null;
		int baseX = nearX + Math.floorMod(parsed.cellX() - nearX, StationNames.CYCLE_X);
		int baseZ = nearZ + Math.floorMod(parsed.cellZ() - nearZ, StationNames.CYCLE_Z);
		List<int[]> cells = new ArrayList<>();
		for (int i = -cycles - 1; i <= cycles; i++)
			for (int j = -cycles - 1; j <= cycles; j++)
				cells.add(new int[] { baseX + i * StationNames.CYCLE_X, baseZ + j * StationNames.CYCLE_Z });
		cells.sort(java.util.Comparator.comparingLong(c -> (long) (c[0] - nearX) * (c[0] - nearX)
			+ (long) (c[1] - nearZ) * (c[1] - nearZ)));
		for (int[] c : cells) {
			Hub hub = hub(c[0], c[1]);
			if (hub != null && hub.kind() == parsed.kind())
				return hub;
		}
		return null;
	}

	/**
	 * How much of the network is planned so far: what a status report shows. Missing routes are those between two
	 * stations that could not be planned; next to a cell without a station there was never a route to miss.
	 */
	public record Stats(int hubs, int emptyCells, int routes, int missingRoutes, int terrainColumns) {}

	public Stats stats() {
		int[] counts = new int[4];
		hubs.forEachDone(hub -> counts[hub.isPresent() ? 0 : 1]++);
		edges.forEachDone(attempt -> {
			if (attempt.route() != null)
				counts[2]++;
			else if (attempt.reason() != Missing.NO_STATION)
				counts[3]++;
		});
		return new Stats(counts[0], counts[1], counts[2], counts[3], lattice.size());
	}

	public HubPlan hubPlan(int cx, int cz) {
		return hubPlans.get(key(cx, cz, 3), k -> safely("station of cell " + cx + "," + cz, () -> {
			Hub hub = hub(cx, cz);
			if (hub == null)
				return null;
			boolean north = route(cx, cz - 1, Dir.S) != null;
			boolean south = route(cx, cz, Dir.S) != null;
			return HubPlan.of(hub, north, south).withGround(new TerrainCache(lattice));
		})).orElse(null);
	}

	/** Hub plans and routes that may reach into the given block area (inclusive). */
	public Nearby nearby(int minX, int minZ, int maxX, int maxZ) {
		int cx = cellOf((minX + maxX) >> 1);
		int cz = cellOf((minZ + maxZ) >> 1);
		List<HubPlan> hubsNear = new ArrayList<>(1);
		List<Route> routesNear = new ArrayList<>(4);
		int reach = 24;
		Hub hub = hub(cx, cz);
		if (hub != null && hub.x() - hub.halfX() - reach <= maxX && hub.x() + hub.halfX() + reach >= minX
			&& hub.z() - hub.halfZ() - reach <= maxZ && hub.z() + hub.halfZ() + reach >= minZ) {
			HubPlan hubPlan = hubPlan(cx, cz);
			if (hubPlan != null)
				hubsNear.add(hubPlan);
		}
		int[][] keys = { { cx - 1, cz, 0 }, { cx, cz, 0 }, { cx, cz - 1, 1 }, { cx, cz, 1 } };
		for (int[] k : keys) {
			if (!mayContain(k[0], k[1], k[2] == 0 ? Dir.E : Dir.S, minX, minZ, maxX, maxZ, reach))
				continue;
			Route route = route(k[0], k[1], k[2] == 0 ? Dir.E : Dir.S);
			if (route == null)
				continue;
			Layout l = route.layout();
			if (l.minX() - reach <= maxX && l.maxX() + reach >= minX && l.minZ() - reach <= maxZ
				&& l.maxZ() + reach >= minZ)
				routesNear.add(route);
		}
		return new Nearby(hubsNear, routesNear);
	}

	public record Nearby(List<HubPlan> hubs, List<Route> routes) {
		public boolean isEmpty() {
			return hubs.isEmpty() && routes.isEmpty();
		}
	}

	/** Cheap test against the band a route is confined to, so far-away chunks do not trigger route planning. */
	private boolean mayContain(int cx, int cz, Dir dir, int minX, int minZ, int maxX, int maxZ, int reach) {
		if (dir == Dir.E) {
			int bandMin = cz * CELL + BAND_MARGIN - reach;
			int bandMax = (cz + 1) * CELL - BAND_MARGIN + reach;
			int xMin = cx * CELL + HUB_MIN - reach;
			int xMax = (cx + 1) * CELL + HUB_MIN + HUB_RANGE + reach;
			return maxZ >= bandMin && minZ <= bandMax && maxX >= xMin && minX <= xMax;
		}
		int bandMin = cx * CELL + BAND_MARGIN - reach;
		int bandMax = (cx + 1) * CELL - BAND_MARGIN + reach;
		int zMin = cz * CELL + HUB_MIN - reach;
		int zMax = (cz + 1) * CELL + HUB_MIN + HUB_RANGE + reach;
		return maxX >= bandMin && minX <= bandMax && maxZ >= zMin && minZ <= zMax;
	}

	private Hub computeHub(int cx, int cz) {
		TerrainCache cache = new TerrainCache(lattice);
		if (rules.frozen() != null)
			return rules.frozen().hub(seed, cx, cz, cache);
		Hub.Kind kind = Hub.Kind.pick(new Random(mix(cx, cz, 0x48554221L)));
		// a terminal needs far more ground than any other station: a cell without room for one gets a central station,
		// and so does a cell where it would stand over a river or in a village
		int[] site = HubSiting.site(cx * CELL + HUB_MIN, cz * CELL + HUB_MIN, HUB_RANGE - 1, kind, cache, LATTICE,
			kind != Hub.Kind.MEGA);
		if (site == null && kind == Hub.Kind.MEGA) {
			kind = Hub.Kind.GRAND;
			site = HubSiting.site(cx * CELL + HUB_MIN, cz * CELL + HUB_MIN, HUB_RANGE - 1, kind, cache, LATTICE);
		}
		return site == null ? null : new Hub(cx, cz, site[0], site[1], site[2], StationNames.name(seed, cx, cz, kind),
			kind);
	}

	private Attempt computeRoute(int cx, int cz, Dir dir) {
		Hub a = hub(cx, cz);
		Hub b = dir == Dir.E ? hub(cx + 1, cz) : hub(cx, cz + 1);
		if (a == null || b == null)
			return Attempt.failed(Missing.NO_STATION, "one of its cells has no station");
		TerrainCache cache = new TerrainCache(lattice);
		if (rules.frozen() != null)
			return rules.frozen().route(seed, cx, cz, dir, a, b, cache);
		long started = System.nanoTime();
		Cursor start = a.port(dir);
		Cursor goalPort = b.port(dir.opposite());
		Dir arrive = goalPort.dir().opposite();
		Cursor searchStart = start.advance(new Move.Straight(APPROACH));
		Cursor target = new Cursor(goalPort.x() - arrive.dx * APPROACH, goalPort.z() - arrive.dz * APPROACH, arrive);
		Region region = region(cx, cz, dir, a, b);
		String name = "route " + a.name() + " -> " + b.name() + " (cell " + cx + "," + cz + " " + dir + ")";
		if (!region.allows(searchStart.x() + 0.5, searchStart.z() + 0.5) || !region.allows(target.x() + 0.5,
			target.z() + 0.5))
			return skipped(name, Missing.NO_ROOM, "its ends lie outside the allowed area");

		double startHeight = approachHeight(a, searchStart, cache);
		double targetHeight = approachHeight(b, target, cache);
		Villages villages = dir == Dir.E ? new Villages(cache.terrain(), a.x(), cz * CELL, b.x(), (cz + 1) * CELL)
			: new Villages(cache.terrain(), cx * CELL, a.z(), (cx + 1) * CELL, b.z());
		// a way is looked for on half the lattice's nodes: the columns of the others cost more than they tell
		TerrainCache rough = cache.chequered();
		RouteSearch.Result search = RouteSearch.find(searchStart, startHeight, target, targetHeight, region, villages,
			rough);
		if (search.moves() == null)
			return skipped(name, Missing.NO_WAY, "no route found (" + search.describe() + ")");
		ProfileBuilder.Result profile = ProfileBuilder.build(start, withApproaches(search.moves()), a.y(), b.y(), cache);
		if (profile.layout() != null && profile.waterBlocks() > MAX_WATER_BLOCKS) {
			// the search sees water only on its lattice: the profile's count is the one a way is judged by, and a way
			// round the water is worth every node of the lattice
			RouteSearch.Result dry = RouteSearch.findDry(searchStart, startHeight, target, targetHeight, region, villages,
				cache);
			if (dry.moves() != null) {
				ProfileBuilder.Result drier = ProfileBuilder.build(start, withApproaches(dry.moves()), a.y(), b.y(), cache);
				if (drier.layout() != null && drier.waterBlocks() <= MAX_WATER_BLOCKS) {
					search = dry;
					profile = drier;
				}
			}
		}
		if (profile.layout() == null)
			return skipped(name, Missing.NO_PROFILE, profile.failure());
		Layout layout = profile.layout();
		if (profile.waterBlocks() > MAX_WATER_BLOCKS) {
			String failure = profile.waterBlocks() + " blocks of it would cross open water";
			LOGGER.info("Skipping {}: {}", name, failure);
			return Attempt.failed(Missing.OPEN_WATER, failure);
		}
		Route route = trackside(layout, a, b, region, cache, mix(cx, cz, dir.ordinal() + 0x485554L));
		LOGGER.debug("Planned {}: {} blocks, {} huts, {} ruins, {} spurs, {} search expansions, {} ms", name,
			layout.blocks().size(), route.huts().size(), route.ruins().size(), route.spurs().size(),
			search.expansions(), (System.nanoTime() - started) / 1_000_000);
		return Attempt.of(route);
	}

	/** The moves of a route whose search found {@code moves} between the ends of its stations' approaches. */
	private static List<Move> withApproaches(List<Move> moves) {
		List<Move> all = new ArrayList<>();
		all.add(new Move.Straight(APPROACH));
		all.addAll(moves);
		all.add(new Move.Straight(APPROACH));
		return RouteSearch.mergeStraights(all);
	}

	/** The height of the track where a station's approach ends: the ground's, as far as the approach can climb to it. */
	private static double approachHeight(Hub hub, Cursor end, TerrainCache cache) {
		double reach = ProfileBuilder.MAX_GRADE * (APPROACH - ProfileBuilder.LEVEL_END);
		return Math.max(hub.y() - reach, Math.min(hub.y() + reach, cache.approxSurface(end.x() + 0.5, end.z() + 0.5)));
	}

	private static Attempt skipped(String name, Missing reason, String failure) {
		LOGGER.warn("Skipping {}: {}", name, failure);
		return Attempt.failed(reason, failure);
	}

	Region region(int cx, int cz, Dir dir, Hub a, Hub b) {
		return (x, z) -> {
			if (dir == Dir.E) {
				if (z < cz * CELL + BAND_MARGIN || z > (cz + 1) * CELL - BAND_MARGIN || x < a.x() || x > b.x())
					return false;
			} else if (x < cx * CELL + BAND_MARGIN || x > (cx + 1) * CELL - BAND_MARGIN || z < a.z() || z > b.z())
				return false;
			if (a.inFootprint(x, z, FOOTPRINT_MARGIN) || b.inFootprint(x, z, FOOTPRINT_MARGIN))
				return false;
			return inSector(a, dir, x, z) && inSector(b, dir.opposite(), x, z);
		};
	}

	static boolean inSector(Hub hub, Dir side, double x, double z) {
		double dx = x - (hub.x() + 0.5);
		double dz = z - (hub.z() + 0.5);
		if (Math.max(Math.abs(dx), Math.abs(dz)) > SECTOR_RADIUS)
			return true;
		double lead = switch (side) {
		case E -> dx - Math.abs(dz);
		case W -> -dx - Math.abs(dz);
		case S -> dz - Math.abs(dx);
		case N -> -dz - Math.abs(dx);
		default -> throw new IllegalArgumentException("no sector for " + side);
		};
		return lead >= SECTOR_MARGIN;
	}

	/** Huts, ruins and derelict sidings beside a route, spaced along it where the ground is flat enough. */
	private Route trackside(Layout layout, Hub a, Hub b, Region region, TerrainCache cache, long seed) {
		Random random = new Random(seed);
		List<Route.Hut> huts = new ArrayList<>();
		List<Route.Ruin> ruins = new ArrayList<>();
		List<Route.Spur> spurs = new ArrayList<>();
		List<Layout.Block> blocks = layout.blocks();
		List<Layout.Link> links = layout.links();
		double arc = 0;
		double nextHut = 100 + random.nextInt(HUT_SPACING / 2);
		double nextRuin = 200 + random.nextInt(RUIN_SPACING / 2);
		double nextSpur = 300 + random.nextInt(SPUR_SPACING / 2);
		double lastPlaced = -TRACKSIDE_GAP;
		for (int i = 1; i < blocks.size(); i++) {
			Layout.Block prev = blocks.get(i - 1);
			Layout.Block cur = blocks.get(i);
			arc += Math.hypot(cur.x() - prev.x(), cur.z() - prev.z());
			if (cur.dir().diagonal() || arc - lastPlaced < TRACKSIDE_GAP)
				continue;
			if (Math.hypot(cur.x() - a.x(), cur.z() - a.z()) < HUT_HUB_DISTANCE
				|| Math.hypot(cur.x() - b.x(), cur.z() - b.z()) < HUT_HUB_DISTANCE)
				continue;
			int side = random.nextBoolean() ? 1 : -1;
			Dir away = cur.dir().rotate(2 * side);
			// over water and on high bridges or in deep cuttings nothing fits: do not ask the generator there
			boolean atGrade = layout.ground().water(layout.arc(i)) == 0 && Math.abs(layout.ground().surface(layout.arc(
				i)) - cur.y()) <= TRACKSIDE_MAX_EARTHWORK;

			if (arc >= nextSpur && straightAround(blocks, links, i, 4, SPUR_LENGTH + 4)) {
				int sx = cur.x() + away.dx * SPUR_OFFSET;
				int sz = cur.z() + away.dz * SPUR_OFFSET;
				int ex = sx + cur.dir().dx * (SPUR_LENGTH - 1);
				int ez = sz + cur.dir().dz * (SPUR_LENGTH - 1);
				boolean flat = atGrade && inside(region, sx, sz, ex, ez, 2);
				for (int k = 0; k < SPUR_LENGTH && flat; k += 4)
					flat = ground(cache, sx + cur.dir().dx * k, sz + cur.dir().dz * k, cur.y() - 1, cur.y() + 1);
				if (flat) {
					spurs.add(new Route.Spur(sx, cur.y(), sz, cur.dir(), SPUR_LENGTH));
					nextSpur = arc + SPUR_SPACING + random.nextInt(SPUR_SPACING / 2);
					lastPlaced = arc + SPUR_LENGTH;
					continue;
				}
			}
			if (arc >= nextRuin && straightAround(blocks, links, i, 12, 12)) {
				boolean large = random.nextInt(3) == 0;
				int offset = large ? 16 : 14;
				Route.Ruin ruin = new Route.Ruin(cur.x() + away.dx * offset, cur.y(), cur.z() + away.dz * offset,
					away.opposite(), large);
				int half = Math.max(ruin.halfAlong(), ruin.halfAcross());
				if (atGrade && inside(region, ruin.x() - half, ruin.z() - half, ruin.x() + half, ruin.z() + half, 1)
					&& fits(cache, ruin.x(), ruin.z(), half, cur.y() - 3, cur.y() + 3)) {
					ruins.add(ruin);
					nextRuin = arc + RUIN_SPACING + random.nextInt(RUIN_SPACING / 2);
					lastPlaced = arc;
					continue;
				}
			}
			if (arc >= nextHut && straightAround(blocks, links, i, HUT_STRAIGHT, HUT_STRAIGHT)) {
				int hx = cur.x() + away.dx * HUT_OFFSET;
				int hz = cur.z() + away.dz * HUT_OFFSET;
				int half = Route.Hut.HALF;
				if (atGrade && inside(region, hx - half, hz - half, hx + half, hz + half, 1)
					&& fits(cache, hx, hz, half, cur.y() - 2, cur.y() + 3)) {
					huts.add(new Route.Hut(hx, cur.y(), hz, away.opposite()));
					nextHut = arc + HUT_SPACING + random.nextInt(HUT_SPACING / 2);
					lastPlaced = arc;
				}
			}
		}
		return new Route(layout, List.copyOf(huts), List.copyOf(ruins), List.copyOf(spurs));
	}

	/**
	 * Whether a box lies within the route's own area, which no other route enters: a building there can never
	 * stand on somebody else's track.
	 */
	private static boolean inside(Region region, int x0, int z0, int x1, int z1, int margin) {
		int minX = Math.min(x0, x1) - margin;
		int maxX = Math.max(x0, x1) + margin;
		int minZ = Math.min(z0, z1) - margin;
		int maxZ = Math.max(z0, z1) + margin;
		return region.allows(minX, minZ) && region.allows(maxX, minZ) && region.allows(minX, maxZ)
			&& region.allows(maxX, maxZ);
	}

	private static boolean fits(TerrainCache cache, int x, int z, int half, int minY, int maxY) {
		for (int ox = -half; ox <= half; ox += half)
			for (int oz = -half; oz <= half; oz += half)
				if (!ground(cache, x + ox, z + oz, minY, maxY))
					return false;
		return true;
	}

	private static boolean ground(TerrainCache cache, int x, int z, int minY, int maxY) {
		int[] col = cache.column(x, z);
		return col[0] == col[1] && col[0] >= minY && col[0] <= maxY;
	}

	/** True when the blocks from {@code i - before} to {@code i + after} form one flat straight run. */
	private static boolean straightAround(List<Layout.Block> blocks, List<Layout.Link> links, int i, int before,
		int after) {
		if (i - before < 0 || i + after >= blocks.size())
			return false;
		for (int k = i - before; k < i + after; k++)
			if (links.get(k) != Layout.Link.ADJ)
				return false;
		return true;
	}

	private long mix(int a, int b, long salt) {
		long h = seed ^ (salt * 0x9E3779B97F4A7C15L);
		h = splitMix(h + a * 0xBF58476D1CE4E5B9L);
		h = splitMix(h + b * 0x94D049BB133111EBL);
		return h;
	}

	private static long splitMix(long z) {
		z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
		z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
		return z ^ (z >>> 31);
	}

	private static long key(int cx, int cz, int kind) {
		return ((long) cx << 34) ^ (((long) cz & 0xFFFFFFFFL) << 2) ^ kind;
	}
}
