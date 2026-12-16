package cz.brunty.railgen.plan;

import java.util.List;

/**
 * Terrain heights as the world generator will produce them, before features and carvers, and the villages it will
 * build on them. Must be thread safe.
 */
public interface Terrain {

	/** Y of the first air block above the ground or above sea-level water. */
	int surface(int x, int z);

	/** Y of the first non-solid block above the ground, ignoring water. Equals {@link #surface} on dry land. */
	int floor(int x, int z);

	/**
	 * {surface, floor} of one column. Above sea level the surface is taken for the ground without looking for it;
	 * a terrain that finds both heights in one go overrides this.
	 */
	default int[] column(int x, int z) {
		int surface = surface(x, z);
		return new int[] { surface, surface > seaLevel() ? surface : floor(x, z) };
	}

	/**
	 * The centres {x, z} of the villages that will stand between (minX, minZ) and (maxX, maxZ), as far as they can be
	 * told before the world exists: none for a terrain that knows of none.
	 */
	default List<int[]> villages(int minX, int minZ, int maxX, int maxZ) {
		return List.of();
	}

	int seaLevel();

	int minY();

	int maxY();
}
