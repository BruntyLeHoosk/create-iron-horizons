package cz.brunty.railgen.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.junit.jupiter.api.Test;

import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.plan.NetworkPlan;
import cz.brunty.railgen.plan.PlanRules;
import cz.brunty.railgen.plan.SyntheticTerrain;

class NetworkQueriesTest {

	@Test
	void stationsWithinAreExactlyThoseInTheDistance() {
		NetworkPlan plan = new NetworkPlan(77L, new SyntheticTerrain(18), PlanRules.NEWEST);
		double reach = 2.5 * NetworkPlan.CELL;
		// from the corners of a cell and from negative cells, where a square of cells and a circle differ most
		double[][] askers = { { 3, 5 }, { NetworkPlan.CELL - 2, NetworkPlan.CELL - 2 }, { -1, -1 },
			{ -3.5 * NetworkPlan.CELL, 2.25 * NetworkPlan.CELL } };
		for (double[] at : askers) {
			List<Hub> expected = new ArrayList<>();
			int cx = NetworkPlan.cellOf((int) Math.floor(at[0]));
			int cz = NetworkPlan.cellOf((int) Math.floor(at[1]));
			for (int dx = -5; dx <= 5; dx++)
				for (int dz = -5; dz <= 5; dz++) {
					Hub hub = plan.hub(cx + dx, cz + dz);
					if (hub != null && NetworkQueries.distance(hub, at[0], at[1]) <= reach)
						expected.add(hub);
				}
			expected.sort(Comparator.comparingDouble(hub -> NetworkQueries.distance(hub, at[0], at[1])));
			assertFalse(expected.isEmpty(), "the terrain has stations around " + at[0] + ", " + at[1]);
			assertEquals(expected, NetworkQueries.stationsWithin(plan, at[0], at[1], reach).join());
		}
	}
}
