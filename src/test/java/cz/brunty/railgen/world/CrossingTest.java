package cz.brunty.railgen.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import cz.brunty.railgen.plan.Earthworks.Run;
import cz.brunty.railgen.plan.Earthworks.Works;
import cz.brunty.railgen.world.Crossing.Kind;

class CrossingTest {

	private static final Crossing.Heights LEVEL = Crossing.Heights.of(at -> 70, at -> 40, at -> 0);

	private static Run ground(double from, double to, double cover) {
		return new Run(Works.GROUND, from, to, 0, 0, cover, true);
	}

	private static Run bridge(double from, double to, double height, int water) {
		return new Run(Works.BRIDGE, from, to, height, water, 0, true);
	}

	private static Crossing only(Run bridge) {
		return Crossing.along(List.of(ground(0, bridge.from(), 0), bridge, ground(bridge.to(), bridge.to() + 50, 0)), LEVEL,
			1).get(1);
	}

	@Test
	void theKindFollowsFromWhatIsCrossed() {
		assertEquals(Kind.SLAB, Crossing.kind(9, 4, 2, true, true, false, 0), "a stream");
		assertEquals(Kind.VIADUCT, Crossing.kind(20, 8, 3, true, true, false, 0), "a narrow river");
		assertEquals(Kind.TRUSS, Crossing.kind(60, 12, 6, true, true, false, 0), "wide water, straight and level");
		assertEquals(Kind.GIRDER, Crossing.kind(60, 12, 6, false, true, false, 0), "wide water on a curve");
		assertEquals(Kind.GIRDER, Crossing.kind(60, 12, 6, true, false, false, 0), "wide water on a ramp");
		assertEquals(Kind.TRESTLE, Crossing.kind(40, 8, 0, true, true, false, 0), "a dry dip");
		assertEquals(Kind.ARCHES, Crossing.kind(90, 25, 0, false, false, false, 0), "a valley");
		assertEquals(Kind.GIRDER, Crossing.kind(90, 55, 0, true, true, false, 0), "a gorge");
		for (int seed = 0; seed < 6; seed++)
			assertEquals(seed % 3 == 0 ? Kind.GIRDER : Kind.VIADUCT, Crossing.kind(120, 9, 0, true, true, false, seed),
				"long and low: the seed chooses");
	}

	@Test
	void aBridgeAtAnEndOfItsPathIsOfMasonryToMeetTheNextPathsBridge() {
		assertEquals(Kind.VIADUCT, Crossing.kind(60, 12, 6, true, true, true, 0));
		assertEquals(Kind.ARCHES, Crossing.kind(60, 30, 0, true, true, true, 0));
		assertEquals(Kind.SLAB, Crossing.kind(9, 4, 2, true, true, true, 0));
		List<Crossing> crossings = Crossing.along(List.of(bridge(0, 60, 9, 6), ground(60, 200, 0), bridge(200, 280, 9, 6),
			ground(280, 400, 0), bridge(400, 460, 9, 6)), LEVEL, 1);
		Crossing first = crossings.get(0);
		assertEquals(Kind.VIADUCT, first.kind);
		assertTrue(first.joined());
		assertTrue(first.end(0, 1), "a pillar stands where the paths meet, whatever the next path is built as");
		assertTrue(first.end(59, 1));
		assertTrue(first.solid(0), "a pier stands where the two bridges meet");
		assertEquals(Kind.TRUSS, crossings.get(2).kind);
		assertFalse(crossings.get(2).joined());
		Crossing last = crossings.get(4);
		assertEquals(Kind.VIADUCT, last.kind);
		assertTrue(last.joined());
	}

