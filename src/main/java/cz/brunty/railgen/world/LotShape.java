package cz.brunty.railgen.world;

/**
 * The ground of a station: a box levelled to {@code y - 1}, and a band around it where the earthworks meet the
 * terrain in slopes of one block per block.
 */
record LotShape(int x0, int z0, int x1, int z1, int y, int band) {

	/** Horizontal distance from the column to the box, 0 inside it. */
	double distance(int x, int z) {
		int dx = Math.max(0, Math.max(x0 - x, x - x1));
		int dz = Math.max(0, Math.max(z0 - z, z - z1));
		return Math.sqrt(dx * dx + dz * dz);
	}

	/** Whether the column is on the outermost ring of the box, where a raised lot ends in a wall. */
	boolean rim(int x, int z) {
		return distance(x, z) == 0 && (x == x0 || x == x1 || z == z0 || z == z1);
	}

	/** The highest the ground may stand at the column: the lot's surface inside, a block more per block out. */
	int highest(int x, int z) {
		return y - 1 + (int) Math.ceil(distance(x, z));
	}

	/** The lowest the ground may stand at the column: the lot's surface inside, a block less per block out. */
	int lowest(int x, int z) {
		return y - 1 - (int) Math.floor(distance(x, z));
	}

	/** Whether the column stands against a side of the box at a spot where a retaining wall gets a buttress. */
	boolean buttress(int x, int z, int spacing) {
		if (z == z0 - 1 || z == z1 + 1)
			return x >= x0 && x <= x1 && Math.floorMod(x - x0, spacing) == 0;
		if (x == x0 - 1 || x == x1 + 1)
			return z >= z0 && z <= z1 && Math.floorMod(z - z0, spacing) == 0;
		return false;
	}
}
