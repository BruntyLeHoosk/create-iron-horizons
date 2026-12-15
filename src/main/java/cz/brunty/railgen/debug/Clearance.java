package cz.brunty.railgen.debug;

/** Horizontal distances between a stretch of a centre line and the collision box of a block beside it. */
final class Clearance {

	private Clearance() {}

	/**
	 * The distance between the segment from {@code (ax, az)} to {@code (bx, bz)} and the box spanning {@code x0..x1}
	 * by {@code z0..z1}: the nearest pair of points of two convex shapes always includes a corner of one of them.
	 */
	static double segmentToBox(double ax, double az, double bx, double bz, double x0, double z0, double x1,
		double z1) {
		double best = Math.min(pointToBox(ax, az, x0, z0, x1, z1), pointToBox(bx, bz, x0, z0, x1, z1));
		best = Math.min(best, pointToSegment(x0, z0, ax, az, bx, bz));
		best = Math.min(best, pointToSegment(x0, z1, ax, az, bx, bz));
		best = Math.min(best, pointToSegment(x1, z0, ax, az, bx, bz));
		return Math.min(best, pointToSegment(x1, z1, ax, az, bx, bz));
	}

	/**
	 * Whether the box spanning {@code x0..x1} by {@code z0..z1} reaches into the strip {@code half} wide either side
	 * of the segment from {@code (ax, az)} to {@code (bx, bz)}, which ends square at both ends: the end of a track has
	 * no gauge beyond it. Two rectangles overlap unless one of their four edge directions separates them.
	 */
	static boolean inStrip(double ax, double az, double bx, double bz, double half, double x0, double z0, double x1,
		double z1) {
		double length = Math.hypot(bx - ax, bz - az);
		double ux = (bx - ax) / length;
		double uz = (bz - az) / length;
		double cx = (ax + bx) / 2;
		double cz = (az + bz) / 2;
		double hx = (x1 - x0) / 2;
		double hz = (z1 - z0) / 2;
		double dx = (x0 + x1) / 2 - cx;
		double dz = (z0 + z1) / 2 - cz;
		return overlap(dx, length / 2 * Math.abs(ux) + half * Math.abs(uz), hx)
			&& overlap(dz, length / 2 * Math.abs(uz) + half * Math.abs(ux), hz)
			&& overlap(dx * ux + dz * uz, length / 2, hx * Math.abs(ux) + hz * Math.abs(uz))
			&& overlap(-dx * uz + dz * ux, half, hx * Math.abs(uz) + hz * Math.abs(ux));
	}

	/**
	 * How far the chord between two points of a curve lies inside the curve at most, from the directions of the curve
	 * at both points: a block that only touches the curve can reach this far past the chord.
	 */
	static double sagitta(double ax, double az, double atx, double atz, double bx, double bz, double btx, double btz) {
		double turn = Math.atan2(Math.abs(atx * btz - atz * btx), atx * btx + atz * btz);
		return Math.hypot(bx - ax, bz - az) * Math.tan(turn / 4) / 2;
	}

	/** Whether two intervals whose centres lie {@code apart} along an axis, of these half lengths, overlap. */
	private static boolean overlap(double apart, double one, double other) {
		return Math.abs(apart) < one + other - 1e-6;
	}

	private static double pointToBox(double px, double pz, double x0, double z0, double x1, double z1) {
		return Math.hypot(Math.max(0, Math.max(x0 - px, px - x1)), Math.max(0, Math.max(z0 - pz, pz - z1)));
	}

	private static double pointToSegment(double px, double pz, double ax, double az, double bx, double bz) {
		double ex = bx - ax;
		double ez = bz - az;
		double length = ex * ex + ez * ez;
		double t = length == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * ex + (pz - az) * ez) / length));
		return Math.hypot(px - ax - t * ex, pz - az - t * ez);
	}
}
