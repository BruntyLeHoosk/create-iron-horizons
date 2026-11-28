package cz.brunty.railgen.plan;

/** The eight track headings, clockwise as seen from above (+x east, +z south). */
public enum Dir {
	E(1, 0), SE(1, 1), S(0, 1), SW(-1, 1), W(-1, 0), NW(-1, -1), N(0, -1), NE(1, -1);

	private static final Dir[] VALUES = values();

	public final int dx;
	public final int dz;

	Dir(int dx, int dz) {
		this.dx = dx;
		this.dz = dz;
	}

	public boolean diagonal() {
		return dx != 0 && dz != 0;
	}

	public Dir rotate(int steps) {
		return VALUES[Math.floorMod(ordinal() + steps, 8)];
	}

	public Dir opposite() {
		return rotate(4);
	}

	public double stepLength() {
		return diagonal() ? Math.sqrt(2) : 1;
	}

	/** Signed number of 45° steps from this heading to {@code other}, in [-3, 4]. */
	public int stepsTo(Dir other) {
		int d = Math.floorMod(other.ordinal() - ordinal(), 8);
		return d > 4 ? d - 8 : d;
	}
}
