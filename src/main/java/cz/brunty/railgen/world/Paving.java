package cz.brunty.railgen.world;

/** How two kinds of paving or flooring are laid together. */
enum Paving {
	CHECKER, STRIPES, SPECKLE, HERRINGBONE;

	/** Whether the block at (x, z) is the second kind; {@code roll} is a random number in [0, 1) for that position. */
	boolean second(int x, int z, double roll) {
		return switch (this) {
		case CHECKER -> (x + z & 1) != 0;
		case STRIPES -> Math.floorMod(x, 4) == 0;
		case SPECKLE -> roll < 0.25;
		case HERRINGBONE -> ((x >> 1) + z & 1) != 0;
		};
	}
}
