package cz.brunty.railgen.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PortalTest {

	@Test
	void columnsBeyondTheEndOfAPathThatEndsInATunnelAreInNoFace() {
		assertFalse(Portal.face(92, 40, 90, 1));
		assertFalse(Portal.face(90, 40, 90, 1));
		assertFalse(Portal.face(-0.5, 0, 50, 1));
		assertTrue(Portal.face(0.5, 0, 50, 1));
	}

	@Test
	void theFaceIsTheOutermostSliceOfColumnsAtEachEnd() {
		int face = 0;
		for (int arc = 40; arc < 90; arc++)
			if (Portal.face(arc, 40, 90, 1))
				face++;
		assertEquals(2, face);
		assertTrue(Portal.face(40, 40, 90, 1) && Portal.face(89, 40, 90, 1));
		double slice = Math.sqrt(2);
		// on a diagonal the columns of a line along the track lie a slice apart: one of them is in each face
		for (double phase : new double[] { 0, 0.5, 1.2 }) {
			int first = 0;
			int last = 0;
			for (double arc = 40 + phase; arc < 90; arc += slice) {
				if (Portal.face(arc, 40, 90, slice) && arc < 65)
					first++;
				if (Portal.face(arc, 40, 90, slice) && arc > 65)
					last++;
			}
			assertEquals(1, first, "from " + phase);
			assertEquals(1, last, "from " + phase);
		}
	}

	@Test
	void theHeadwallStandsOverTheGaugeOfTheTunnel() {
		for (double d = 0; d <= Grading.CESS; d += 0.5)
			assertEquals(Portal.HEAD, Portal.top(d));
		assertTrue(Portal.HEAD > Grading.HEADROOM + 1, "there is masonry between the vault and the coping");
	}

	@Test
	void thePilastersStandOverTheHeadwallAndTheWingsStepDownFromIt() {
		assertEquals(Portal.HEAD + 1, Portal.top(4));
		assertEquals(Portal.HEAD + 1, Portal.top(5));
		assertFalse(Portal.wing(5));
		int before = Portal.HEAD;
		for (int d = 6; d <= 9; d++) {
			assertTrue(Portal.wing(d));
			assertEquals(before - 2, Portal.top(d), "at " + d);
			before = Portal.top(d);
		}
		assertTrue(before >= 0, "the wing ends above the foot of the cutting");
		assertFalse(Portal.wing(10));
	}
}
