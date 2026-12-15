package cz.brunty.railgen.plan;

/**
 * The planned terrain under a path as a long section shows it: the generator's surface and the depth of water at
 * points along the path, joined by straight lines. A point lies at its arc length along the path, as
 * {@link Layout#arc} measures it. Water reaches from a wet point to the next point either way, so the points next to
 * a bank say where the water ends.
 */
public final class GroundLine {

	private final double[] arc;
	private final int[] surface;
	private final int[] depth;

	/**
	 * @param arc     where the points lie, never decreasing
	 * @param surface Y of the first air above the ground or above the water at each point
	 * @param depth   depth of the water at each point, 0 on dry land
	 */
	public GroundLine(double[] arc, int[] surface, int[] depth) {
		if (arc.length == 0 || surface.length != arc.length || depth.length != arc.length)
			throw new IllegalArgumentException("planned terrain needs a surface and a depth for each of its points");
		for (int k = 1; k < arc.length; k++)
			if (arc[k] < arc[k - 1])
				throw new IllegalArgumentException("planned terrain runs backwards at " + arc[k]);
		this.arc = arc.clone();
		this.surface = surface.clone();
		this.depth = depth.clone();
	}

	public int points() {
		return arc.length;
	}

	public double arc(int point) {
		return arc[point];
	}

	/** The piece between two points that holds {@code at}: the index of its first point. */
	private int piece(double at) {
		int lo = 0;
		int hi = arc.length - 1;
		while (hi - lo > 1) {
			int mid = (lo + hi) >>> 1;
			if (arc[mid] <= at)
				lo = mid;
			else
				hi = mid;
		}
		return lo;
	}

	/** Height of the surface at an arc length: the first air above the ground or above the water. */
	public double surface(double at) {
		int k = piece(at);
		if (k == arc.length - 1 || arc[k + 1] <= arc[k])
			return surface[k];
		double f = Math.max(0, Math.min(1, (at - arc[k]) / (arc[k + 1] - arc[k])));
		return surface[k] + (surface[k + 1] - surface[k]) * f;
	}

	/** Depth of the water at an arc length, 0 over dry land. */
	public int water(double at) {
		int k = piece(at);
		return k == arc.length - 1 ? depth[k] : Math.max(depth[k], depth[k + 1]);
	}
}
