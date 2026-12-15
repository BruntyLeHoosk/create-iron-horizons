package cz.brunty.railgen.plan;

public final class Geometry {

	/** By {@link StrictMath}: every curve length depends on it, and it must be the same on every machine. */
	private static final double TAN_PI_8 = StrictMath.tan(Math.PI / 8);

	private static final int RADII = Move.Radius.values().length;
	/** A curve is as long wherever it lies, so its length is worked out once for each heading, side and radius. */
	private static final double[] TURN_LENGTHS = new double[Dir.values().length * 2 * RADII];

	static {
		for (Dir dir : Dir.values())
			for (int side = -1; side <= 1; side += 2)
				for (Move.Radius radius : Move.Radius.values())
					TURN_LENGTHS[(dir.ordinal() * 2 + (side + 1) / 2) * RADII + radius.ordinal()] = turnLength(new Cursor(0,
						0, dir), new Move.Turn(side, radius));
	}

	private Geometry() {}

	public interface SampleSink {
		void accept(double x, double z, double arc);
	}

	/** Block offset from the start block of a 45° curve to its end block. */
	public static int[] turnOffset(Dir from, int side, Move.Radius r) {
		Dir to = from.rotate(side);
		if (!from.diagonal()) {
			Dir across = from.rotate(2 * side);
			return new int[] { r.along * from.dx + r.across * across.dx, r.along * from.dz + r.across * across.dz };
		}
		Dir across = to.rotate(-2 * side);
		return new int[] { r.along * to.dx + r.across * across.dx, r.along * to.dz + r.across * across.dz };
	}

	/** Where a curve attaches to the block at (x, z): the face centre, or the corner for diagonal track. */
	public static double[] curveEnd(int x, int z, Dir towardsCurve) {
		return new double[] { x + 0.5 + 0.5 * towardsCurve.dx, z + 0.5 + 0.5 * towardsCurve.dz };
	}

	/**
	 * Lengths of the two tangents of the curve from {@code from} to {@code to}: from each curve end to the
	 * intersection of the tracks' axes. Null when the axes are parallel or the intersection lies behind an end.
	 */
	public static double[] tangents(Cursor from, Cursor to) {
		double[] a = curveEnd(from.x(), from.z(), from.dir());
		double[] b = curveEnd(to.x(), to.z(), to.dir().opposite());
		double ux = from.dir().dx / from.dir().stepLength();
		double uz = from.dir().dz / from.dir().stepLength();
		double vx = -to.dir().dx / to.dir().stepLength();
		double vz = -to.dir().dz / to.dir().stepLength();
		double det = -ux * vz + vx * uz;
		if (Math.abs(det) < 1e-9)
			return null;
		double dx = b[0] - a[0];
		double dz = b[1] - a[1];
		double t = (-dx * vz + vx * dz) / det;
		double s = (ux * dz - uz * dx) / det;
		if (t <= 0 || s <= 0)
			return null;
		return new double[] { t, s };
	}

	public static double length(Cursor c, Move m) {
		if (m instanceof Move.Straight s)
			return s.steps() * c.dir().stepLength();
		Move.Turn turn = (Move.Turn) m;
		return TURN_LENGTHS[(c.dir().ordinal() * 2 + (turn.side() + 1) / 2) * RADII + turn.radius().ordinal()];
	}

	private static double turnLength(Cursor c, Move.Turn m) {
		Cursor end = c.advance(m);
		double[] tan = tangents(c, end);
		if (tan == null)
			throw new IllegalStateException("degenerate turn " + m + " from " + c);
		double radius = (tan[0] + tan[1]) / 2 / TAN_PI_8;
		return radius * Math.PI / 4 + c.dir().stepLength() / 2 + end.dir().stepLength() / 2;
	}

	/**
	 * Calls {@code sink} with points on the centre line of {@code m} roughly {@code spacing} apart, starting after
	 * the cursor block's centre and ending on the centre of the move's last block. Curves are approximated by a
	 * quadratic Bézier through the tangent intersection, which is within a fraction of a block of Create's curve.
	 */
	public static void samples(Cursor c, Move m, double spacing, SampleSink sink) {
		double cx = c.x() + 0.5;
		double cz = c.z() + 0.5;
		if (m instanceof Move.Straight s) {
			double len = s.steps() * c.dir().stepLength();
			int count = Math.max(1, (int) Math.ceil(len / spacing));
			for (int i = 1; i <= count; i++) {
				double f = (double) i / count;
				sink.accept(cx + c.dir().dx * s.steps() * f, cz + c.dir().dz * s.steps() * f, len * f);
			}
			return;
		}
		Cursor end = c.advance(m);
		double[] tan = tangents(c, end);
		if (tan == null)
			throw new IllegalStateException("degenerate turn " + m + " from " + c);
		double[] a = curveEnd(c.x(), c.z(), c.dir());
		double[] b = curveEnd(end.x(), end.z(), end.dir().opposite());
		double ix = a[0] + c.dir().dx / c.dir().stepLength() * tan[0];
		double iz = a[1] + c.dir().dz / c.dir().stepLength() * tan[0];
		double total = length(c, m);
		int count = Math.max(2, (int) Math.ceil(total / spacing));
		for (int i = 1; i <= count; i++) {
			double f = (double) i / count;
			double x;
			double z;
			double lead = c.dir().stepLength() / 2 / total;
			double tail = end.dir().stepLength() / 2 / total;
			if (f <= lead) {
				double g = f / lead;
				x = cx + (a[0] - cx) * g;
				z = cz + (a[1] - cz) * g;
			} else if (f >= 1 - tail) {
				double g = (f - (1 - tail)) / tail;
				x = b[0] + (end.x() + 0.5 - b[0]) * g;
				z = b[1] + (end.z() + 0.5 - b[1]) * g;
			} else {
				double t = (f - lead) / (1 - lead - tail);
				double u = 1 - t;
				x = u * u * a[0] + 2 * u * t * ix + t * t * b[0];
				z = u * u * a[1] + 2 * u * t * iz + t * t * b[1];
			}
			sink.accept(x, z, total * f);
		}
	}
}
