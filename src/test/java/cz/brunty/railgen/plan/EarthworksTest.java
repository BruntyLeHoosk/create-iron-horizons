package cz.brunty.railgen.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntUnaryOperator;

import org.junit.jupiter.api.Test;

import cz.brunty.railgen.plan.Earthworks.Run;
import cz.brunty.railgen.plan.Earthworks.Works;

/** How a level line at {@link #TRACK} is split into runs over terrain shaped by hand. */
class EarthworksTest {

	private static final int TRACK = 70;
	private static final int LENGTH = 300;
	private static final int SEA = 63;

	/** A level line east over ground of the given height at each block; {@code bed} below it means water. */
	private static Layout line(Cursor start, List<Move> moves, IntUnaryOperator surface, IntUnaryOperator bed) {
		Layout bare = Layout.flat(start, moves, TRACK);
		int n = bare.blocks().size();
		int[] top = new int[n];
		int[] depth = new int[n];
		for (int i = 0; i < n; i++) {
			top[i] = surface.applyAsInt(i);
			depth[i] = top[i] - bed.applyAsInt(i);
		}
		return new Layout(bare.blocks(), bare.links(), top, depth);
	}

	private static Layout line(IntUnaryOperator surface) {
		return line(new Cursor(0, 0, Dir.E), List.of(new Move.Straight(LENGTH)), surface, surface);
	}

	/** A path over ground given block by block of its arc length; {@code bed} below the surface means water. */
	private static Layout over(Layout bare, IntUnaryOperator surface, IntUnaryOperator bed) {
		int n = (int) Math.ceil(bare.length()) + 1;
		double[] arc = new double[n];
		int[] top = new int[n];
		int[] depth = new int[n];
		for (int i = 0; i < n; i++) {
			arc[i] = Math.min(i, bare.length());
			top[i] = surface.applyAsInt(i);
			depth[i] = top[i] - bed.applyAsInt(i);
		}
		return new Layout(bare.blocks(), bare.links(), new GroundLine(arc, top, depth));
	}

	private static List<Works> works(Layout layout) {
		List<Works> works = new ArrayList<>();
		for (Run run : layout.runs())
			works.add(run.works());
		return works;
	}

	private static Run only(Layout layout, Works works) {
		List<Run> found = layout.runs().stream().filter(run -> run.works() == works).toList();
		assertEquals(1, found.size(), "runs of " + works + LongSections.draw(layout));
		return found.getFirst();
	}

	@Test
	void levelGroundIsOneRun() {
		Layout layout = line(x -> TRACK);
		assertEquals(List.of(new Run(Works.GROUND, 0, LENGTH, 0, 0, 0, true)), layout.runs(), LongSections.draw(layout));
	}

	@Test
	void runsCoverThePathWithoutGapsOrStubs() {
		Layout layout = line(x -> TRACK + (int) Math.round(14 * Math.sin(x / 9.0) + 9 * Math.sin(x / 31.0)));
		List<Run> runs = layout.runs();
		assertEquals(0, runs.getFirst().from());
		assertEquals(layout.length(), runs.getLast().to());
		for (int i = 0; i < runs.size(); i++) {
			Run run = runs.get(i);
			if (i > 0) {
				assertEquals(runs.get(i - 1).to(), run.from(), LongSections.draw(layout));
				assertTrue(run.works() != runs.get(i - 1).works(), "two runs of one kind in a row" + LongSections.draw(
					layout));
			}
			assertTrue(run.works() == Works.GROUND || run.length() >= Earthworks.SHORTEST, "a stub: " + run
				+ LongSections.draw(layout));
		}
	}

	@Test
	void aShallowDryGapIsFilled() {
		Layout layout = line(x -> x >= 100 && x < 160 ? TRACK - 5 : TRACK);
		assertEquals(List.of(Works.GROUND), works(layout), LongSections.draw(layout));
		assertEquals(5, layout.runs().getFirst().height());
	}

	@Test
	void aDeepDryGapIsBridgedBetweenEmbankments() {
		// a valley 20 deep whose sides fall a block per block from x 100 and rise again to x 200
		Layout layout = line(x -> TRACK - Math.max(0, Math.min(20, Math.min(x - 100, 200 - x))));
		assertEquals(List.of(Works.GROUND, Works.BRIDGE, Works.GROUND), works(layout), LongSections.draw(layout));
		Run bridge = only(layout, Works.BRIDGE);
		assertEquals(103.5, bridge.from(), 1, LongSections.draw(layout));
		assertEquals(196.5, bridge.to(), 1, LongSections.draw(layout));
		assertEquals(20, bridge.height());
		assertEquals(0, bridge.water());
		assertTrue(bridge.straight());
	}

	@Test
	void aNarrowDryGullyGetsNoBridge() {
		Layout layout = line(x -> x >= 100 && x < 108 ? TRACK - 12 : TRACK);
		assertEquals(List.of(Works.GROUND), works(layout), LongSections.draw(layout));
	}

