package cz.brunty.railgen.world;

import net.minecraft.core.BlockPos;

/**
 * How an abandoned building has fallen in: from one corner, where the walls are down to the floor, less and less
 * with the distance from it, and through a hole in the roof. Every column loses its blocks from the top, so walls
 * end in ragged crests and not in a scatter of holes. All of it comes from the seed and the position, so the chunks
 * a building stands in agree, and whether a block still has what it hung on can be told without looking at it.
 */
record Collapse(long seed, int floor, int top, int cornerX, int cornerZ, double reach, int holeX, int holeZ,
	double holeRadius) {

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
		return new Collapse(seed, floor, top, cornerX, cornerZ, Math.max(1, share * Math.hypot(x1 - x0, z1 - z0)), holeX,
			holeZ, 1.5 + (h >>> 40 & 3) * 0.5);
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
		double keep = keep(x, z);
		if (keep < 1)
			return y > floor + keep * (top - floor);
		return y >= top && Math.hypot(x - holeX, z - holeZ) <= holeRadius;
	}
}
