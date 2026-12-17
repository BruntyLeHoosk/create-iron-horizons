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
	 * How many columns a column of a tunnel {@code length} long, {@code along} blocks of track into it, lies behind
	 * the faces of its mouths: the fewer of the columns behind each face within {@link #REACH} of it, 0 in a face and
	 * negative in front of one; {@link Integer#MAX_VALUE} where no face is near and beyond the tunnel. A mouth without
	 * a face, where the tube runs on into the next path, has a null face.
	 */
	static int depth(Face[] faces, double along, double length, int x, int z) {
		if (along < 0 || along >= length)
			return Integer.MAX_VALUE;
		int depth = Integer.MAX_VALUE;
		if (faces[0] != null && along <= REACH)
			depth = faces[0].depth(x, z);
		if (faces[1] != null && length - along <= REACH)
			depth = Math.min(depth, faces[1].depth(x, z));
		return depth;
	}

	/**
	 * The face of one mouth: the columns whose coordinate along x, or along z, is {@code at}. Into the tunnel that
	 * coordinate grows by {@code inward}.
	 */
	record Face(boolean alongX, int at, int inward) {

		/**
		 * The faces of the mouths of a tunnel {@code length} long whose centre line begins at {@code first} and ends
		 * at {@code last}. Each face runs square to the larger part of the track's direction at its mouth; the faces
		 * of a tunnel short enough for a column to lie within reach of both, which turns by less than an eighth of a
		 * circle, run square to the larger part of the way from one mouth to the other, so the two are parallel and
		 * never cross.
		 */
		static Face[] of(double[] first, double[] last, double length) {
			if (length > 2 * REACH || first[4] * last[4] + first[5] * last[5] < Math.sqrt(0.5))
				return new Face[] { of(first, true, length), of(last, false, length) };
			boolean alongX = Math.abs(last[0] - first[0]) >= Math.abs(last[2] - first[2]);
			return new Face[] { of(first, true, length, alongX), of(last, false, length, alongX) };
		}

		/** The face of a mouth square to the larger part of the track's direction there. */
		static Face of(double[] sample, boolean ahead, double length) {
			return of(sample, ahead, length, major(sample));
		}

		/**
		 * The face of a mouth whose nearest point of the centre line in the tunnel is {@code sample}, of a tunnel
		 * {@code length} long that lies ahead along the path's direction or behind it, whose columns share their x
		 * if {@code alongX}, else their z. A column takes its arc from the point nearest to it, so every column whose
		 * centre lies at that point or further in belongs to the tunnel. The face stands as far into the tunnel as
		 * the pilasters need to stand wholly in it, but on the centre line no further than a quarter of the tunnel.
		 */
		static Face of(double[] sample, boolean ahead, double length, boolean alongX) {
			double tx = ahead ? sample[4] : -sample[4];
			double tz = ahead ? sample[5] : -sample[5];
			double along = alongX ? tx : tz;
			double across = alongX ? tz : tx;
			int inward = along >= 0 ? 1 : -1;
			// how far the face stands in from the mouth, along its axis, where it crosses the centre line
			double lead = Math.min(PILASTER * Math.abs(across), length / 4 * Math.abs(along));
			int axis = alongX ? 0 : 2;
			int first = (int) Math.ceil(sample[axis] * inward + lead - 0.5);
			return new Face(alongX, inward > 0 ? first : -first - 1, inward);
		}

		private static boolean major(double[] sample) {
			return Math.abs(sample[4]) >= Math.abs(sample[5]);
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