	@Test
	void aSpanTooLowForAnArchIsBuiltAsAWall() {
		// the ground stands three rows under the track up to arc 136 and falls away beyond
		Crossing.Heights heights = Crossing.Heights.of(at -> 70, at -> at < 136 ? 67 : 50, at -> 0);
		Crossing crossing = Crossing.along(List.of(ground(0, 100, 0), bridge(100, 190, 20, 0), ground(190, 240, 0)),
			heights, 1).get(1);
		assertEquals(Kind.ARCHES, crossing.kind);
		assertEquals(5, crossing.spans());
		assertTrue(crossing.solid(109), "the first span");
		assertTrue(crossing.solid(127), "the second span");
		assertFalse(crossing.solid(145), "an arch where the valley is deep");
		assertFalse(crossing.solid(181));
		assertEquals(3, heights.room(100, 130));
		assertEquals(3, heights.room(130, 140));
		assertEquals(20, heights.room(136, 190));
		Crossing.Heights wet = Crossing.Heights.of(at -> 70, at -> 67, at -> at >= 120 && at < 130 ? 2 : 0);
		Crossing river = Crossing.along(List.of(ground(0, 100, 0), bridge(100, 190, 20, 0), ground(190, 240, 0)), wet, 1)
			.get(1);
		assertTrue(river.solid(109));
		assertFalse(river.solid(127), "water runs through the second span");
	}

	@Test
	void onlyBridgeRunsBelongToACrossing() {
		List<Crossing> crossings = Crossing.along(List.of(ground(0, 30, 2), bridge(30, 70, 9, 0), ground(70, 200, 4),
			new Run(Works.TUNNEL, 200, 260, 0, 0, 30, true)), LEVEL, 1);
		assertNull(crossings.get(0));
		assertEquals(30, crossings.get(1).from);
		assertEquals(70, crossings.get(1).to);
		assertNull(crossings.get(2));
		assertNull(crossings.get(3));
	}

	@Test
	void bridgesPartedByAShortStretchOfGroundUnderTheTrackAreOneStructure() {
		List<Crossing> crossings = Crossing.along(List.of(ground(0, 30, 0), bridge(30, 60, 8, 0), ground(60, 72, 1),
			bridge(72, 130, 20, 0), ground(130, 200, 0)), LEVEL, 1);
		Crossing crossing = crossings.get(1);
		assertSame(crossing, crossings.get(2));
		assertSame(crossing, crossings.get(3));
		assertEquals(30, crossing.from);
		assertEquals(130, crossing.to);
		assertEquals(Kind.ARCHES, crossing.kind, "chosen for the deepest of them");
		assertTrue(crossing.solid(66), "the deck lies on masonry over the ground inside");
		assertTrue(crossing.solid(59) && crossing.solid(73), "which is met by an abutment either side");
		assertFalse(crossing.solid(50));
		assertFalse(crossing.solid(100));
	}

	@Test
	void bridgesPartedByACuttingAreTwoOfOneKind() {
		List<Crossing> crossings = Crossing.along(List.of(ground(0, 30, 0), bridge(30, 60, 8, 0), ground(60, 72, 6),
			bridge(72, 130, 20, 0), ground(130, 200, 0)), LEVEL, 1);
		assertNotSame(crossings.get(1), crossings.get(3));
		assertNull(crossings.get(2));
		assertEquals(Kind.ARCHES, crossings.get(1).kind);
		assertEquals(Kind.ARCHES, crossings.get(3).kind);
		assertEquals(60, crossings.get(1).to);
		assertEquals(72, crossings.get(3).from);
	}

	@Test
	void bridgesFarApartChooseForThemselves() {
		List<Crossing> crossings = Crossing.along(List.of(ground(0, 10, 0), bridge(10, 50, 8, 0),
			ground(50, 50 + Crossing.GAP, 0), bridge(50 + Crossing.GAP, 160, 20, 0), ground(160, 200, 0)), LEVEL, 1);
		assertEquals(Kind.TRESTLE, crossings.get(1).kind);
		assertEquals(Kind.ARCHES, crossings.get(3).kind);
	}

