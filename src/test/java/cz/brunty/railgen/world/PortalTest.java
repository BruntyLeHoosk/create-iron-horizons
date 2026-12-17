package cz.brunty.railgen.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PortalTest {

	private static double[] sample(double x, double z, double tx, double tz) {
		double[] s = new double[9];
		s[0] = x;
		s[2] = z;
		s[4] = tx;
		s[5] = tz;
		return s;
	}

	@Test
	void onAnAxisTheFaceIsTheFirstColumnAtTheSampleInTheTunnelOrBeyondIt() {
		Portal.Face east = Portal.Face.of(sample(100.5, 20.5, 1, 0), true, 50);
		assertEquals(0, east.depth(100, 20));
		assertEquals(-1, east.depth(99, 25), "in front of the face the cutting runs on");
		assertEquals(1, east.depth(101, 16));
		assertEquals(0, Portal.Face.of(sample(100, 20.5, 1, 0), true, 50).depth(100, 20));
		assertEquals(0, Portal.Face.of(sample(100, 20.5, 1, 0), false, 50).depth(99, 20), "from an end, inwards is back");
		assertEquals(0, Portal.Face.of(sample(100.5, 20.5, -1, 0), true, 50).depth(100, 20));
		assertEquals(0, Portal.Face.of(sample(20.5, -7.2, 0, -1), true, 50).depth(20, -8));
	}

	@Test
	void onADiagonalTheFaceIsAFlatSkewWallWhosePilastersStandInTheTunnel() {
		double half = Math.sqrt(0.5);
		double[] at = sample(100.5, 100.5, half, half);
		Portal.Face face = Portal.Face.of(at, true, 80);
		for (double w = -Portal.PILASTER; w <= Portal.PILASTER; w += 0.25) {
			// the point of the face that lies w beside the centre line is no nearer the open line than the mouth
			double x = at[0] - w * half;
			double z = at[2] + w * half;
			for (double along = -3; along < 12; along += 0.05) {
				int cx = (int) Math.floor(x + along * half);
				int cz = (int) Math.floor(z + along * half);
				if (face.depth(cx, cz) == 0)
					assertTrue(along > -1, "at " + w + " the face lies " + along + " in front of the mouth");
			}
		}
		// a line of columns along the track meets the face in one column
		for (int k = -5; k <= 5; k++) {
			int count = 0;
			for (int n = -20; n < 40; n++)
				if (face.depth(100 + k + n, 100 + n) == 0)
					count++;
			assertEquals(1, count);
		}
	}

	@Test
	void theFacesOfAShortTunnelStandNoFurtherInThanAQuarterOfIt() {
		double half = Math.sqrt(0.5);
		Portal.Face face = Portal.Face.of(sample(100.5, 100.5, half, half), true, 12);
		assertTrue(face.depth(103, 103) >= 0, "three blocks in, on the centre line, lies behind the face");
	}

	@Test
	void theHeadwallStandsOverTheGaugeOfTheTunnel() {
		for (double d = 0; d <= Grading.CESS; d += 0.5)
			assertEquals(Portal.HEAD, Portal.top(d));
		assertTrue(Portal.HEAD > Tunnels.ROOF + 1, "there is masonry between the keystone and the coping");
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
