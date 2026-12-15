package cz.brunty.railgen.world;

import net.minecraft.core.BlockPos;

/**
 * How an abandoned building has fallen in: from one corner, where the walls are down to the floor, less and less
 * with the distance from it, and through a hole in the roof. Every column loses its blocks from the top, so walls
 * end in ragged crests and not in a scatter of holes. Above the walls, the eaves and gables stand where the wall
 * under them stands, and the roof over the room only where nothing around it has fallen. All of it comes from the
 * seed and the position, so the chunks a building stands in agree, and whether a block still has what it hung on can
 * be told without looking at it.
 */
record Collapse(long seed, int x0, int z0, int x1, int z1, int floor, int top, int cornerX, int cornerZ, double reach,
	int holeX, int holeZ, double holeRadius) {

	/**
	 * The collapse of the building over a box whose floor is at {@code floor} and whose walls end at {@code top}; it
	 * reaches {@code share} of the box's diagonal from the corner it starts in.
	 */
	static Collapse of(long seed, int x0, int z0, int x1, int z1, int floor, int top, double share) {
		long h = Builder.mix(seed ^ BlockPos.asLong(x0, floor, z0) * 0x9E3779B97F4A7C15L);
		int cornerX = (h & 1) == 0 ? x0 : x1;
		int cornerZ = (h & 2) == 0 ? z0 : z1;
		int holeX = x0 + (int) Math.floorMod(h >>> 8, (long) (x1 - x0 + 1));
		int holeZ = z0 + (int) Math.floorMod(h >>> 24, (long) (z1 - z0 + 1));
		return new Collapse(seed, x0, z0, x1, z1, floor, top, cornerX, cornerZ, Math.max(1, share * Math.hypot(x1 - x0,
			z1 - z0)), holeX, holeZ, 1.5 + (h >>> 40 & 3) * 0.5);
	}

	/** The share of its height that a column keeps; 1 and more where it stands whole. */
	double keep(int x, int z) {
		double distance = Math.hypot(x - cornerX, z - cornerZ) / reach;
		double rough = 0.6 * Builder.hash(seed, x >> 1, 0, z >> 1, 71) + 0.4 * Builder.hash(seed, x, 0, z, 72);
		return distance * (0.7 + 0.6 * rough);
	}

	/** Whether the block at a position has fallen; nothing at the floor or below does. */
	boolean gone(int x, int y, int z) {
		if (y <= floor)
			return false;
		if (y <= top) {
			double keep = keep(x, z);
			if (keep < 1)
				return y > floor + keep * (top - floor);
			return y == top && inHole(x, z);
		}
		// an eave or a verge hangs on the wall under it and goes with it, through the hole too
		int wx = Math.clamp(x, x0, x1), wz = Math.clamp(z, z0, z1);
		boolean overRoom = wx > x0 && wx < x1 && wz > z0 && wz < z1;
		return keep(wx, wz) < 1 || overRoom && fallenBeside(wx, wz) || inHole(wx, wz);
	}

	private boolean inHole(int x, int z) {
		return Math.hypot(x - holeX, z - holeZ) <= holeRadius;
	}

	/** Whether a column next to this one, diagonals too, has lost some of its walls. */
	private boolean fallenBeside(int x, int z) {
		for (int dx = -1; dx <= 1; dx++)
			for (int dz = -1; dz <= 1; dz++)
				if (keep(x + dx, z + dz) < 1)
					return true;
		return false;
	}
}
