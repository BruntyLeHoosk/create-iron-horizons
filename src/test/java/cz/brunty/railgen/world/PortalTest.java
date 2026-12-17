package cz.brunty.railgen.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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

	/**
	 * The columns of a tunnel {@code length} long that begins 20 blocks along a line heading {@code heading} degrees
	 * from +x towards +z and turns by {@code turn} degrees evenly over the tunnel, as {x, z, distance from the centre
	 * line, blocks into the tunnel}, each taken from the point of the centre line nearest to it, as the builder does.
	 */
	private static List<double[]> columns(double heading, double turn, double length, double[][] ends) {
		double step = 0.25;
		List<double[]> line = new ArrayList<>();
		double x = 100.3;
		double z = 100.7;
		for (double arc = 0; arc <= length + 40; arc += step) {
			double h = Math.toRadians(heading + turn * Math.max(0, Math.min(1, (arc - 20) / length)));
			double[] s = sample(x, z, Math.cos(h), Math.sin(h));
			s[8] = arc - 20;
			line.add(s);
			x += step * s[4];
			z += step * s[5];
		}
		ends[0] = line.get((int) Math.round(20 / step));
		ends[1] = line.get((int) Math.round((20 + length) / step) - 1);
		List<double[]> columns = new ArrayList<>();
		for (int cx = 60; cx <= 160; cx++)
			for (int cz = 60; cz <= 160; cz++) {
				double[] nearest = null;
				double best = Double.MAX_VALUE;
				for (double[] s : line) {
					double d = Math.hypot(cx + 0.5 - s[0], cz + 0.5 - s[2]);
					if (d < best) {
						best = d;
						nearest = s;
					}
				}
				double along = Chainage.project(nearest[8], nearest[0], nearest[2], nearest[4], nearest[5], cx + 0.5,
					cz + 0.5);
				if (best <= Portal.WING && along >= 0 && along < length)
					columns.add(new double[] { cx, cz, best, along });
			}
		return columns;
	}

	@Test
	void everyColumnOfAShortTunnelIsTubeOrFaceOrCuttingBeforeAWholeFace() {
		for (double length : new double[] { 12, 13, 17, 24, 30, 38 })
			for (double heading = 0; heading <= 90; heading += 2.5)
				for (double turn : new double[] { -12, 0, 12 }) {
					double[][] ends = new double[2][];
					List<double[]> columns = columns(heading, turn, length, ends);
					Portal.Face[] faces = Portal.Face.of(ends[0], ends[1], length);
					Map<Long, Integer> depth = new HashMap<>();
					for (double[] c : columns)
						depth.put(key(c[0], c[1]), Portal.depth(faces, c[3], length, (int) c[0], (int) c[1]));
					String tunnel = length + " blocks at " + heading + " turning " + turn + ": ";
					for (double[] c : columns) {
						int x = (int) c[0];
						int z = (int) c[1];
						int own = depth.get(key(x, z));
						if (c[2] < 0.5 && Math.abs(c[3] - length / 2) < 0.5)
							assertTrue(own > 0, tunnel + "the middle of the centre line lies in the tube");
						for (int k = 0; k < 2; k++)
							if (faces[k].depth(x, z) == 0 && (k == 0 ? c[3] : length - c[3]) <= Portal.REACH)
								assertEquals(0, own, tunnel + "the face at " + x + "," + z + " is whole");
						if (own <= 0 || c[2] > TrackBuilder.TUNNEL_WALL)
							continue;
						for (int[] step : new int[][] { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } }) {
							Integer beside = depth.get(key(x + step[0], z + step[1]));
							assertTrue(beside == null || beside >= 0,
								tunnel + "the tube at " + x + "," + z + " borders the cutting only through a face");
						}
					}
				}
	}

	private static long key(double x, double z) {
		return (long) x << 32 ^ (long) z & 0xFFFFFFFFL;
	}

	@Test
	void aMouthWithoutAFaceLeavesTheTubeRunningOn() {
		double[] first = sample(100.5, 20.5, 1, 0);
		double[] last = sample(119.5, 20.5, 1, 0);
		Portal.Face[] faces = Portal.Face.of(first, last, 20);
		assertEquals(0, Portal.depth(faces, 0.1, 20, 100, 20));
		faces[0] = null;
		assertEquals(Integer.MAX_VALUE, Portal.depth(faces, 0.1, 20, 100, 20));
		assertEquals(-1, Portal.depth(faces, 19.9, 20, 120, 20), "the other mouth keeps its face");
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
