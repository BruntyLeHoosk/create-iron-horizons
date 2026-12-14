package cz.brunty.railgen.trains;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import cz.brunty.railgen.plan.Dir;
import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.plan.NetworkPlan;
import cz.brunty.railgen.plan.PlanRules;
import cz.brunty.railgen.plan.SyntheticTerrain;
import cz.brunty.railgen.query.NetworkQueries;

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
}
