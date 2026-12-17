package cz.brunty.railgen.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class NetworkPlanTest {

	private static final int CELLS = 3;

	@Test
	void routesJoinHubPortsAndKeepTheirDistance() {
		NetworkPlan plan = new NetworkPlan(12345L, new SyntheticTerrain(24), PlanRules.NEWEST);
		List<Layout> all = new ArrayList<>();
		List<Object> owners = new ArrayList<>();
		int routes = 0;
		int hubs = 0;
		for (int cx = 0; cx < CELLS; cx++)
			for (int cz = 0; cz < CELLS; cz++) {
				Hub hub = plan.hub(cx, cz);
				if (hub == null)
					continue;
				hubs++;
				HubPlan hubPlan = plan.hubPlan(cx, cz);
				for (Layout l : hubPlan.paths()) {
					all.add(l);
					owners.add(hub);
				}
				for (Dir dir : new Dir[] { Dir.E, Dir.S }) {
					Route route = plan.route(cx, cz, dir);
					if (route == null)
						continue;
					routes++;
					Hub other = dir == Dir.E ? plan.hub(cx + 1, cz) : plan.hub(cx, cz + 1);
					assertNotNull(other);
					Layout l = route.layout();
					Layout.Block first = l.blocks().getFirst();
					Layout.Block last = l.blocks().getLast();
					Cursor startPort = hub.port(dir);
					Cursor endPort = other.port(dir.opposite());
					assertEquals(startPort.x(), first.x());
					assertEquals(startPort.z(), first.z());
					assertEquals(hub.y(), first.y());
					assertEquals(endPort.x(), last.x());
					assertEquals(endPort.z(), last.z());
					assertEquals(other.y(), last.y());
					assertEquals(dir, first.dir());
					assertEquals(dir, last.dir());
					for (Layout.Block b : l.blocks())
						for (int ox = -1; ox <= 1; ox++)
							for (int oz = -1; oz <= 1; oz++) {
								Hub h = plan.hub(NetworkPlan.cellOf(b.x()) + ox, NetworkPlan.cellOf(b.z()) + oz);
								if (h == null || b == first || b == last)
									continue;
								assertTrue(!h.inFootprint(b.x() + 0.5, b.z() + 0.5, 0), "route enters hub " + h.name());
							}
					all.add(l);
					owners.add(l);
				}
			}
		assertTrue(hubs >= 7, "expected most cells to get a hub, got " + hubs);
		assertTrue(routes >= 6, "expected most routes to be found, got " + routes);

		// tracks of one hub are laid out together, parallel platform tracks closer than this on purpose
		for (int i = 0; i < all.size(); i++)
			for (int j = i + 1; j < all.size(); j++)
				if (owners.get(i) != owners.get(j))
					assertApart(all.get(i), all.get(j));
	}

	@Test
	void everyHubKindBuildsValidTrack() {
		for (Hub.Kind kind : Hub.Kind.values()) {
			Hub hub = new Hub(0, 0, 500, 80, 520, "Test", kind);
			HubPlan plan = HubPlan.of(hub, true, true);
			for (Layout l : plan.paths())
				for (Layout.Block b : l.blocks())
					assertTrue(hub.inFootprint(b.x() + 0.5, b.z() + 0.5, 0), kind + " track leaves the footprint: " + b);
			for (HubPlan.StationSpot station : plan.stations())
				for (HubPlan.StationSpot spot : station.bothWays()) {
					int tz = spot.z() + spot.targetDz();
					// every block from the reverse station's target to its station's is track, so both stop trains on
					// the same straight
					long track = plan.paths().stream().flatMap(l -> l.blocks().stream())
						.filter(b -> b.z() == tz && b.x() >= spot.x() && b.x() <= station.x())
						.mapToInt(Layout.Block::x).distinct().count();
					assertEquals(station.x() - spot.x() + 1, track, kind + " station " + spot.name()
						+ (spot.reversed() ? " (reverse)" : "") + " does not target the straight track past it");
				}
		}
	}

	/**
	 * Chunks ask for the plan in any order and from any thread, and the terrain kept for a world is forgotten piece by
	 * piece. None of that may change what is planned.
	 */
	@Test
	void planDoesNotDependOnOrderThreadsOrWhatTheLatticeStillKeeps() {
		for (PlanRules rules : PlanRules.all()) {
			String expected = PlanDigest.of(new NetworkPlan(99L, new SyntheticTerrain(18), rules), -2, -1, 0, 0);
			NetworkPlan plan = new NetworkPlan(99L, new SyntheticTerrain(18), rules, 1);
			List<Runnable> queries = new ArrayList<>();
			for (int cx = 0; cx >= -2; cx--)
				for (int cz = 0; cz >= -1; cz--) {
					int x = cx, z = cz;
					queries.add(() -> plan.hubPlan(x, z));
					queries.add(() -> plan.route(x, z, Dir.S));
					queries.add(() -> plan.route(x, z, Dir.E));
					queries.add(() -> plan.hub(x, z));
				}
			queries.parallelStream().forEach(Runnable::run);
			assertEquals(expected, PlanDigest.of(plan, -2, -1, 0, 0), "version " + rules.version());
		}
	}

	/**
	 * A chunk builds what {@code nearby} hands it and nothing else, so it must be handed every route and station with
	 * track or a trackside structure in it: one left out is a line cut at the chunk's border.
	 */
	@Test
	void nearbyFindsEverythingThatReachesAChunk() {
		NetworkPlan plan = new NetworkPlan(12345L, new SyntheticTerrain(24), PlanRules.NEWEST);
		int routes = 0;
		int stations = 0;
		for (int cx = -2; cx <= 1; cx++)
			for (int cz = -2; cz <= 1; cz++) {
				for (Dir dir : new Dir[] { Dir.E, Dir.S }) {
					Route route = plan.route(cx, cz, dir);
					if (route == null)
						continue;
					routes++;
					Set<Long> chunks = new HashSet<>();
					for (Layout.Block block : route.layout().blocks())
						chunks.add(chunk(block.x(), block.z()));
					for (Route.Hut hut : route.huts())
						chunks.add(chunk(hut.x(), hut.z()));
					for (Route.Ruin ruin : route.ruins())
						chunks.add(chunk(ruin.x(), ruin.z()));
					for (Route.Spur spur : route.spurs()) {
						chunks.add(chunk(spur.x(), spur.z()));
						chunks.add(chunk(spur.x() + spur.dir().dx * (spur.length() - 1), spur.z() + spur.dir().dz * (spur
							.length() - 1)));
					}
					for (long chunk : chunks)
						assertTrue(nearby(plan, chunk).routes().contains(route), "the route from cell " + cx + "," + cz + " "
							+ dir + " is missing in chunk " + (int) (chunk >> 32) + "," + (int) chunk);
				}
				HubPlan station = plan.hubPlan(cx, cz);
				if (station == null)
					continue;
				stations++;
				Set<Long> chunks = new HashSet<>();
				for (Layout path : station.paths())
					for (Layout.Block block : path.blocks())
						chunks.add(chunk(block.x(), block.z()));
				for (long chunk : chunks)
					assertTrue(nearby(plan, chunk).hubs().contains(station), "the station of cell " + cx + "," + cz
						+ " is missing in chunk " + (int) (chunk >> 32) + "," + (int) chunk);
			}
		assertTrue(routes > 20 && stations > 10, routes + " routes and " + stations + " stations are too few to tell");
	}

	private static long chunk(int x, int z) {
		return ((long) (x >> 4) << 32) | ((z >> 4) & 0xFFFFFFFFL);
	}

	private static NetworkPlan.Nearby nearby(NetworkPlan plan, long chunk) {
		int x = (int) (chunk >> 32) << 4;
		int z = (int) chunk << 4;
		return plan.nearby(x, z, x + 15, z + 15);
	}

	/** With nothing in the way a line is a line: a jog onto the next station's axis and no more. */
	@Test
	void routesOverLevelGroundAreNearlyStraight() {
		NetworkPlan plan = new NetworkPlan(3L, new LakeTerrain(), PlanRules.NEWEST);
		int routes = 0;
		for (int cx = -2; cx <= 1; cx++)
			for (int cz = -2; cz <= 1; cz++)
				for (Dir dir : new Dir[] { Dir.E, Dir.S }) {
					Route route = plan.route(cx, cz, dir);
					assertNotNull(route, plan.attempt(cx, cz, dir).failure());
					routes++;
					int curves = 0;
					for (Layout.Link link : route.layout().links())
						curves += link == Layout.Link.TURN ? 1 : 0;
					assertTrue(curves <= 4, "the route from cell " + cx + "," + cz + " " + dir + " has " + curves + " curves");
					for (Layout.Block block : route.layout().blocks())
						assertTrue(Math.abs(dir.stepsTo(block.dir())) <= 1, "the route from cell " + cx + "," + cz + " " + dir
							+ " heads " + block.dir() + " at " + block);
				}
		assertEquals(32, routes);
	}

	@Test
	void aCellWithoutRoomForATerminalGetsACentralStation() {
		NetworkPlan level = new NetworkPlan(3L, new LakeTerrain(), PlanRules.NEWEST);
		int cx = 0;
		while (level.hub(cx, 0).kind() != Hub.Kind.MEGA)
			cx++;
		// an island in the middle of the cell, wide enough for any station but a terminal
		int x = cx * NetworkPlan.CELL + 512;
		int z = 512;
		int land = 75;
		Terrain island = new LakeTerrain(new int[] { x - 2000, -2000, x - land - 1, 2000 },
			new int[] { x + land + 1, -2000, x + 2000, 2000 }, new int[] { x - land, -2000, x + land, z - land - 1 },
			new int[] { x - land, z + land + 1, x + land, 2000 });
		Hub hub = new NetworkPlan(3L, island, PlanRules.NEWEST).hub(cx, 0);
		assertNotNull(hub, "the island has room for a station");
		assertEquals(Hub.Kind.GRAND, hub.kind());
		assertEquals(StationNames.name(3L, cx, 0, Hub.Kind.GRAND), hub.name());
		assertEquals(x, hub.x());
		assertEquals(z, hub.z());
	}

	/** A status report must not count the borders of cells without a station as lines that failed. */
	@Test
	void statsCountOnlyLinesBetweenTwoStationsAsMissing() {
		// sea west of the origin, and a strait too wide to bridge between the stations of cells 0,0 and 1,0
		Terrain terrain = new LakeTerrain(new int[] { -4000, -4000, -1, 4000 }, new int[] { 800, -4000, 1320, 4000 });
		for (PlanRules rules : PlanRules.all()) {
			NetworkPlan plan = new NetworkPlan(5L, terrain, rules);
			assertEquals(NetworkPlan.Missing.NO_STATION, plan.attempt(-1, 0, Dir.E).reason());
			assertEquals(NetworkPlan.Missing.OPEN_WATER, plan.attempt(0, 0, Dir.E).reason());
			assertNotNull(plan.route(0, 0, Dir.S));
			NetworkPlan.Stats stats = plan.stats();
			assertEquals(3, stats.hubs(), "version " + rules.version());
			assertEquals(1, stats.emptyCells());
			assertEquals(1, stats.routes());
			assertEquals(1, stats.missingRoutes());
		}
	}

	@Test
	void profileStaysWithinGradeOnSteepTerrain() {
		NetworkPlan plan = new NetworkPlan(7L, new SyntheticTerrain(40), PlanRules.NEWEST);
		int checked = 0;
		for (int cx = 0; cx < 2; cx++)
			for (int cz = 0; cz < 2; cz++)
				for (Dir dir : new Dir[] { Dir.E, Dir.S }) {
					Route route = plan.route(cx, cz, dir);
					if (route == null)
						continue;
					checked++;
					// Layout's constructor validates every link; check the height never jumps between neighbours
					List<Layout.Block> blocks = route.layout().blocks();
					for (int i = 1; i < blocks.size(); i++)
						if (route.layout().links().get(i - 1) != Layout.Link.RAMP)
							assertEquals(blocks.get(i - 1).y(), blocks.get(i).y());
				}
		assertTrue(checked > 0, "no route on steep terrain");
	}

	@Test
	void noRampIsSteeperThanTheGrade() {
		NetworkPlan plan = new NetworkPlan(1L, new SyntheticTerrain(24), PlanRules.NEWEST);
		int checked = 0;
		for (int cx = -2; cx <= 1; cx++)
			for (int cz = -2; cz <= 1; cz++)
				for (Dir dir : new Dir[] { Dir.E, Dir.S }) {
					Route route = plan.route(cx, cz, dir);
					if (route == null)
						continue;
					checked++;
					ProfileBuilderTest.assertWithinGrade(route.layout());
				}
		assertTrue(checked > 20, "only " + checked + " routes");
	}

	/** {stations that stand in a village, blocks of track that run through one} among a plan's cells -2..1. */
	private static int[] inVillages(NetworkPlan plan, Terrain terrain) {
		List<int[]> villages = terrain.villages(-3 * NetworkPlan.CELL, -3 * NetworkPlan.CELL, 3 * NetworkPlan.CELL, 3
			* NetworkPlan.CELL);
		assertTrue(villages.size() > 20, "only " + villages.size() + " villages");
		// as far as the game lets a village's streets and houses reach from its centre
		int reach = 80;
		int[] in = new int[2];
		for (int cx = -2; cx <= 1; cx++)
			for (int cz = -2; cz <= 1; cz++) {
				Hub hub = plan.hub(cx, cz);
				for (int[] village : villages)
					if (hub != null && Math.abs(hub.x() - village[0]) <= hub.halfX() + reach && Math.abs(hub.z() - village[1])
						<= hub.halfZ() + reach)
						in[0]++;
				for (Dir dir : new Dir[] { Dir.E, Dir.S }) {
					Route route = plan.route(cx, cz, dir);
					if (route == null)
						continue;
					for (Layout.Block block : route.layout().blocks())
						for (int[] village : villages)
							if (Math.abs(block.x() - village[0]) <= reach && Math.abs(block.z() - village[1]) <= reach)
								in[1]++;
				}
			}
		return in;
	}

	/** A line still clips the edge of a village that lies right before a station with no other place to stand. */
	@Test
	void stationsAndLinesKeepOutOfVillages() {
		Terrain terrain = new SyntheticTerrain(24);
		int[] heedless = inVillages(new NetworkPlan(1L, terrain, PlanRules.V2), terrain);
		assertTrue(heedless[0] > 0 && heedless[1] > 100, "version 2 has " + heedless[0] + " stations and " + heedless[1]
			+ " blocks of track in villages");
		int[] heedful = inVillages(new NetworkPlan(1L, terrain, PlanRules.NEWEST), terrain);
		assertEquals(0, heedful[0], "stations in villages");
		assertTrue(heedful[1] * 3 <= heedless[1], heedful[1] + " blocks of track in villages, " + heedless[1]
			+ " by version 2");
	}

	@Test
	void aStraitOfTheWidestWaterALineMayCrossIsBridged() {
		Terrain strait = new LakeTerrain(new int[] { 768, -4000, 767 + NetworkPlan.MAX_WATER_BLOCKS, 4000 });
		NetworkPlan plan = new NetworkPlan(1L, strait, PlanRules.NEWEST);
		assertNotNull(plan.route(0, 0, Dir.E), plan.attempt(0, 0, Dir.E).failure());
	}

	/** A station 140 blocks above the next is reached where the steep grade just fits the straight between them. */
	@Test
	void aPlateauIsClimbedByTheSteepGrade() {
		Terrain plateau = new Terrain() {

			@Override
			public int surface(int x, int z) {
				return x < 900 ? 70 : 210;
			}

			@Override
			public int floor(int x, int z) {
				return surface(x, z);
			}

			@Override
			public int seaLevel() {
				return 63;
			}

			@Override
			public int minY() {
				return -64;
			}

			@Override
			public int maxY() {
				return 320;
			}
		};
		NetworkPlan plan = new NetworkPlan(1L, plateau, PlanRules.NEWEST);
		Route route = plan.route(0, 0, Dir.E);
		assertNotNull(route, plan.attempt(0, 0, Dir.E).failure());
		assertEquals(140, plan.hub(1, 0).y() - plan.hub(0, 0).y());
		ProfileBuilderTest.assertWithinGrade(route.layout());
	}

	/**
	 * Paths of different routes must stay apart, except where a hub branch meets the main line it leaves from and
	 * where a route meets the hub track at a port.
	 */
	private static void assertApart(Layout a, Layout b) {
		if (a.maxX() + 8 < b.minX() || b.maxX() + 8 < a.minX() || a.maxZ() + 8 < b.minZ() || b.maxZ() + 8 < a.minZ())
			return;
		List<Layout.Block> ab = a.blocks();
		List<Layout.Block> bb = b.blocks();
		for (Layout.Block p : ab)
			for (Layout.Block q : bb) {
				double d = Math.hypot(p.x() - q.x(), p.z() - q.z());
				if (d >= 7)
					continue;
				boolean nearJoint = nearEnd(ab, p) || nearEnd(bb, q);
				if (!nearJoint)
					fail("paths come within " + d + " blocks at " + p + " and " + q);
			}
	}

	private static boolean nearEnd(List<Layout.Block> blocks, Layout.Block p) {
		Layout.Block first = blocks.getFirst();
		Layout.Block last = blocks.getLast();
		return Math.hypot(p.x() - first.x(), p.z() - first.z()) < 24 || Math.hypot(p.x() - last.x(), p.z() - last.z())
			< 24;
	}
}
