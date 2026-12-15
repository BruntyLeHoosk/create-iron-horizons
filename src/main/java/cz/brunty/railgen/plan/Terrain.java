package cz.brunty.railgen.plan;

/** Terrain heights as the world generator will produce them, before features and carvers. Must be thread safe. */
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

	int seaLevel();

	int minY();

	int maxY();
}
