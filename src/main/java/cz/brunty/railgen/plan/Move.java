package cz.brunty.railgen.plan;

public sealed interface Move {

	/** {@code steps} track blocks straight ahead. */
	record Straight(int steps) implements Move {
		public Straight {
			if (steps < 1)
				throw new IllegalArgumentException("steps must be positive: " + steps);
		}
	}

	/** A 45° curve; {@code side} +1 turns clockwise (seen from above), -1 counter-clockwise. */
	record Turn(int side, Radius radius) implements Move {
		public Turn {
			if (side != 1 && side != -1)
				throw new IllegalArgumentException("side must be +-1: " + side);
		}
	}

	/**
	 * Block offsets of a 45° curve, measured along the orthogonal heading and across it. They are chosen so that
	 * both tangents of the curve are nearly equally long, which is what Create's own curve placement produces.
	 */
	enum Radius {
		SMALL(7, 3), MEDIUM(12, 5), LARGE(19, 8);

		public final int along;
		public final int across;

		Radius(int along, int across) {
			this.along = along;
			this.across = across;
		}
	}
}
