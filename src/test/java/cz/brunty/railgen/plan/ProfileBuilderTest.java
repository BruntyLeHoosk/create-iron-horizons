package cz.brunty.railgen.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

class ProfileBuilderTest {

	/** Terrain that only changes along x; sea level 63, so a surface above a lower floor is water. */
	private record Strip(java.util.function.IntUnaryOperator surface, java.util.function.IntUnaryOperator floor)
		implements Terrain {

		@Override
		public int surface(int x, int z) {
			return surface.applyAsInt(x);
		}

		@Override
		public int floor(int x, int z) {
			return floor.applyAsInt(x);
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
	}

	private static Layout straightEast(Terrain terrain, int length, int startY, int endY) {
		ProfileBuilder.Result result = ProfileBuilder.build(new Cursor(0, 0, Dir.E),
			List.of(new Move.Straight(length)), startY, endY, new TerrainCache(terrain, 32));
		assertNotNull(result.layout(), result.failure());
		return result.layout();
	}

	@Test
	void steadyClimbIsOneChainOfLongRamps() {
		Strip hill = new Strip(x -> 70 + (int) Math.floor(x * 0.08), x -> 70 + (int) Math.floor(x * 0.08));
		Layout layout = straightEast(hill, 300, 70, 94);
		List<Layout.Link> links = layout.links();
		int first = links.indexOf(Layout.Link.RAMP);
		int last = links.lastIndexOf(Layout.Link.RAMP);
		assertTrue(first >= 0, "no ramp on a hill");
		// a level block between two ramps of one climb would show as a step
		for (int i = first; i <= last; i++)
			assertEquals(Layout.Link.RAMP, links.get(i), "the climb is broken at " + layout.blocks().get(i));
		List<Layout.Block> blocks = layout.blocks();
		int ramps = last - first + 1;
		int length = blocks.get(last + 1).x() - blocks.get(first).x();
		assertTrue(length / ramps >= 10, "ramps average " + length / ramps + " blocks, too short to read as a slope");
		assertEquals(94, blocks.getLast().y());
	}

	/**
	 * A climb that goes sideways in steps asks more of its short diagonals than a ramp on them can give, so the
	 * track falls behind the heights it should have. Wherever the grade limit lets the ends be joined at all, it must
	 * catch up again and arrive.
	 */
	@Test
	void aClimbBrokenByShortDiagonalsStillArrives() {
		int arrived = 0;
		for (int i = 0; i < 400; i++) {
			Random random = new Random(i * 0x9E3779B97F4A7C15L);
			double slope = 0.02 + 0.09 * random.nextDouble();
			Strip hill = new Strip(x -> 70 + (int) Math.floor(Math.max(0, x) * slope), x -> 70 + (int) Math.floor(Math.max(0,
				x) * slope));
			List<Move> moves = new ArrayList<>();
			moves.add(new Move.Straight(20 + random.nextInt(40)));
			int jogs = 3 + random.nextInt(8);
			for (int jog = 0; jog < jogs; jog++) {
				int side = random.nextBoolean() ? 1 : -1;
				moves.add(new Move.Turn(side, Move.Radius.LARGE));
				int diagonal = random.nextInt(12);
				if (diagonal > 0)
					moves.add(new Move.Straight(diagonal));
				moves.add(new Move.Turn(-side, Move.Radius.LARGE));
				moves.add(new Move.Straight(6 + random.nextInt(22)));
			}
			moves.add(new Move.Straight(64));
			moves = RouteSearch.mergeStraights(moves);
			Cursor start = new Cursor(0, 0, Dir.E);
			Cursor end = start;
			for (Move move : moves)
				end = end.advance(move);
			int endY = hill.surface(end.x(), end.z());
			ProfileBuilder.Result result = ProfileBuilder.build(start, moves, 70, endY, new TerrainCache(hill, 32));
			if (result.layout() == null)
				assertTrue(result.failure().startsWith("grade limit"), "climb " + i + ": " + result.failure());
			else {
				assertEquals(endY, result.layout().blocks().getLast().y());
				arrived++;
			}
		}
		assertTrue(arrived > 100, "only " + arrived + " climbs were within the grade limit");
	}

	@Test
	void wideWaterGetsAHighDeck() {
		// a lake from x 100 to 220 between banks at 66; above sea-level water the first air is at sea level, 63
		Strip lake = new Strip(x -> x >= 100 && x <= 220 ? 63 : 66, x -> x >= 100 && x <= 220 ? 56 : 66);
		Layout layout = straightEast(lake, 320, 66, 66);
		int deck = 63 + ProfileBuilder.HIGH_BRIDGE_CLEARANCE;
		for (Layout.Block b : layout.blocks())
			if (b.x() >= 100 && b.x() <= 220)
				assertTrue(b.y() >= deck, "track over the lake at " + b + " is below " + deck);
	}

	@Test
	void narrowWaterKeepsALowBridge() {
		Strip brook = new Strip(x -> x >= 150 && x <= 155 ? 63 : 65, x -> x >= 150 && x <= 155 ? 60 : 65);
		Layout layout = straightEast(brook, 300, 65, 65);
		for (Layout.Block b : layout.blocks())
			assertTrue(b.y() <= 63 + ProfileBuilder.WATER_CLEARANCE + 1, "track over a brook climbs to " + b);
	}

	@Test
	void clearanceGrowsWithTheWidthOfTheWater() {
		assertEquals(ProfileBuilder.WATER_CLEARANCE, ProfileBuilder.bridgeClearance(10));
		assertTrue(ProfileBuilder.bridgeClearance(40) > ProfileBuilder.WATER_CLEARANCE);
		assertEquals(ProfileBuilder.HIGH_BRIDGE_CLEARANCE, ProfileBuilder.bridgeClearance(150));
	}
}