	@Test
	void aBridgeOverWaterEndsOnTheBank() {
		// the track two blocks above a river eleven blocks wide between banks level with it
		Layout layout = line(new Cursor(0, 0, Dir.E), List.of(new Move.Straight(LENGTH)), x -> x >= 100 && x <= 110
			? TRACK - 2 : TRACK, x -> x >= 100 && x <= 110 ? TRACK - 6 : TRACK);
		Run bridge = only(layout, Works.BRIDGE);
		assertEquals(99 - Earthworks.SEAT, bridge.from(), LongSections.draw(layout));
		assertEquals(111 + Earthworks.SEAT, bridge.to(), LongSections.draw(layout));
		assertEquals(4, bridge.water());
		assertEquals(6, bridge.height());
	}

	@Test
	void aBridgeOverWaterUnderARampTakesItsHeightFromTheRamp() {
		// level, a ramp of five blocks up over thirty from x 100, level again; a river under the middle of the ramp
		List<Layout.Block> blocks = new ArrayList<>();
		List<Layout.Link> links = new ArrayList<>();
		for (int x = 0; x <= 100; x++)
			blocks.add(new Layout.Block(x, TRACK, 0, Dir.E));
		for (int x = 130; x <= 230; x++)
			blocks.add(new Layout.Block(x, TRACK + 5, 0, Dir.E));
		for (int i = 1; i < blocks.size(); i++)
			links.add(i == 101 ? Layout.Link.RAMP : Layout.Link.ADJ);
		Layout layout = over(new Layout(blocks, links), x -> x >= 110 && x <= 120 ? TRACK - 1 : TRACK + (x > 120 ? 4 : 0),
			x -> x >= 110 && x <= 120 ? TRACK - 4 : TRACK + (x > 120 ? 4 : 0));
		Run bridge = only(layout, Works.BRIDGE);
		assertEquals(109 - Earthworks.SEAT, bridge.from(), LongSections.draw(layout));
		assertEquals(121 + Earthworks.SEAT, bridge.to(), LongSections.draw(layout));
		assertEquals(3, bridge.water());
		// the track is 3.25 up the ramp over the far bank, and the bed lies four under the level it began at
		assertEquals(7.25, bridge.height(), 0.01, LongSections.draw(layout));
	}

	@Test
	void aBridgeOverWaterUnderACurveIsFoundByItsArcLength() {
		List<Move> moves = List.of(new Move.Straight(100), new Move.Turn(1, Move.Radius.LARGE), new Move.Straight(100));
		Layout bare = Layout.flat(new Cursor(0, 0, Dir.E), moves, TRACK);
		int middle = (int) Math.round((bare.arc(100) + bare.arc(101)) / 2);
		Layout layout = over(bare, a -> Math.abs(a - middle) <= 4 ? TRACK - 2 : TRACK, a -> Math.abs(a - middle) <= 4
			? TRACK - 5 : TRACK);
		Run bridge = only(layout, Works.BRIDGE);
		assertEquals(middle - 5 - Earthworks.SEAT, bridge.from(), LongSections.draw(layout));
		assertEquals(middle + 5 + Earthworks.SEAT, bridge.to(), LongSections.draw(layout));
		assertFalse(bridge.straight(), LongSections.draw(layout));
		assertTrue(bridge.from() > bare.arc(100) && bridge.to() < bare.arc(101), "the bridge lies within the curve"
			+ LongSections.draw(layout));
	}

	@Test
	void aRidgeIsTunnelledBetweenWhereItsGroundStandsHighEnough() {
		// a ridge 30 high whose sides rise a block per block from x 100 and fall again to x 200
		Layout layout = line(x -> TRACK + Math.max(0, Math.min(30, Math.min(x - 100, 200 - x))));
		assertEquals(List.of(Works.GROUND, Works.TUNNEL, Works.GROUND), works(layout), LongSections.draw(layout));
		Run tunnel = only(layout, Works.TUNNEL);
		assertEquals(100 + Earthworks.TUNNEL_COVER, tunnel.from(), 1, LongSections.draw(layout));
		assertEquals(200 - Earthworks.TUNNEL_COVER, tunnel.to(), 1, LongSections.draw(layout));
		assertEquals(30, tunnel.cover());
	}

	@Test
	void aLineOutOfAHillsideGoesFromTunnelToCuttingToEmbankmentToBridgeOnce() {
		// the ground falls a block in ten, from twelve above the track to eighteen under it
		Layout layout = line(x -> TRACK + 12 - x / 10);
		assertEquals(List.of(Works.TUNNEL, Works.GROUND, Works.BRIDGE), works(layout), LongSections.draw(layout));
		assertEquals(40, layout.runs().get(0).to(), 1, LongSections.draw(layout));
		assertEquals(160, layout.runs().get(2).from(), 1, LongSections.draw(layout));
	}

	@Test
	void wavesAroundTheTrackStayOnTheGround() {
		Layout layout = line(x -> TRACK + (int) Math.round(5 * Math.sin(x / 6.0)));
		assertEquals(List.of(Works.GROUND), works(layout), LongSections.draw(layout));
	}