	@Test
	void theSpansAreEqualAndEndOnTheAbutments() {
		Crossing crossing = only(bridge(100, 191, 25, 0));
		assertEquals(Kind.ARCHES, crossing.kind);
		assertEquals(5, crossing.spans());
		assertEquals(100, crossing.pier(0));
		assertEquals(191, crossing.pier(5));
		for (int span = 0; span < crossing.spans(); span++)
			assertEquals(18.2, crossing.pier(span + 1) - crossing.pier(span), 1e-9);
		assertTrue(crossing.solid(100) && crossing.solid(101) && !crossing.solid(102));
		assertTrue(crossing.solid(190) && crossing.solid(189) && !crossing.solid(188));
		assertTrue(crossing.end(100, 1) && !crossing.end(101, 1) && crossing.end(190, 1) && !crossing.end(189, 1));
	}

	@Test
	void everyPierIsOneSliceOfColumnsAlongAnAxisAndOnADiagonal() {
		Crossing crossing = only(bridge(100, 191, 9, 0));
		assertEquals(Kind.GIRDER, Crossing.kind(91, 9, 0, true, true, false, 3));
		for (double step : new double[] { 1, Math.sqrt(2) / 2 }) {
			double slice = step == 1 ? 1 : Math.sqrt(2);
			// on a diagonal the columns of one line along the track lie a slice apart, those of the next half a slice on
			for (double phase : new double[] { 0, 0.3 }) {
				int[] inSlice = new int[crossing.spans() + 1];
				for (double arc = 100 + phase; arc < 191; arc += slice)
					if (crossing.sliceAt(arc, 0, slice, true))
						inSlice[crossing.nearest(arc)]++;
				for (int pier = 1; pier < crossing.spans(); pier++)
					assertEquals(1, inSlice[pier], "pier " + pier + " at step " + step + " from " + phase);
			}
		}
	}

	@Test
	void aPierBodyIsAsThickOnEveryLine() {
		Crossing crossing = only(bridge(100, 191, 25, 0));
		for (int pier = 1; pier < crossing.spans(); pier++) {
			int columns = 0;
			for (int arc = 100; arc < 191; arc++)
				if (crossing.pierAt(arc, Kind.ARCHES.pier) && crossing.nearest(arc) == pier)
					columns++;
			assertEquals(4, columns, "pier " + pier);
		}
		assertFalse(crossing.pierAt(100, Kind.ARCHES.pier), "the ends are abutments");
		assertFalse(crossing.pierAt(190, Kind.ARCHES.pier));
	}

	@Test
	void anArchIsSymmetricWithItsCrownInTheMiddleOfTheSpan() {
		Crossing round = only(bridge(100, 190, 25, 0));
		assertEquals(18, round.pier(1) - round.pier(0), 1e-9);
		assertEquals(7, round.rise(0), "as high as half the clear span");
		assertEquals(0, round.soffit(108.5));
		assertEquals(0, round.soffit(109.5));
		assertEquals(7, round.soffit(102.5), "as deep as half the clear span beside the pier");
		for (int k = 0; k < 9; k++)
			assertEquals(round.soffit(108.5 - k), round.soffit(109.5 + k), "at " + k);
		for (int k = 1; k < 7; k++)
			assertTrue(round.soffit(108.5 - k) >= round.soffit(109.5 - k), "falls towards the pier");

		Crossing slender = only(bridge(100, 124, 12, 0));
		assertEquals(Kind.VIADUCT, slender.kind);
		assertEquals(12, slender.pier(1) - slender.pier(0), 1e-9);
		assertEquals(5, slender.rise(0));
		assertEquals(0, slender.soffit(105.5));
		assertEquals(5, slender.soffit(101.5));
		for (int k = 0; k < 5; k++)
			assertEquals(slender.soffit(105.5 - k), slender.soffit(106.5 + k), "at " + k);
	}

