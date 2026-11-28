package cz.brunty.railgen.plan;

/** Terrain heights as the world generator will produce them, before features and carvers. Must be thread safe. */
public interface Terrain {

	/** Y of the first air block above the ground or above sea-level water. */
	int surface(int x, int z);

	/** Y of the first non-solid block above the ground, ignoring water. Equals {@link #surface} on dry land. */
	int floor(int x, int z);

	int seaLevel();

	int minY();

	int maxY();
}
