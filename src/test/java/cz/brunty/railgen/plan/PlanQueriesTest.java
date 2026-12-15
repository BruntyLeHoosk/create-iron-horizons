package cz.brunty.railgen.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import org.junit.jupiter.api.Test;

class PlanQueriesTest {

	@Test
	void everyNameIsReadBackToItsKindAndCell() {
		long seed = 4242L;
		for (Hub.Kind kind : Hub.Kind.values())
			for (int cx = -60; cx <= 60; cx += 7)
				for (int cz = -50; cz <= 50; cz += 9) {
					String name = StationNames.name(seed, cx, cz, kind);
					StationNames.Parsed parsed = StationNames.parse(seed, name);
					assertNotNull(parsed, name);
					assertEquals(kind, parsed.kind(), name);
					assertEquals(Math.floorMod(cx, StationNames.CYCLE_X), parsed.cellX(), name);
					assertEquals(Math.floorMod(cz, StationNames.CYCLE_Z), parsed.cellZ(), name);
				}
	}

	@Test
	void namesAreReadLeniently() {
		long seed = 4242L;
		String name = StationNames.name(seed, 3, -2, Hub.Kind.GRAND);
		StationNames.Parsed exact = StationNames.parse(seed, name);
		assertEquals(exact, StationNames.parse(seed, "  " + name.toUpperCase() + "  "));
		assertEquals(exact, StationNames.parse(seed, name + " 2"), "a platform's own name");
		assertNull(StationNames.parse(seed, "Nowhere Junction"));
		assertNull(StationNames.parse(seed, name.replace(" Central", " Halt").replace(name.split(" ")[0], "Xyzzy")));
	}

	@Test
	void namesAreUniqueWithinTheirCycle() {
		for (long seed : new long[] { 4242L, -7L, 1L << 40 }) {
			List<String> names = windowNames(seed, -20, -11);
			assertEquals(names.size(), new HashSet<>(names).size(), "seed " + seed);
		}
	}

	@Test
	void namesFitTheMapPackets() {
		// the map's packets carry station names of up to 64 characters
		for (String name : windowNames(4242L, 0, 0))
			assertTrue(name.length() <= 64, name);
	}

	@Test
	void locateFindsTheNearestStationOfThatName() {
		NetworkPlan plan = new NetworkPlan(77L, new SyntheticTerrain(18), PlanRules.NEWEST);
		Hub hub = null;
		for (int cx = 0; cx < 3 && hub == null; cx++)
			for (int cz = 0; cz < 3 && hub == null; cz++)
				hub = plan.hub(cx, cz);
		assertNotNull(hub);
		Hub found = plan.locate(hub.name(), 0, 0, 1);
		assertEquals(hub, found);
		assertEquals(hub, plan.locate(hub.name().toLowerCase(), 1, 1, 1));
		assertNull(plan.locate("Nowhere Junction", 0, 0, 1));
	}

	@Test
	void journeyFollowsPlannedRoutes() {
		NetworkPlan plan = new NetworkPlan(12345L, new SyntheticTerrain(24), PlanRules.NEWEST);
		Hub from = null;
		Hub to = null;
		for (int cx = 0; cx < 3; cx++)
			for (int cz = 0; cz < 3; cz++) {
				Hub h = plan.hub(cx, cz);
				if (h == null)
					continue;
				if (from == null)
					from = h;
				to = h;
			}
		assertNotNull(from);
		int[] area = Journeys.area(from, to, 1);
		Journeys.Journey journey = Journeys.find(plan, from, to, area);
		assertNotNull(journey, "no way between " + from.name() + " and " + to.name());
		assertEquals(from, journey.stops().getFirst());
		assertEquals(to, journey.stops().getLast());
		assertEquals(journey.stops().size() - 1, journey.legs().size());
		for (int i = 0; i + 1 < journey.stops().size(); i++) {
			Hub a = journey.stops().get(i);
			Hub b = journey.stops().get(i + 1);
			assertEquals(1, Math.abs(a.cellX() - b.cellX()) + Math.abs(a.cellZ() - b.cellZ()), "stops are neighbours");
			assertTrue(journey.legs().get(i) > 500, "a leg between hubs is long: " + journey.legs().get(i));
		}
	}

	@Test
	void summaryMeasuresTheRoute() {
		NetworkPlan plan = new NetworkPlan(12345L, new SyntheticTerrain(24), PlanRules.NEWEST);
		Route route = plan.route(0, 0, Dir.E);
		assertNotNull(route);
		RouteSummary summary = RouteSummary.of(route);
		assertTrue(summary.length() >= route.layout().blocks().size() - 1, "length " + summary.length());
		assertTrue(summary.bridged() + summary.tunnelled() <= summary.length());
		assertEquals(0, summary.line().length % 3);
		Layout.Block first = route.layout().blocks().getFirst();
		Layout.Block last = route.layout().blocks().getLast();
		int[] line = summary.line();
		assertEquals(first.x(), line[0]);
		assertEquals(first.z(), line[1]);
		assertEquals(last.x(), line[line.length - 3]);
		assertEquals(last.z(), line[line.length - 2]);
		assertTrue(line.length / 3 < route.layout().blocks().size(), "the line keeps only the corners");
	}

	/** The names of every kind of station in every cell of one cycle, starting at cell (cx, cz). */
	private static List<String> windowNames(long seed, int cx, int cz) {
		List<String> names = new ArrayList<>();
		for (int x = cx; x < cx + StationNames.CYCLE_X; x++)
			for (int z = cz; z < cz + StationNames.CYCLE_Z; z++)
				for (Hub.Kind kind : Hub.Kind.values())
					names.add(StationNames.name(seed, x, z, kind));
		return names;
	}
}
