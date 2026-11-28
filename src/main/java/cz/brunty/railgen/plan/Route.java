package cz.brunty.railgen.plan;

import java.util.List;

/** A planned connection between two hubs and what stands beside it. */
public record Route(Layout layout, List<Hut> huts, List<Ruin> ruins, List<Spur> spurs) {

	/**
	 * A small lineman's hut. (x, y, z) is the middle of its floor at track height; {@code facing} points from the
	 * hut towards the track.
	 */
	public record Hut(int x, int y, int z, Dir facing) {
		public static final int HALF = 2;
	}

	/** An abandoned building; {@code large} ones are warehouses, the others houses. */
	public record Ruin(int x, int y, int z, Dir facing, boolean large) {
		public int halfAlong() {
			return large ? 5 : 4;
		}

		public int halfAcross() {
			return large ? 4 : 3;
		}
	}

	/** A derelict siding beside the line: {@code length} straight track blocks from (x, y, z) towards {@code dir}. */
	public record Spur(int x, int y, int z, Dir dir, int length) {}
}
