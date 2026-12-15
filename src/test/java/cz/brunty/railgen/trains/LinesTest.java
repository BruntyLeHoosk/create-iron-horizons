package cz.brunty.railgen.trains;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import cz.brunty.railgen.plan.Dir;
import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.plan.HubPlan;
import cz.brunty.railgen.plan.NetworkPlan;
import cz.brunty.railgen.plan.PlanRules;
import cz.brunty.railgen.plan.SyntheticTerrain;
import cz.brunty.railgen.query.NetworkQueries;
import net.minecraft.core.BlockPos;

class LinesTest {

	@Test
	void linesAreWorkingStationsInARowJoinedByRoutesAndNeverShareOne() {
		NetworkPlan plan = new NetworkPlan(12345L, new SyntheticTerrain(24), PlanRules.NEWEST);
		Set<Long> used = new HashSet<>();
		for (boolean colossus : new boolean[] { true, false, false }) {
			Lines.Line line = Lines.find(plan, 0, 0, colossus, used, Set.of());
			assertNotNull(line, colossus ? "no line for the Colossus" : "no regional line");
			List<Lines.Stop> stops = line.stops();
			int fewest = colossus ? Lines.COLOSSUS_MIN_STOPS : Lines.REGIONAL_MIN_STOPS;
			int most = colossus ? Lines.COLOSSUS_STOPS : Lines.REGIONAL_STOPS;
			assertTrue(stops.size() >= fewest && stops.size() <= most, stops.size() + " stops");
			for (Lines.Stop stop : stops) {
				assertTrue(used.add(stop.cell()), stop.name() + " is on two lines");
				assertNotEquals(Hub.Kind.ABANDONED, plan.hub(stop.cellX(), stop.cellZ()).kind(), stop.name());
			}
			for (int i = 0; i + 1 < stops.size(); i++) {
				Lines.Stop a = stops.get(i);
				Lines.Stop b = stops.get(i + 1);
				Dir side = Arrays.stream(NetworkQueries.SIDES)
					.filter(d -> a.cellX() + d.dx == b.cellX() && a.cellZ() + d.dz == b.cellZ()).findFirst().orElse(null);
				assertNotNull(side, a.name() + " and " + b.name() + " are not neighbours");
				assertNotNull(plan.link(a.cellX(), a.cellZ(), side), "no route joins " + a.name() + " and " + b.name());
			}
		}
	}

	@Test
	void theColossusNeverHasToSetBackOnItsWay() {
		NetworkPlan plan = new NetworkPlan(12345L, new SyntheticTerrain(24), PlanRules.NEWEST);
		int found = 0;
		for (int scx = -6; scx <= 6; scx += 3)
			for (int scz = -6; scz <= 6; scz += 3) {
				Lines.Line line = Lines.find(plan, scx, scz, true, Set.of(), Set.of());
				if (line == null)
					continue;
				found++;
				List<Lines.Stop> stops = line.stops();
				for (int i = 1; i + 1 < stops.size(); i++) {
					Dir in = side(stops.get(i - 1), stops.get(i));
					Dir out = side(stops.get(i), stops.get(i + 1));
					assertFalse(Lines.setsBack(in, out), "the Colossus has to set back at " + stops.get(i).name());
				}
			}
		assertTrue(found > 0, "no line for the Colossus anywhere");
	}

	@Test
	void aCornerNeedsSettingBackWhereTheBranchLeavesTheMainLineTheOtherWay() {
		NetworkPlan plan = new NetworkPlan(12345L, new SyntheticTerrain(24), PlanRules.NEWEST);
		int both = 0;
		for (int cx = -4; cx <= 4; cx++)
			for (int cz = -4; cz <= 4; cz++) {
				HubPlan hub = plan.hubPlan(cx, cz);
				if (hub == null || hub.northBranch() == null || hub.southBranch() == null)
					continue;
				both++;
				Dir toNorth = hub.northBranch().blocks().getFirst().dir();
				Dir toSouth = hub.southBranch().blocks().getFirst().dir();
				assertFalse(Lines.setsBack(toNorth, Dir.N));
				assertTrue(Lines.setsBack(toNorth.opposite(), Dir.N));
				assertFalse(Lines.setsBack(toSouth, Dir.S));
				assertTrue(Lines.setsBack(toSouth.opposite(), Dir.S));
				// a train from a branch runs onto the main line against the way the branch leaves it
				assertFalse(Lines.setsBack(Dir.S, toNorth.opposite()));
				assertTrue(Lines.setsBack(Dir.S, toNorth));
				assertFalse(Lines.setsBack(Dir.N, toSouth.opposite()));
				assertTrue(Lines.setsBack(Dir.N, toSouth));
				assertEquals(toNorth.opposite() != toSouth, Lines.setsBack(Dir.S, Dir.S));
				assertEquals(toSouth.opposite() != toNorth, Lines.setsBack(Dir.N, Dir.N));
			}
		assertTrue(both > 0, "no station with both branches");
	}

	@Test
	void aLineLeftOutIsNotFoundAgainFromItsOtherEnd() {
		NetworkPlan plan = new NetworkPlan(12345L, new SyntheticTerrain(24), PlanRules.NEWEST);
		Lines.Line line = Lines.find(plan, 0, 0, false, Set.of(), Set.of());
		long first = line.stops().getFirst().cell();
		long last = line.stops().getLast().cell();
		assertEquals(Lines.key(first, last), Lines.key(last, first));
		Lines.Line other = Lines.find(plan, 0, 0, false, Set.of(), Set.of(line.key()));
		assertNotNull(other, "no other regional line");
		assertNotEquals(Set.of(first, last), Set.of(other.stops().getFirst().cell(), other.stops().getLast().cell()));
	}

	@Test
	void theColossusSetsOffAnyWayButSouth() {
		List<Lines.Stop> east = stops(new int[][] { { 0, 0 }, { 1, 0 }, { 2, 0 } });
		assertEquals(1, Lines.departure(east, 0));
		assertEquals(1, Lines.departure(east, 1));
		assertEquals(-1, Lines.departure(east, 2));
		List<Lines.Stop> south = stops(new int[][] { { 0, 0 }, { 0, 1 }, { 0, 2 } });
		assertEquals(0, Lines.departure(south, 0));
		assertEquals(-1, Lines.departure(south, 1));
		assertEquals(-1, Lines.departure(south, 2));
		List<Lines.Stop> north = stops(new int[][] { { 0, 0 }, { 0, -1 }, { 0, -2 } });
		assertEquals(1, Lines.departure(north, 0));
		assertEquals(1, Lines.departure(north, 1));
		assertEquals(0, Lines.departure(north, 2));
	}

	private static List<Lines.Stop> stops(int[][] cells) {
		List<Lines.Stop> stops = new ArrayList<>();
		for (int[] cell : cells)
			stops.add(new Lines.Stop("Stop " + stops.size(), BlockPos.ZERO, cell[0], cell[1]));
		return stops;
	}

	private static Dir side(Lines.Stop a, Lines.Stop b) {
		return Arrays.stream(NetworkQueries.SIDES)
			.filter(d -> a.cellX() + d.dx == b.cellX() && a.cellZ() + d.dz == b.cellZ()).findFirst().orElseThrow();
	}
}
