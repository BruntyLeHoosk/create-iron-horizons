package cz.brunty.railgen.plan;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Chooses where in its cell a station stands: on ground that is dry and level under the whole footprint, with as
 * little as can be standing high over the platforms. Where a cell has no such ground, water may lie under the
 * outermost row of nodes on either side of the main line, beyond the lot and the platforms: the station then stands
 * on a shore. A cell without either gets no station.
 *
 * <p>Nearly every height it looks at is a node of the planner's lattice, which the searches of the station's routes
 * go on to use. Every place on the lattice is first judged by the few nodes of a coarser grid under its footprint;
 * the most promising are then measured on every node, and the best is checked for water between the nodes: for a
 * pond half way between them, and for a river where it would have to cross the outline of the footprint. Only a
 * cell where a river runs through every place gets its station over one, and only a cell with no other place at all
 * gets it where a village will stand: a station keeps clear of villages, with the first blocks of its lines where
 * the cell has room for that.
 */
final class HubSiting {

	/** The grid of the first look; the lattice's step must divide it. */
	static final int COARSE = 64;
	/** Places measured in full before the best of them is taken. */
	static final int FINE_TRIES = 2;
	static final double MAX_ROUGHNESS = 24;
	/**
	 * Ground this far off the platform's height is free; what is beyond is weighed against roughness, a cutting more
	 * than a fill: a station in a pit is the worse sight.
	 */
	static final int FREE_EARTHWORK = 6;
	static final double CUT_WEIGHT = 1.0;
	static final double FILL_WEIGHT = 0.25;
	/** Blocks between the columns looked at along the outline of a place: no river is much narrower. */
	static final int OUTLINE_SPACING = 8;

	private HubSiting() {}

	/**
	 * What the nodes looked at under a footprint are like; {@code wetEdge} of the wet ones are on its outermost rows
	 * across the main line.
	 */
	private record Ground(int x, int z, int nodes, int wet, int wetEdge, double roughness, int height, int above,
		int below) {

		/** Lower is better. */
		double score() {
			return roughness + CUT_WEIGHT * Math.max(0, above - FREE_EARTHWORK) + FILL_WEIGHT * Math.max(0, below
				- FREE_EARTHWORK);
		}

		/** Whether no node is wet, or on a shore none but those of the outermost rows. */
		boolean dry(boolean shore) {
			return wet == (shore ? wetEdge : 0);
		}

		boolean usable(int seaLevel, boolean shore) {
			return dry(shore) && roughness <= MAX_ROUGHNESS && height > seaLevel;
		}
	}

	/**
	 * The centre {x, y, z} of a station of {@code kind} within {@code range} blocks east and south of (minX, minZ),
	 * which must be a node of the coarse grid, or null if no ground there can carry one.
	 */
	static int[] site(int minX, int minZ, int range, Hub.Kind kind, TerrainCache cache, int step) {
		return site(minX, minZ, range, kind, cache, step, true);
	}

	/**
	 * As {@link #site(int, int, int, Hub.Kind, TerrainCache, int)}; {@code anywhere} tells whether a cell with no
	 * better place gets its station over a river or where a village will stand.
	 */
	static int[] site(int minX, int minZ, int range, Hub.Kind kind, TerrainCache cache, int step, boolean anywhere) {
		// the lines leave a station straight ahead: their approaches keep clear of a village too where they can
		int reachX = kind.halfX() + NetworkPlan.APPROACH;
		int reachZ = kind.halfZ() + NetworkPlan.APPROACH;
		Villages villages = new Villages(cache.terrain(), minX - reachX, minZ - reachZ, minX + range + reachX, minZ + range
			+ reachZ);
		// clear of the villages with its approaches, then with its footprint, then not at all
		for (int near = 0; near <= (villages.none() ? 0 : anywhere ? 2 : 1); near++)
			for (boolean river : anywhere ? new boolean[] { false, true } : new boolean[] { false })
				for (boolean shore : new boolean[] { false, true }) {
					int[] site = site(minX, minZ, range, kind, cache, step, shore, river, near == 2 ? null : villages,
						near == 0 ? reachX : kind.halfX(), near == 0 ? reachZ : kind.halfZ());
					if (site != null)
						return site;
				}
		return null;
	}

