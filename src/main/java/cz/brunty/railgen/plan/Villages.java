package cz.brunty.railgen.plan;

import java.util.List;

/** The villages near a station or a route, which keep clear of them. */
final class Villages {

	/**
	 * How far along either axis a village keeps the railway from its centre: as far as the game lets its streets and
	 * houses reach, 80 blocks, and the room a line's earthworks take beside them.
	 */
	static final int REACH = 96;

	private final List<int[]> centres;

	/** The villages that reach into the area between (minX, minZ) and (maxX, maxZ). */
	Villages(Terrain terrain, int minX, int minZ, int maxX, int maxZ) {
		centres = terrain.villages(minX - REACH, minZ - REACH, maxX + REACH, maxZ + REACH);
	}

	boolean none() {
		return centres.isEmpty();
	}

	/** Whether a village reaches (x, z). */
	boolean reach(double x, double z) {
		return reach(x, z, 0, 0);
	}

	/** Whether a village reaches the footprint that extends {@code halfX} and {@code halfZ} from (x, z). */
	boolean reach(double x, double z, int halfX, int halfZ) {
		for (int[] centre : centres)
			if (Math.abs(x - centre[0]) <= halfX + REACH && Math.abs(z - centre[1]) <= halfZ + REACH)
				return true;
		return false;
	}
}