	@Test
	void anArchRisesOnlyAsFarAsTheGroundOrTheWaterUnderItLeavesRoom() {
		// the water lies six rows under the track up to arc 136, then four, then two
		Crossing.Heights heights = Crossing.Heights.of(at -> 70, at -> at < 136 ? 64 : at < 154 ? 66 : 68, at -> 3);
		Crossing crossing = Crossing.along(List.of(ground(0, 100, 0), bridge(100, 190, 20, 0), ground(190, 240, 0)),
			heights, 1).get(1);
		assertEquals(Kind.ARCHES, crossing.kind);
		assertEquals(2, crossing.rise(0), "the springing stays a row above the water");
		assertEquals(2, crossing.soffit(102.5));
		assertEquals(0, crossing.soffit(108.5));
		assertEquals(0, crossing.rise(2), "a level soffit where an arch would stand in the water");
		assertEquals(0, crossing.soffit(138.5));
		assertEquals(0, crossing.rise(4));
		assertFalse(crossing.solid(181), "which stays open over water all the same");
		for (int span = 0; span < crossing.spans(); span++)
			for (double arc = crossing.pier(span) + 2.5; arc < crossing.pier(span + 1) - 2; arc++)
				assertTrue(crossing.soffit(arc) <= crossing.rise(span), "at " + arc);
		assertEquals(64, heights.surface(100, 130));
		assertEquals(66, heights.surface(130, 140));
	}

	@Test
	void aBridgeIsLevelWhereItsTrackKeepsToOneHeightAllTheWayAcross() {
		List<Run> runs = List.of(ground(0, 100, 0), bridge(100, 190, 20, 3), ground(190, 240, 0));
		assertTrue(Crossing.along(runs, Crossing.Heights.of(at -> 70, at -> 60, at -> 3), 1).get(1).level);
		assertFalse(Crossing.along(runs, Crossing.Heights.of(at -> 70 + Math.max(0, at - 150) / 5, at -> 60, at -> 3), 1)
			.get(1).level);
		assertTrue(Crossing.along(runs, Crossing.Heights.of(at -> 70 + Math.max(0, at - 200) / 5, at -> 60, at -> 3), 1)
			.get(1).level, "a climb beyond the bridge is not the bridge's");
	}

	@Test
	void aTrussIsMadeOfWholePanelsWithItsPiersUnderPosts() {
		Crossing crossing = only(bridge(100, 175, 9, 6));
		assertEquals(Kind.TRUSS, crossing.kind);
		double first = crossing.pier(0);
		double last = crossing.pier(crossing.spans());
		assertEquals(0, (last - first) % Crossing.PANEL, 1e-9);
		assertEquals(first - 100, 175 - last, 1e-9, "the plain decks at the two ends are alike");
		assertTrue(first - 100 >= Crossing.ABUTMENT);
		for (int pier = 0; pier <= crossing.spans(); pier++) {
			assertEquals(0, (crossing.pier(pier) - first) % Crossing.PANEL, 1e-9);
			assertTrue(crossing.post(column(crossing.pier(pier)), 1), "a post over pier " + pier);
		}
		int posts = 0;
		for (int arc = 100; arc < 175; arc++) {
			boolean post = crossing.post(arc, 1);
			if (post)
				posts++;
			assertTrue(!post || crossing.trussed(arc, 1));
			assertEquals(arc >= column(first) && arc <= column(last), crossing.trussed(arc, 1), "at " + arc);
		}
		assertEquals((last - first) / Crossing.PANEL + 1, posts);
		assertEquals(column(first) - 100, 174 - column(last), "as many plain columns at each end");
	}

	/** The column, along an axis, in the one slice around an arc length. */
	private static int column(double arc) {
		return (int) Math.ceil(arc - 0.5);
	}

	@Test
	void theLevelOfASpanIsItsLowestTrack() {
		Crossing.Heights ramp = Crossing.Heights.of(at -> 70 + Math.max(0, Math.min(4, (at - 20) / 5)), at -> 40, at -> 0);
		assertEquals(70, ramp.lowest(0, 20));
		assertEquals(70, ramp.lowest(18, 36));
		assertEquals(73, ramp.highest(18, 36));
		assertEquals(74, ramp.lowest(40, 60));
		assertEquals(72, ramp.lowest(30.5, 39));
	}
}
