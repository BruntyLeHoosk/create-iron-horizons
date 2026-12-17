package cz.brunty.railgen.world;

/**
 * The face of a tunnel mouth: a ring of the accent round the vaulted opening with a keystone over its crown, a
 * headwall over it with a course of the accent under its coping, between two pilasters, and wing walls that step
 * down into the sides of the cutting. The face is a flat wall along a block axis, square to the track on an axis and
 * skewed on a diagonal or a curve, set just inside where the plan lets the tunnel begin; the columns of the tunnel in
 * front of it are open cutting. It is taken from the plan alone, so a mouth on a chunk border is built whole from
 * both sides.
 */
final class Portal {

	/** The highest row of the headwall above the bottom of the track; a coping of slabs lies on it. */
	static final int HEAD = Tunnels.ROOF + 2;
	/** The pilasters beside the opening reach this far from the centre line. */
	static final double PILASTER = 5.5;
	/** The wing walls end here. */
	static final double WING = Grading.CORRIDOR;

	/** Columns of a tunnel this far along the track from a mouth can lie in its face or in front of it. */
	static final double REACH = 2 * WING;

	private Portal() {}

	/**
	 * The face of one mouth: the columns whose coordinate along x, or along z, is {@code at}. Into the tunnel that
	 * coordinate grows by {@code inward}.
	 */
	record Face(boolean alongX, int at, int inward) {

		/**
		 * The face of a mouth whose nearest point of the centre line in the tunnel is {@code sample}, of a tunnel
		 * {@code length} long that lies ahead along the path's direction or behind it. A column takes its arc from
		 * the point nearest to it, so every column whose centre lies at that point or further in belongs to the
		 * tunnel. The face runs square to the larger part of the track's direction, as far into the tunnel as the
		 * pilasters need to stand wholly in it, but on the centre line no further than a quarter of the tunnel, so the
		 * faces of a short one never cross.
		 */
		static Face of(double[] sample, boolean ahead, double length) {
			double tx = ahead ? sample[4] : -sample[4];
			double tz = ahead ? sample[5] : -sample[5];
			boolean alongX = Math.abs(tx) >= Math.abs(tz);
			int inward = (alongX ? tx : tz) >= 0 ? 1 : -1;
			// how far the face stands in from the mouth, along its axis, where it crosses the centre line
			double lead = Math.min(PILASTER * Math.min(Math.abs(tx), Math.abs(tz)),
				length / 4 * Math.max(Math.abs(tx), Math.abs(tz)));
			int axis = alongX ? 0 : 2;
			int first = (int) Math.ceil(sample[axis] * inward + lead - 0.5);
			return new Face(alongX, inward > 0 ? first : -first - 1, inward);
		}

		/** How many columns into the tunnel the column at (x, z) lies behind the face: 0 in it, negative in front. */
		int depth(int x, int z) {
			return ((alongX ? x : z) - at) * inward;
		}
	}

	/**
	 * The highest row of masonry in the face at {@code d} from the centre line, above the bottom of the track: the
	 * headwall over the opening, a pilaster a block higher beside it, and beyond them the wing wall, two blocks lower
	 * with every block outwards.
	 */
	static int top(double d) {
		if (d <= Grading.CESS)
			return HEAD;
		if (d <= PILASTER)
			return HEAD + 1;
		return HEAD - 2 * (int) Math.ceil(d - PILASTER);
	}

	/** Whether a column of the face is part of a wing wall, which only faces the ground it finds. */
	static boolean wing(double d) {
		return d > PILASTER && d <= WING;
	}
}
