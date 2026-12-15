package cz.brunty.railgen.world;

/**
 * Positions along the track for things that repeat: piers, posts, lamps. A column takes the arc length of the
 * nearest point of the centre line, corrected by how far along the track the column lies from that point, so
 * columns across the track share one position on axes, diagonals and curves alike.
 */
final class Chainage {

	private Chainage() {}

	/** Arc length of the point of the centre line abreast of a column, from the nearest known point of the line. */
	static double project(double arc, double pointX, double pointZ, double tangentX, double tangentZ, double columnX,
		double columnZ) {
		return arc + (columnX - pointX) * tangentX + (columnZ - pointZ) * tangentZ;
	}

	/**
	 * The length of track over which every line of columns along the track has exactly one column: one block on
	 * axes, 1.41 on diagonals. A structure one slice long is therefore whole, never doubled and never missing.
	 */
	static double slice(double tangentX, double tangentZ) {
		return Math.abs(tangentX) + Math.abs(tangentZ);
	}

	/** Position within a repeating span of {@code spacing} blocks of track, from 0 at the start of the span. */
	static double within(double arc, int spacing) {
		double position = arc % spacing;
		return position < 0 ? position + spacing : position;
	}
}