	/**
	 * @param shore   whether the station may stand on a shore
	 * @param river   whether a river may run through it
	 * @param clearOf the villages it keeps clear of, as far as {@code clearX} and {@code clearZ} from its middle, or
	 *                null if it may stand in one
	 */
	private static int[] site(int minX, int minZ, int range, Hub.Kind kind, TerrainCache cache, int step,
		boolean shore, boolean river, Villages clearOf, int clearX, int clearZ) {
		int seaLevel = cache.terrain().seaLevel();
		int reachX = kind.halfX() - kind.halfX() % step;
		int reachZ = kind.halfZ() - kind.halfZ() % step;
		List<Ground> places = new ArrayList<>();
		for (int x = minX; x <= minX + range; x += step)
			for (int z = minZ; z <= minZ + range; z += step) {
				if (clearOf != null && clearOf.reach(x, z, clearX, clearZ))
					continue;
				Ground rough = measure(cache, x, z, reachX, reachZ, step, COARSE);
				// the nodes that make a place wet are among those of its full measure
				if (rough.dry(shore))
					places.add(rough);
			}
		// the places the coarse grid shows most of come first: it tells little about the others
		places.sort(Comparator.<Ground>comparingInt(g -> -g.nodes).thenComparingDouble(Ground::score));

		List<Ground> dry = new ArrayList<>();
		for (int next = 0; next < places.size();) {
			dry.clear();
			for (; next < places.size() && dry.size() < FINE_TRIES; next++) {
				Ground fine = measure(cache, places.get(next).x, places.get(next).z, reachX, reachZ, step, step);
				if (fine.usable(seaLevel, shore))
					dry.add(fine);
			}
			dry.sort(Comparator.<Ground>comparingInt(g -> g.wet).thenComparingDouble(Ground::score));
			// on a shore the rows of nodes next to the outermost are the last that are known to be dry
			for (Ground site : dry)
				if (dryBetween(cache, site, kind, step) && (river || dryOutline(cache, site, kind, shore ? reachZ - step
					: kind.halfZ())))
					return new int[] { site.x, Math.min(cache.terrain().maxY() - 48, site.height), site.z };
		}
		return null;
	}

	/**
	 * The ground on the lattice's nodes up to (reachX, reachZ) from (x, z), of them those that are nodes of the grid
	 * of {@code spacing} too.
	 */
	private static Ground measure(TerrainCache cache, int x, int z, int reachX, int reachZ, int step, int spacing) {
		int[] heights = new int[(2 * reachX / step + 1) * (2 * reachZ / step + 1)];
		int n = 0;
		int wet = 0;
		int wetEdge = 0;
		double sum = 0;
		for (int nx = x - reachX; nx <= x + reachX; nx += step) {
			if (Math.floorMod(nx, spacing) != 0)
				continue;
			for (int nz = z - reachZ; nz <= z + reachZ; nz += step) {
				if (Math.floorMod(nz, spacing) != 0)
					continue;
				int[] column = cache.column(nx, nz);
				heights[n++] = column[0];
				sum += column[0];
				if (column[0] > column[1]) {
					wet++;
					if (Math.abs(nz - z) == reachZ)
						wetEdge++;
				}
			}
		}
		double mean = sum / n;
		double variance = 0;
		for (int i = 0; i < n; i++)
			variance += (heights[i] - mean) * (heights[i] - mean);
		Arrays.sort(heights, 0, n);
		int median = heights[n / 2];
		return new Ground(x, z, n, wet, wetEdge, Math.sqrt(variance / n), median, heights[n - 1] - median, median
			- heights[0]);
	}

	/**
	 * Whether the footprint is dry also half way between the lattice's nodes: a pond is smaller than the lattice and
	 * lies in it unseen.
	 */
	private static boolean dryBetween(TerrainCache cache, Ground site, Hub.Kind kind, int step) {
		int half = step / 2;
		for (int dx = half; dx <= kind.halfX(); dx += step)
			for (int dz = half; dz <= kind.halfZ(); dz += step)
				for (int sx = -1; sx <= 1; sx += 2)
					for (int sz = -1; sz <= 1; sz += 2)
						if (cache.water(site.x + sx * dx, site.z + sz * dz))
							return false;
		return true;
	}

	/**
	 * Whether no river runs through the station: it would have to cross the outline of the footprint, taken as far as
	 * {@code acrossZ} either side of the main line, which is looked at every few blocks.
	 */
	private static boolean dryOutline(TerrainCache cache, Ground site, Hub.Kind kind, int acrossZ) {
		for (int side = -1; side <= 1; side += 2) {
			for (int dx = -kind.halfX(); dx <= kind.halfX(); dx += OUTLINE_SPACING)
				if (cache.water(site.x + dx, site.z + side * acrossZ))
					return false;
			for (int dz = -acrossZ; dz <= acrossZ; dz += OUTLINE_SPACING)
				if (cache.water(site.x + side * kind.halfX(), site.z + dz))
					return false;
		}
		return true;
	}
}
