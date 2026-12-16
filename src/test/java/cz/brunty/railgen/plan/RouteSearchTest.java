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
	private static final int GROUND = LakeTerrain.GROUND;
	private static final Villages NO_VILLAGES = new Villages(new LakeTerrain(), 0, 0, 0, 0);

	private static RouteSearch.Result find(Cursor start, Cursor goal, Terrain terrain) {
		return RouteSearch.find(start, terrain.surface(start.x(), start.z()), goal, terrain.surface(goal.x(), goal.z()),
			ANYWHERE, NO_VILLAGES, new TerrainCache(terrain, 32));
	}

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
		// sideways offsets of the goal, and the curves they take: none of them small
		int[][] cases = { { 0, 0 }, { 3, 4 }, { 9, 4 }, { 12, 2 }, { 16, 2 }, { 150, 2 }, { -220, 2 } };
		for (int[] offset : cases) {
			Cursor start = new Cursor(0, 0, Dir.E);
			Cursor goal = new Cursor(800, offset[0], Dir.E);
			RouteSearch.Result result = find(start, goal, new LakeTerrain());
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
		Cursor start = new Cursor(0, 0, Dir.E);
		Cursor goal = new Cursor(900, 0, Dir.E);
		RouteSearch.Result result = find(start, goal, new LakeTerrain(lake));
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

	/** Level ground with a table mountain {minX, minZ, maxX, maxZ} that stands {@code height} blocks over it. */
	private static Terrain mesa(int height, int... mesa) {
		return new Terrain() {

			@Override
			public int surface(int x, int z) {
				return x >= mesa[0] && x <= mesa[2] && z >= mesa[1] && z <= mesa[3] ? GROUND + height : GROUND;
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
	}

	/**
	 * The relief alone makes little of a mountain with a level top: a climb and a descent. The track cannot climb it
	 * and would run through it in a tunnel most of the way.
	 */
	@Test
	void aMountainTheTrackCannotClimbIsGoneAround() {
		Terrain terrain = mesa(40, 100, -120, 1100, 120);
		Cursor start = new Cursor(0, 0, Dir.E);
		RouteSearch.Result result = find(start, new Cursor(1200, 0, Dir.E), terrain);
		assertNotNull(result.moves(), result.describe());
		Cursor at = start;
		for (Move move : result.moves()) {
			// the lattice blurs the mountain's edge by one of its cells
			Geometry.samples(at, move, 2.0, (x, z, arc) -> assertTrue(x < 132 || x > 1068 || Math.abs(z) > 88, "track at "
				+ x + "," + z + " runs through the mountain: " + result.moves()));
			at = at.advance(move);
		}
	}

	/** A curve cannot climb: where the track has all the way to its goal to climb, a curve puts it behind. */
	@Test
	void aCurveCostsMoreWhereTheTrackHasHeightToGain() {
		Cursor from = new Cursor(0, 0, Dir.E);
		Cursor goal = new Cursor(800, 0, Dir.E);
		Move curve = new Move.Turn(1, Move.Radius.LARGE);
		Cursor end = from.advance(curve);
		double level = search(new LakeTerrain(), ANYWHERE, goal, GROUND).evaluate(from, curve, GROUND, GradeLine.GROUND);
		double climbing = search(new LakeTerrain(), ANYWHERE, goal, GROUND + ProfileBuilder.MAX_GRADE * 800).evaluate(from,
			curve, GROUND, GradeLine.GROUND);
		double behind = ProfileBuilder.MAX_GRADE * (800 - Math.max(800 - end.x(), Math.abs(end.z())) - (Math.sqrt(2) - 1)
			* Math.min(800 - end.x(), Math.abs(end.z())));
		assertTrue(behind > 1, "the curve leaves the track " + behind + " blocks behind");
		assertEquals(level + RouteSearch.AROUND.unreached() * behind, climbing, 1e-6);
	}

	@Test
	void aVillageInTheWayIsGoneAround() {
		Terrain terrain = new LakeTerrain().withVillages(new int[] { 450, 10 });
		Cursor start = new Cursor(0, 0, Dir.E);
		Cursor goal = new Cursor(900, 0, Dir.E);
		RouteSearch.Result result = RouteSearch.find(start, GROUND, goal, GROUND, ANYWHERE, new Villages(terrain, 0, -512,
			900, 512), new TerrainCache(terrain, 32));
		assertNotNull(result.moves(), result.describe());
		Cursor at = start;
		for (Move move : result.moves()) {
			Geometry.samples(at, move, 2.0, (x, z, arc) -> assertTrue(Math.abs(x - 450) > 80 || Math.abs(z - 10) > 80,
				"track at " + x + "," + z + " runs through the village: " + result.moves()));
			at = at.advance(move);
		}
	}

	private static List<Move> everyKindOfMove() {
		List<Move> moves = new ArrayList<>(List.of(new Move.Straight(1), new Move.Straight(11), new Move.Straight(37)));
		for (Move.Radius radius : Move.Radius.values()) {
			moves.add(new Move.Turn(1, radius));
			moves.add(new Move.Turn(-1, radius));
		}
		return moves;
	}

	private static RouteSearch search(Terrain terrain, Region region, Cursor goal, double goalHeight) {
		return new RouteSearch(new Cursor(0, 0, Dir.E), GROUND, goal, goalHeight, region, NO_VILLAGES, new TerrainCache(
			terrain, 32), RouteSearch.AROUND, RouteSearch.CARE, Double.MAX_VALUE);
	}

	/**
	 * The search costs its moves from tables of sample points; they must agree with the geometry they stand for. Over
	 * open water, with the track at the height of its deck, a move costs its length, its curve and the water under its
	 * samples.
	 */
	@Test
	void aMoveCostsWhatItsGeometrySays() {
		Terrain lakes = new LakeTerrain(new int[] { -480, 96, -352, 256 }, new int[] { -64, -480, 96, -288 });
		TerrainCache terrain = new TerrainCache(lakes, 32);
		RouteSearch.Weights w = RouteSearch.AROUND;
		RouteSearch search = search(lakes, ANYWHERE, new Cursor(0, 0, Dir.E), GROUND);
		double deck = lakes.seaLevel() + LongSection.HIGH_BRIDGE_CLEARANCE;
		int costed = 0;
		for (Dir dir : Dir.values())
			for (Move move : everyKindOfMove()) {
				Cursor from = new Cursor(-437 + 61 * dir.ordinal(), 215 - 97 * dir.ordinal(), dir);
				int[] sum = new int[3];
				Geometry.samples(from, move, RouteSearch.SAMPLE_SPACING, (x, z, arc) -> {
					int depth = terrain.approxWaterDepth(x, z);
					sum[0] += depth > 0 ? 1 : 0;
					sum[1] += depth > RouteSearch.DEEP_WATER ? 1 : 0;
					sum[2]++;
				});
				if (sum[0] < sum[2] || terrain.approxWaterDepth(from.x() + 0.5, from.z() + 0.5) == 0)
					continue;
				costed++;
				double length = Geometry.length(from, move);
				double expected = length + (w.water() * sum[0] + w.deepWater() * sum[1]) * length / sum[2]
					+ (move instanceof Move.Turn turn ? w.curve(turn.radius()) : 0);
				assertEquals(expected, search.evaluate(from, move, deck, GradeLine.OVER), 1e-6, move + " from " + from);
			}
		assertTrue(costed > 10, "only " + costed + " moves over water");
	}

	/** A move leaves the region where one of the points of its geometry does. */
	@Test
	void aMoveOutOfTheRegionIsRefused() {
		Terrain level = new LakeTerrain();
		for (Dir dir : Dir.values())
			for (Move move : everyKindOfMove()) {
				Cursor from = new Cursor(0, 0, dir);
				Cursor end = from.advance(move);
				// just short of the move's end, and well beyond it
				for (int margin : new int[] { -1, 3 }) {
					Region region = (x, z) -> (x - 0.5) * dir.dx + (z - 0.5) * dir.dz <= end.x() * dir.dx + end.z() * dir.dz
						+ margin;
					boolean[] inside = { true };
					Geometry.samples(from, move, RouteSearch.SAMPLE_SPACING, (x, z, arc) -> inside[0] &= region.allows(x, z));
					assertEquals(margin > 0, inside[0], move + " heading " + dir);
					double cost = search(level, region, new Cursor(0, 0, Dir.E), GROUND).evaluate(from, move, GROUND,
						GradeLine.GROUND);
					assertEquals(inside[0], cost >= 0, move + " heading " + dir);
				}
			}
	}

	@Test
	void levelDryGroundCostsItsLengthAndItsCurves() {
		RouteSearch search = search(new LakeTerrain(), ANYWHERE, new Cursor(900, 40, Dir.E), GROUND);
		for (Dir dir : Dir.values())
			for (Move move : everyKindOfMove()) {
				Cursor from = new Cursor(100, -30, dir);
				assertEquals(Geometry.length(from, move) + (move instanceof Move.Turn turn ? RouteSearch.AROUND.curve(turn
					.radius()) : 0), search.evaluate(from, move, GROUND, GradeLine.GROUND), 1e-9, move + " heading " + dir);
			}
	}
}
