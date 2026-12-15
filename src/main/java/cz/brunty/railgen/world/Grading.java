package cz.brunty.railgen.world;

/**
 * The cross-section of the open line: how high the ground beside the track may stand and how low it may lie, by its
 * distance from the centre line. Heights are relative to the formation, the level of the ballast one block below the
 * bottom of the track. A column standing above its cut level is cut down to it, one lying below its fill level is
 * filled up to it, and everything between stays as it is, so the earthworks end where they meet the terrain.
 */
final class Grading {

	/** Half the width of the ballast, which is the loading gauge. */
	static final double GAUGE = 2.5;
	/** Rows of the gauge above the bottom of the track, as many as a tunnel keeps clear. */
	static final int HEADROOM = 6;
	/** The cess, the level strip beside the ballast, ends here and the slopes begin. */
	static final double CESS = 3.5;
	/** Where the slope of an embankment turns from one in one to one in two. */
	static final double TOE = 5.5;
	/** The earthworks end here. */
	static final double CORRIDOR = 9.5;
	/** Ground higher than this above the formation is not opened: over the track it is roofed, beside it it stays. */
	static final int MAX_CUT = 14;
	/** A deeper gap is not filled: under the track it is bridged, beside it it stays. */
	static final int MAX_FILL = 8;
	/** Soil left standing higher than this beside a cutting is held by a retaining wall. */
	static final int MAX_FACE = 3;
	/** Tallest retaining wall. */
	static final int WALL_HEIGHT = 6;
	/** Half the width of a wall's post, the widest post of any railing. */
	static final double POST = 0.25;
	/** A chunk measures its columns and this many beyond: a column must know how low the columns beside it are cut. */
	static final int MARGIN = 1;
	/** Points of the centre line this far from a chunk, along x or z, shape columns the chunk measures. */
	static final int REACH = reach(CORRIDOR) + MARGIN;

	private Grading() {}

	/** The lowest a column {@code d} blocks from the centre line may lie: the slope of an embankment. */
	static int fillLevel(double d) {
		if (d <= GAUGE)
			return 0;
		if (d <= TOE)
			return -(int) Math.ceil(d - GAUGE);
		return -(int) Math.ceil(TOE - GAUGE) - (int) Math.ceil((d - TOE) / 2);
	}

	/**
	 * The highest a column {@code d} blocks from the centre line may stand: the side of a cutting, one in one in
	 * soil and twice as steep in rock.
	 */
	static int cutLevel(double d, boolean rock) {
		if (d <= CESS)
			return 0;
		int steps = (int) Math.ceil(d - CESS);
		return rock ? 2 * steps : steps;
	}

	/** Whether a column of natural height {@code ground} stands too high to be opened. */
	static boolean capped(int ground) {
		return ground > MAX_CUT;
	}

	/**
	 * Whether a column lies in the outermost ring of the earthworks. The column beyond it keeps its height, which can
	 * be far above a cut, so soil here is never cut down.
	 */
	static boolean edge(double d) {
		return d > CORRIDOR - 1;
	}

	/** Whether a column standing above its cut level is cut down to it: everywhere but soil in the outermost ring. */
	static boolean cuts(double d, boolean rock) {
		return rock || !edge(d);
	}

	/**
	 * Whether a column in soil stays behind a retaining wall instead of being left as a tall bare face: where the
	 * ground stands too high to be opened, and in the outermost ring where it would stand more than
	 * {@link #MAX_FACE} over the ring cut inside it.
	 */
	static boolean retained(double d, int ground, boolean rock) {
		if (rock)
			return false;
		if (edge(d))
			return ground - (cutLevel(d, false) - 1) > MAX_FACE;
		return capped(ground) && ground - cutLevel(d, false) > MAX_FACE;
	}

	/** The top of the retaining wall of a column of natural height {@code ground}; its foot is the cut level. */
	static int wallTop(double d, int ground) {
		return Math.min(ground, cutLevel(d, false) + WALL_HEIGHT);
	}

	/**
	 * Whether a box reaching {@code half} from the centre of a column {@code d} from the centre line stays outside the
	 * gauge, on a line whose slice is {@code slice}: a square that wide reaches {@code half * slice} towards the line.
	 */
	static boolean clears(double d, double slice, double half) {
		return d - half * slice >= GAUGE;
	}

	/**
	 * Whether such a box, standing in rows {@code from} to {@code to}, stays outside the gauge of a track whose bottom
	 * lies in row {@code track}: below the gauge, above it or beside it.
	 */
	static boolean clears(double d, double slice, double half, int track, int from, int to) {
		return to <= track || from > track + HEADROOM || clears(d, slice, half);
	}

	/**
	 * Whether a column of a bridge carries the railing: the band one slice wide just outside the gauge where a railing
	 * post, as wide as a wall's, stays clear of it, so the two rows of a diagonal railing touch and join up.
	 */
	static boolean railing(double d, double slice) {
		return d > GAUGE + POST * slice && d <= deckEdge(slice);
	}

	/** How far from the centre line the deck of a bridge reaches, its railing included. */
	static double deckEdge(double slice) {
		return GAUGE + (1 + POST) * slice;
	}

	/**
	 * How far from the block of a point of the centre line, along x or z, a column can lie and still be within
	 * {@code radius} of that point. A chunk must be given every point that far from any column it measures, or
	 * neighbouring chunks would build different cross-sections.
	 */
	static int reach(double radius) {
		return (int) Math.ceil(radius + 0.5);
	}

	/** The first chunk, along x or z, that measures columns from a point of the centre line at {@code coordinate}. */
	static int firstChunk(double coordinate) {
		return ((int) Math.floor(coordinate) - REACH) >> 4;
	}

	/** The last chunk, along x or z, that measures columns from a point of the centre line at {@code coordinate}. */
	static int lastChunk(double coordinate) {
		return ((int) Math.floor(coordinate) + REACH) >> 4;
	}
}
