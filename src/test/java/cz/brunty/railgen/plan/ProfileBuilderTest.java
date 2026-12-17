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
				assertWithinGrade(result.layout());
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
		int deck = 63 + LongSection.HIGH_BRIDGE_CLEARANCE;
		for (Layout.Block b : layout.blocks())
			if (b.x() >= 100 && b.x() <= 220)
				assertTrue(b.y() >= deck, "track over the lake at " + b + " is below " + deck);
	}

	@Test
	void narrowWaterKeepsALowBridge() {
		Strip brook = new Strip(x -> x >= 150 && x <= 155 ? 63 : 65, x -> x >= 150 && x <= 155 ? 60 : 65);
		Layout layout = straightEast(brook, 300, 65, 65);
		for (Layout.Block b : layout.blocks())
			assertTrue(b.y() <= 63 + LongSection.WATER_CLEARANCE + 1, "track over a brook climbs to " + b);
	}

	private static Layout planned(Terrain terrain, List<Move> moves, int startY, int endY) {
		ProfileBuilder.Result result = ProfileBuilder.build(new Cursor(0, 0, Dir.E), moves, startY, endY,
			new TerrainCache(terrain, 32));
		assertNotNull(result.layout(), result.failure());
		return result.layout();
	}

	private static Strip dry(java.util.function.IntUnaryOperator ground) {
		return new Strip(ground, ground);
	}

	private static List<Earthworks.Works> works(Layout layout) {
		return layout.runs().stream().map(Earthworks.Run::works).toList();
	}

	private static void assertLevel(Layout layout) {
		assertEquals(layout.minY(), layout.maxY(), "the line is not level" + LongSections.draw(layout));
	}

	@Test
	void aRidgeIsTunnelledOnTheLevel() {
		Layout layout = straightEast(dry(x -> 70 + Math.max(0, Math.min(30, Math.min(x - 150, 250 - x)))), 400, 70, 70);
		assertLevel(layout);
		assertEquals(List.of(Earthworks.Works.GROUND, Earthworks.Works.TUNNEL, Earthworks.Works.GROUND), works(layout),
			LongSections.draw(layout));
	}

	@Test
	void aDeepValleyIsBridgedOnTheLevel() {
		Layout layout = straightEast(dry(x -> 70 - Math.max(0, Math.min(20, Math.min(x - 150, 250 - x)))), 400, 70, 70);
		assertLevel(layout);
		assertEquals(List.of(Earthworks.Works.GROUND, Earthworks.Works.BRIDGE, Earthworks.Works.GROUND), works(layout),
			LongSections.draw(layout));
	}

	@Test
	void wavesInTheGroundAreNotFollowed() {
		// eight blocks from trough to crest; the line may settle a block lower between its ends to keep its fill low
		Layout layout = straightEast(dry(x -> 70 + (int) Math.round(4 * Math.sin(x / 12.0))), 400, 70, 70);
		assertTrue(layout.maxY() - layout.minY() <= 1, "the line follows the waves" + LongSections.draw(layout));
		assertEquals(List.of(Earthworks.Works.GROUND), works(layout), LongSections.draw(layout));
	}

	@Test
	void theBanksOfWaterAreFoundToTheBlock() {
		Strip river = new Strip(x -> x >= 103 && x <= 149 ? 63 : 65, x -> x >= 103 && x <= 149 ? 59 : 65);
		ProfileBuilder.Result result = ProfileBuilder.build(new Cursor(0, 0, Dir.E), List.of(new Move.Straight(300)),
			65, 65, new TerrainCache(river, 32));
		GroundLine ground = result.layout().ground();
		assertEquals(0, ground.water(101.5));
		assertEquals(4, ground.water(103.5));
		assertEquals(4, ground.water(148.5));
		assertEquals(0, ground.water(150.5));
		assertEquals(47, result.waterBlocks());
	}

	@Test
	void theWidestWaterALineMayCrossIsCountedByItsBlocks() {
		Strip strait = new Strip(x -> x >= 200 && x <= 599 ? 63 : 70, x -> x >= 200 && x <= 599 ? 56 : 70);
		ProfileBuilder.Result result = ProfileBuilder.build(new Cursor(0, 0, Dir.E), List.of(new Move.Straight(800)),
			70, 70, new TerrainCache(strait, 32));
		assertEquals(NetworkPlan.MAX_WATER_BLOCKS, result.waterBlocks());
	}

	@Test
	void aBrookBetweenTwoSamplesIsSeen() {
		// six blocks of water between the route's first sample and its second, eight blocks on
		Strip brook = new Strip(x -> x >= 1 && x <= 6 ? 63 : 65, x -> x >= 1 && x <= 6 ? 60 : 65);
		ProfileBuilder.Result result = ProfileBuilder.build(new Cursor(0, 0, Dir.E), List.of(new Move.Straight(100)),
			65, 65, new TerrainCache(brook, 32));
		assertEquals(6, result.waterBlocks());
		GroundLine ground = result.layout().ground();
		assertEquals(3, ground.water(3.5));
		assertEquals(0, ground.water(7.5));
	}

	@Test
	void waterUnderACurveIsBridged() {
		// east, a curve to the south-east and on; the river runs north to south under the curve
		List<Move> moves = List.of(new Move.Straight(150), new Move.Turn(1, Move.Radius.LARGE), new Move.Straight(150));
		Strip river = new Strip(x -> x >= 155 && x <= 162 ? 63 : 65, x -> x >= 155 && x <= 162 ? 60 : 65);
		Layout layout = planned(river, moves, 65, 65);
		assertEquals(Layout.Link.TURN, layout.links().get(150), "the curve is one link");
		List<Earthworks.Run> bridges = layout.runs().stream().filter(run -> run.works() == Earthworks.Works.BRIDGE)
			.toList();
		assertEquals(1, bridges.size(), LongSections.draw(layout));
		Earthworks.Run bridge = bridges.getFirst();
		assertEquals(3, bridge.water(), LongSections.draw(layout));
		assertTrue(bridge.from() > layout.arc(150) && bridge.to() < layout.arc(151), "the bridge lies within the curve"
			+ LongSections.draw(layout));
		assertEquals(8 + 2 * Earthworks.SEAT, bridge.length(), 3, LongSections.draw(layout));
	}

	@Test
	void waterUnderARampIsBridged() {
		// fourteen blocks to climb in two hundred: the ramps cannot keep clear of the river in the middle
		Strip river = new Strip(x -> x >= 100 && x <= 111 ? 63 : x < 100 ? 66 : 80, x -> x >= 100 && x <= 111 ? 60
			: x < 100 ? 66 : 80);
		Layout layout = straightEast(river, 200, 66, 80);
		assertTrue(layout.height(112) > layout.height(100), "the line does not climb over the river"
			+ LongSections.draw(layout));
		Earthworks.Run over = layout.runs().stream().filter(run -> run.from() <= 100 && run.to() >= 112).findFirst()
			.orElse(null);
		assertNotNull(over, "no one run over the river" + LongSections.draw(layout));
		assertEquals(Earthworks.Works.BRIDGE, over.works(), LongSections.draw(layout));
		assertEquals(3, over.water(), LongSections.draw(layout));
	}

	@Test
	void aClimbTooSteepForTheGentleGradeTakesASteeperOne() {
		// 42 blocks in 300: more than the gentle grade can climb, well within what ramps can
		Strip hill = new Strip(x -> 70 + (int) Math.floor(x * 0.14), x -> 70 + (int) Math.floor(x * 0.14));
		Layout layout = straightEast(hill, 300, 70, 112);
		assertTrue(42 > ProfileBuilder.MAX_GRADE * 300, "the climb is within the gentle grade");
		assertEquals(112, layout.blocks().getLast().y(), LongSections.draw(layout));
	}

	@Test
	void theTrackMeetsItsStationsOnTheLevel() {
		// low ground between two high stations: the line would leave and reach them on a ramp straight away; the
		// stations' loading gauge reaches two and a half blocks past their track
		Layout layout = straightEast(dry(x -> 60), 300, 72, 70);
		for (int at = 0; at <= 3; at++) {
			assertEquals(72, layout.height(at), LongSections.draw(layout));
			assertEquals(70, layout.height(layout.length() - at), LongSections.draw(layout));
		}
	}

	/** No ramp is steeper than the grade: the gentle one, or along an axis where that cannot join the ends, the steep. */
	static void assertWithinGrade(Layout layout) {
		List<Layout.Block> blocks = layout.blocks();
		for (int i = 0; i + 1 < blocks.size(); i++) {
			Layout.Block a = blocks.get(i);
			Layout.Block b = blocks.get(i + 1);
			if (layout.links().get(i) != Layout.Link.RAMP)
				continue;
			double grade = Math.abs(b.y() - a.y()) / (layout.arc(i + 1) - layout.arc(i));
			double limit = a.dir().diagonal() ? ProfileBuilder.MAX_GRADE : ProfileBuilder.STEEP_GRADE;
			assertTrue(grade <= limit + 1e-9, "the ramp from " + a + " to " + b + " climbs " + grade);
		}
	}

	@Test
	void rampsKeepToTheGradeWhereTheTrackHasFallenBehind() {
		// the ground rises in steps: the line climbs evenly, the track by whole blocks and at times a little behind
		for (int width = 5; width <= 12; width++) {
			int step = 3 * width;
			Layout layout = straightEast(dry(x -> 70 + 3 * Math.max(0, Math.min(8, (x - 60) / step))), 420, 70, 94);
			for (int i = 0; i + 1 < layout.blocks().size(); i++) {
				if (layout.links().get(i) != Layout.Link.RAMP)
					continue;
				double grade = Math.abs(layout.blocks().get(i + 1).y() - layout.blocks().get(i).y()) / (layout.arc(i + 1)
					- layout.arc(i));
				assertTrue(grade <= ProfileBuilder.MAX_GRADE + 1e-9, "a climb within the gentle grade has a ramp of " + grade
					+ LongSections.draw(layout));
			}
		}
	}

	@Test
	void aShortRouteClimbsWhereItHasRoom() {
		// only the first straight can hold ramps: of the last, the level end leaves five blocks
		List<Move> moves = List.of(new Move.Straight(38), new Move.Turn(1, Move.Radius.SMALL), new Move.Turn(-1,
			Move.Radius.SMALL), new Move.Straight(9));
		Layout layout = planned(dry(x -> 70), moves, 70, 74);
		assertEquals(74, layout.blocks().getLast().y(), LongSections.draw(layout));
		assertWithinGrade(layout);
		for (int at = 0; at <= ProfileBuilder.LEVEL_END; at++) {
			assertEquals(70, layout.height(at), LongSections.draw(layout));
			assertEquals(74, layout.height(layout.length() - at), LongSections.draw(layout));
		}
	}

	@Test
	void theSteepGradeIsUsedInFull() {
		// 35 ramps of four blocks in 25 fit between the level ends
		Layout layout = straightEast(dry(x -> 70), 894, 70, 210);
		assertEquals(210, layout.blocks().getLast().y());
		assertWithinGrade(layout);
	}

	@Test
	void rampsChainedWithinTheGradeClimbWhatTheyCan() {
		assertEquals(0, ProfileBuilder.steepestRise(8, Dir.E, ProfileBuilder.MAX_GRADE));
		assertEquals(1, ProfileBuilder.steepestRise(9, Dir.E, ProfileBuilder.MAX_GRADE));
		assertEquals(3, ProfileBuilder.steepestRise(25, Dir.E, ProfileBuilder.MAX_GRADE));
		assertEquals(4, ProfileBuilder.steepestRise(25, Dir.E, ProfileBuilder.STEEP_GRADE));
		assertEquals(1, ProfileBuilder.steepestRise(6, Dir.SE, ProfileBuilder.MAX_GRADE));
		assertEquals(0, ProfileBuilder.steepestRise(31, Dir.E, ProfileBuilder.STEEP_GRADE));
		int[] gentle = ProfileBuilder.capacity(100, Dir.E, ProfileBuilder.MAX_GRADE);
		assertEquals(0, gentle[8]);
		assertEquals(4, gentle[34]);
		assertEquals(12, gentle[100]);
		assertEquals(16, ProfileBuilder.capacity(100, Dir.E, ProfileBuilder.STEEP_GRADE)[100]);
	}

	@Test
	void clearanceGrowsWithTheWidthOfTheWater() {
		assertEquals(LongSection.WATER_CLEARANCE, LongSection.bridgeClearance(10));
		assertTrue(LongSection.bridgeClearance(40) > LongSection.WATER_CLEARANCE);
		assertEquals(LongSection.HIGH_BRIDGE_CLEARANCE, LongSection.bridgeClearance(150));
	}
}
