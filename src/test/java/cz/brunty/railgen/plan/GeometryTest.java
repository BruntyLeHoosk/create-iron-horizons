package cz.brunty.railgen.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class GeometryTest {

	@Test
	void everyTurnHasBalancedTangentsLongEnoughForCreate() {
		for (Dir dir : Dir.values())
			for (int side : new int[] { -1, 1 })
				for (Move.Radius r : Move.Radius.values()) {
					Cursor from = new Cursor(100, -40, dir);
					Cursor to = from.advance(new Move.Turn(side, r));
					assertEquals(dir.rotate(side), to.dir());
					double[] tan = Geometry.tangents(from, to);
					assertNotNull(tan, dir + " " + side + " " + r);
					assertTrue(Math.abs(tan[0] - tan[1]) < 0.5, "unbalanced " + dir + " " + side + " " + r);
					// Create refuses 45 degree curves whose shorter tangent is below 3.25 blocks
					assertTrue(Math.min(tan[0], tan[1]) - 0.1 >= 3.25, "too sharp " + dir + " " + side + " " + r);
				}
	}

	@Test
	void turnReversedByOppositeTurnFromOppositeHeading() {
		for (Dir dir : Dir.values())
			for (int side : new int[] { -1, 1 })
				for (Move.Radius r : Move.Radius.values()) {
					Cursor from = new Cursor(0, 0, dir);
					Cursor to = from.advance(new Move.Turn(side, r));
					Cursor back = new Cursor(to.x(), to.z(), to.dir().opposite()).advance(new Move.Turn(-side, r));
					assertEquals(new Cursor(0, 0, dir.opposite()), back, dir + " " + side + " " + r);
				}
	}

	@Test
	void samplesEndOnTheLastBlock() {
		Cursor c = new Cursor(5, 5, Dir.NE);
		for (Move m : List.of(new Move.Straight(7), new Move.Turn(1, Move.Radius.MEDIUM))) {
			Cursor end = c.advance(m);
			double[] last = new double[2];
			Geometry.samples(c, m, 0.7, (x, z, arc) -> {
				last[0] = x;
				last[1] = z;
			});
			assertEquals(end.x() + 0.5, last[0], 1e-9);
			assertEquals(end.z() + 0.5, last[1], 1e-9);
		}
	}

	@Test
	void hubBranchesEndNextToTheirPorts() {
		Hub hub = new Hub(0, 0, 500, 80, 520, "Test", Hub.Kind.HALT);
		HubPlan plan = HubPlan.of(hub, true, true);
		assertEquals(3, plan.paths().size());
		Layout.Block mainEnd = plan.main().blocks().getLast();
		Cursor east = hub.port(Dir.E);
		assertEquals(east.x() - 1, mainEnd.x());
		assertEquals(east.z(), mainEnd.z());
	}
}
