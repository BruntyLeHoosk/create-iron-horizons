package cz.brunty.railgen.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class RouteSearchTest {

	private static final Region ANYWHERE = (x, z) -> true;

	@Test
	void everyLandingEndsOnTheGoalWithoutTurningAwayFromIt() {
		int landed = 0;
		for (Dir heading : new Dir[] { Dir.E, Dir.S }) {
			Cursor goal = new Cursor(-40, 25, heading);
			Dir right = heading.rotate(2);
			for (int along = -5; along <= 140; along++)
				for (int lateral = -45; lateral <= 45; lateral++)
					for (int turned = -1; turned <= 1; turned++) {
						Cursor from = new Cursor(goal.x() - heading.dx * along - right.dx * lateral, goal.z() - heading.dz * along
							- right.dz * lateral, heading.rotate(turned));
						List<List<Move>> landings = new ArrayList<>();
						RouteSearch.landings(from, goal, landings);
						for (List<Move> landing : landings) {
							Cursor at = from;
							for (Move move : landing) {
								at = at.advance(move);
								assertTrue(Math.abs(heading.stepsTo(at.dir())) <= 1, "landing " + landing + " from " + from
									+ " turns away from the goal");
							}
							assertEquals(goal, at, "landing " + landing + " from " + from);
							landed++;
						}
						// with room ahead, track on the goal's heading can always be brought onto the axis
						if (turned == 0 && along >= 80 + Math.abs(lateral))
							assertFalse(landings.isEmpty(), "no landing from " + from + " on " + goal);
					}
		}
		assertTrue(landed > 10_000, "only " + landed + " landings tried");
	}

	@Test
	void flatGroundIsCrossedByOneJogOrTwoWideOnes() {
		TerrainCache terrain = new TerrainCache(new LakeTerrain(), 32);
		// sideways offsets of the goal, and the curves they take: none of them small
		int[][] cases = { { 0, 0 }, { 3, 4 }, { 9, 4 }, { 12, 2 }, { 16, 2 }, { 150, 2 }, { -220, 2 } };
		for (int[] offset : cases) {
			Cursor start = new Cursor(0, 0, Dir.E);
			Cursor goal = new Cursor(800, offset[0], Dir.E);
			RouteSearch.Result result = RouteSearch.find(start, goal, ANYWHERE, terrain);
			assertNotNull(result.moves(), result.describe());
			int curves = 0;
			Cursor at = start;
			for (Move move : result.moves()) {
				at = at.advance(move);
				if (move instanceof Move.Turn turn) {
					curves++;
					assertTrue(turn.radius() != Move.Radius.SMALL, "offset " + offset[0] + ": " + result.moves());
				}
			}
			assertEquals(goal, at);
			assertEquals(offset[1], curves, "offset " + offset[0] + ": " + result.moves());
		}
	}

	@Test
	void aLakeInTheWayIsGoneAround() {
		// 300 blocks of water across the straight line, with dry land 200 blocks to the north of it
		int[] lake = { 300, -200, 600, 400 };
		TerrainCache terrain = new TerrainCache(new LakeTerrain(lake), 32);
		Cursor start = new Cursor(0, 0, Dir.E);
		Cursor goal = new Cursor(900, 0, Dir.E);
		RouteSearch.Result result = RouteSearch.find(start, goal, ANYWHERE, terrain);
		assertNotNull(result.moves(), result.describe());
		Cursor at = start;
		int curves = 0;
		// the search knows the shore only to the nearest lattice node
		int shore = 32;
		for (Move move : result.moves()) {
			Geometry.samples(at, move, 4, (x, z, arc) -> assertFalse(x > lake[0] + shore && x < lake[2] - shore && z > lake[1]
				+ shore && z < lake[3] - shore, "the route crosses the lake at " + x + "," + z + ": " + result.moves()));
			at = at.advance(move);
			curves += move instanceof Move.Turn ? 1 : 0;
		}
		assertEquals(goal, at);
		assertTrue(curves <= 6, curves + " curves around one lake: " + result.moves());
	}

	/** The search costs its moves from tables of sample points; they must agree with the geometry they stand for. */
	@Test
	void aMoveCostsWhatItsGeometrySays() {
		TerrainCache terrain = new TerrainCache(new SyntheticTerrain(24), 32);
		RouteSearch.Weights w = RouteSearch.AROUND;
		RouteSearch search = new RouteSearch(new Cursor(0, 0, Dir.E), ANYWHERE, terrain, w, RouteSearch.CARE,
			Double.MAX_VALUE);
		List<Move> moves = new ArrayList<>(List.of(new Move.Straight(1), new Move.Straight(11), new Move.Straight(37)));
		for (Move.Radius radius : Move.Radius.values()) {
			moves.add(new Move.Turn(1, radius));
			moves.add(new Move.Turn(-1, radius));
		}
		for (Dir dir : Dir.values())
			for (Move move : moves) {
				Cursor from = new Cursor(-437 + 61 * dir.ordinal(), 215 - 97 * dir.ordinal(), dir);
				double[] sum = new double[4];
				double[] last = { terrain.approxSurface(from.x() + 0.5, from.z() + 0.5) };
				Geometry.samples(from, move, 2.0, (x, z, arc) -> {
					double height = terrain.approxSurface(x, z);
					sum[0] += Math.abs(height - last[0]);
					last[0] = height;
					int depth = terrain.approxWaterDepth(x, z);
					sum[1] += depth > 0 ? 1 : 0;
					sum[2] += depth > RouteSearch.DEEP_WATER ? 1 : 0;
					sum[3]++;
				});
				double length = Geometry.length(from, move);
				double expected = length + w.slope() * sum[0] + (w.water() * sum[1] + w.deepWater() * sum[2]) * length / sum[3]
					+ (move instanceof Move.Turn turn ? w.curve(turn.radius()) : 0);
				assertEquals(expected, search.evaluate(from, move), 1e-6, move + " from " + from);
			}
	}

	@Test
	void aMoveOutOfTheRegionIsRefused() {
		TerrainCache terrain = new TerrainCache(new LakeTerrain(), 32);
		RouteSearch search = new RouteSearch(new Cursor(0, 0, Dir.E), (x, z) -> x < 20, terrain, RouteSearch.AROUND,
			RouteSearch.CARE, Double.MAX_VALUE);
		assertTrue(search.evaluate(new Cursor(0, 0, Dir.E), new Move.Straight(19)) > 0);
		assertEquals(-1, search.evaluate(new Cursor(0, 0, Dir.E), new Move.Straight(20)));
		assertEquals(-1, search.evaluate(new Cursor(5, 0, Dir.E), new Move.Turn(1, Move.Radius.LARGE)));
	}
}
