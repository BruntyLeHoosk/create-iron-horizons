package cz.brunty.railgen.debug;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ClearanceTest {

	@Test
	void aBoxBesideAStraightLineIsAsFarAsItsNearFace() {
		assertEquals(2.5, Clearance.segmentToBox(0.5, 0, 0.5, 1, 3, 0.25, 4, 0.75), 1e-9);
		assertEquals(2.5, Clearance.segmentToBox(0.5, 0, 0.5, 1, -3, 0.25, -2, 0.75), 1e-9);
	}

	@Test
	void aBoxPastTheEndOfASegmentIsMeasuredFromTheEnd() {
		assertEquals(Math.hypot(1, 2), Clearance.segmentToBox(0, 0, 1, 0, 3, 1, 4, 2), 1e-9);
	}

	/** The post of a wall whose block centre lies 2√2 from a diagonal line reaches to 2√2 − 0.25√2 from it. */
	@Test
	void theCornerOfAPostReachesTowardsADiagonalLine() {
		double c = 2;
		double expected = 2 * Math.sqrt(2) - 0.25 * Math.sqrt(2);
		assertEquals(expected, Clearance.segmentToBox(-1, -1, 1, 1, c - 0.25, -c - 0.25, c + 0.25, -c + 0.25), 1e-9);
	}

	/** Half a block of a curve of radius 24, as the self test samples it, and the same along a straight line. */
	@Test
	void aChordOfACurveLiesItsSagittaInsideIt() {
		double r = 24;
		double turn = 0.5 / r;
		double sagitta = Clearance.sagitta(r, 0, 0, 1, r * Math.cos(turn), r * Math.sin(turn), -Math.sin(turn),
			Math.cos(turn));
		assertEquals(r * (1 - Math.cos(turn / 2)), sagitta, 1e-12);
		assertTrue(sagitta > 1e-4, "more than the self test's leeway for rounding");
		assertEquals(0, Clearance.sagitta(0.5, 0, 0, 1, 0.5, 0.5, 0, 1), 1e-12);
	}

	@Test
	void theStripOfASegmentEndsSquare() {
		assertFalse(Clearance.inStrip(0, 0.5, 4, 0.5, 2.5, 4.25, 2.25, 4.75, 2.75), "a post beyond the end");
		assertTrue(Clearance.inStrip(0, 0.5, 4, 0.5, 2.5, 3.75, 2.25, 4.25, 2.75), "a post reaching back over it");
		assertFalse(Clearance.inStrip(0, 0.5, 4, 0.5, 2.5, 1, 3, 2, 4), "a block touching the edge of the gauge");
		assertTrue(Clearance.inStrip(0, 0.5, 4, 0.5, 2.5, 1, 2.9, 2, 3.9));
	}

	@Test
	void theStripOfADiagonalSegmentCatchesTheCornerOfAPost() {
		double c = 2;
		assertTrue(Clearance.inStrip(-1, -1, 1, 1, 2.5, c - 0.25, -c - 0.25, c + 0.25, -c + 0.25));
		assertFalse(Clearance.inStrip(-1, -1, 1, 1, 2.4, c - 0.25, -c - 0.25, c + 0.25, -c + 0.25));
	}

	@Test
	void aBoxTheSegmentEndsInIsNoDistanceAway() {
		assertEquals(0, Clearance.segmentToBox(0, 0, 0.5, 0.5, 0.25, 0.25, 1, 1), 1e-9);
	}
}