	@Test
	void wavesWhoseCrestsWouldEachBeAStubOfATunnelAreCutThrough() {
		// crests reach eleven above the track for a few blocks at a time
		Layout layout = line(x -> TRACK + 5 + (int) Math.round(6 * Math.sin(x / 6.0)));
		assertEquals(List.of(Works.GROUND), works(layout), LongSections.draw(layout));
	}

	@Test
	void wavesUnderAHighLineAreCrossedByOneBridge() {
		// the ground waves between four and twelve under the track
		Layout layout = line(x -> x < 50 || x >= 250 ? TRACK : TRACK - 8 + (int) Math.round(4 * Math.sin(x / 6.0)));
		assertEquals(List.of(Works.GROUND, Works.BRIDGE, Works.GROUND), works(layout), LongSections.draw(layout));
	}

	@Test
	void aKnollBetweenTwoBridgesIsBridgedOverUnlessItReachesTheTrack() {
		IntUnaryOperator gaps = x -> x >= 60 && x < 120 || x >= 128 && x < 190 ? TRACK - 15 : TRACK;
		Layout low = line(x -> x >= 120 && x < 128 ? TRACK - 2 : gaps.applyAsInt(x));
		Run bridge = only(low, Works.BRIDGE);
		assertEquals(60, bridge.from(), 1, LongSections.draw(low));
		assertEquals(190, bridge.to(), 1, LongSections.draw(low));
		Layout high = line(x -> x >= 120 && x < 128 ? TRACK + 2 : gaps.applyAsInt(x));
		assertEquals(List.of(Works.GROUND, Works.BRIDGE, Works.GROUND, Works.BRIDGE, Works.GROUND), works(high),
			LongSections.draw(high));
	}

	@Test
	void aShortTunnelUnderAModestHillIsACutting() {
		Layout layout = line(x -> x >= 100 && x < 108 ? TRACK + Earthworks.CUTTING_MAX : TRACK);
		assertEquals(List.of(Works.GROUND), works(layout), LongSections.draw(layout));
		assertEquals(Earthworks.CUTTING_MAX, layout.runs().getFirst().cover());
	}

	@Test
	void aShortTunnelUnderHighGroundIsLengthened() {
		Layout layout = line(x -> x >= 100 && x < 106 ? TRACK + 30 : TRACK + 4);
		Run tunnel = only(layout, Works.TUNNEL);
		assertEquals(Earthworks.SHORTEST, tunnel.length(), LongSections.draw(layout));
		assertTrue(tunnel.from() <= 100 && tunnel.to() >= 106, LongSections.draw(layout));
		assertEquals(30, tunnel.cover());
	}

	@Test
	void aShortCuttingBetweenTwoTunnelsIsRoofedWhereTheGroundBuriesTheLining() {
		IntUnaryOperator hills = x -> x >= 60 && x < 120 || x >= 128 && x < 190 ? TRACK + 25 : TRACK;
		Layout buried = line(x -> x >= 120 && x < 128 ? TRACK + Earthworks.LINING_COVER : hills.applyAsInt(x));
		Run tunnel = only(buried, Works.TUNNEL);
		assertEquals(60, tunnel.from(), 1, LongSections.draw(buried));
		assertEquals(190, tunnel.to(), 1, LongSections.draw(buried));
		Layout open = line(x -> x >= 120 && x < 128 ? TRACK + 3 : hills.applyAsInt(x));
		assertEquals(List.of(Works.GROUND, Works.TUNNEL, Works.GROUND, Works.TUNNEL, Works.GROUND), works(open),
			LongSections.draw(open));
	}

	@Test
	void aRunOnACurveOrADiagonalIsNotStraight() {
		// east, a curve to the south-east and on: a gap under the first straight, one under the curve and beyond
		List<Move> moves = List.of(new Move.Straight(100), new Move.Turn(1, Move.Radius.LARGE), new Move.Straight(100));
		Layout layout = line(new Cursor(0, 0, Dir.E), moves, i -> i >= 20 && i < 60 || i >= 95 && i < 130 ? TRACK - 15
			: TRACK, i -> i >= 20 && i < 60 || i >= 95 && i < 130 ? TRACK - 15 : TRACK);
		List<Run> bridges = layout.runs().stream().filter(run -> run.works() == Works.BRIDGE).toList();
		assertEquals(2, bridges.size(), LongSections.draw(layout));
		assertTrue(bridges.get(0).straight(), LongSections.draw(layout));
		assertFalse(bridges.get(1).straight(), LongSections.draw(layout));
	}

	@Test
	void aPathWithoutPlannedTerrainRunsOnTheGround() {
		Layout layout = Layout.flat(new Cursor(0, 0, Dir.E), List.of(new Move.Straight(40)), SEA + 1);
		assertEquals(List.of(new Run(Works.GROUND, 0, 40, 0, 0, 0, true)), layout.runs());
	}
}
