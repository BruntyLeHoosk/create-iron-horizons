package cz.brunty.railgen.plan;

/**
 * A released version of the planning rules, kept exactly as it was: where a cell's hub stands and how a route runs
 * between two hubs. Implementations are stateless and thread safe.
 */
public interface FrozenPlanner {

	/** The hub of cell (cx, cz), or null where the cell gets none. */
	Hub hub(long seed, int cx, int cz, TerrainCache terrain);

	/** The route from hub {@code a} in cell (cx, cz) to hub {@code b} in the next cell towards {@code dir}, E or S. */
	NetworkPlan.Attempt route(long seed, int cx, int cz, Dir dir, Hub a, Hub b, TerrainCache terrain);
}
