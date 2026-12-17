package cz.brunty.railgen.world;

/**
 * The face of a tunnel mouth: a headwall over the opening between two pilasters, and wing walls that step down into
 * the sides of the cutting. It is the outermost slice of columns of the tunnel, taken from where the plan lets the
 * tunnel begin, so a mouth on a chunk border is built whole from both sides.
 */
final class Portal {

	/** The highest row of the headwall above the bottom of the track; a coping of slabs lies on it. */
	static final int HEAD = 9;
	/** The pilasters beside the opening reach this far from the centre line. */
	static final double PILASTER = 5.5;
	/** The wing walls end here. */
	static final double WING = Grading.CORRIDOR;

	private Portal() {}

	/**
	 * Whether an arc length lies in the face of a tunnel that runs from {@code from} to {@code to}. Columns beyond
	 * the end of a path that ends in a tunnel lie outside the run, and so in no face.
	 */
	static boolean face(double arc, double from, double to, double slice) {
		return arc >= from && arc < from + slice || arc < to && arc >= to - slice;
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
