package cz.brunty.railgen.plan.v2;

import java.util.Arrays;
import java.util.List;

import cz.brunty.railgen.plan.Cursor;
import cz.brunty.railgen.plan.Geometry;
import cz.brunty.railgen.plan.GroundLine;
import cz.brunty.railgen.plan.Move;
import cz.brunty.railgen.plan.Terrain;
import cz.brunty.railgen.plan.TerrainCache;

/**
 * The terrain under a route before it has heights: the generator's columns along the centre line, on the straights
 * and along the curves alike. A column is sampled every {@link #SAMPLE_SPACING} blocks; where two samples disagree
 * about water the bank between them is searched for, so the water ends within a block of where the section says.
 */
final class LongSection {

	/** Terrain is sampled this far apart along the route and interpolated in between. */
	static final double SAMPLE_SPACING = 8;
	/** Height of the track above a water surface where the water is narrow. */
	static final int WATER_CLEARANCE = 2;
	/** Height of the track above wide water: the deck stands well clear of it, as on a real bridge. */
	static final int HIGH_BRIDGE_CLEARANCE = 8;
	/** Water up to this many blocks across keeps the low clearance; beyond it the deck rises a block per 8 blocks. */
	static final double NARROW_WATER = 16;

	/** Arc length of every point of the section: each block of a straight, and a point a block along the curves. */
	final double[] arc;
	/** The point that is node {@code i} of the route. */
	final int[] pointOf;
	/** Surface under each point: the first air above the ground or above the water. */
	final double[] surface;
	/** Depth of the water under each point, 0 over land. */
	final int[] depth;
	/** The lowest the track may run over the water under each point; over land, no limit. */
	final double[] deck;
	final GroundLine ground;
	/** Blocks of the route that lie over water. */
	final int waterBlocks;

	/**
	 * @param nodes the route's blocks: every block of its straights and both ends of its curves
	 * @param steps the move from each node to the next
	 * @param at    arc length of each node
	 */
	LongSection(List<Cursor> nodes, List<Move> steps, double[] at, TerrainCache terrain) {
		int n = nodes.size();
		int capacity = n;
		for (int i = 1; i < n; i++)
			if (steps.get(i - 1) instanceof Move.Turn)
				capacity += (int) Math.ceil(at[i] - at[i - 1]);
		int[] x = new int[capacity];
		int[] z = new int[capacity];
		double[] arcs = new double[capacity];
		pointOf = new int[n];
		int[] count = { 0 };
		for (int i = 0; i < n; i++) {
			if (i > 0 && steps.get(i - 1) instanceof Move.Turn) {
				// the points along a curve but its last, which is the node the curve ends on
				double from = at[i - 1];
				double inside = at[i] - from - 0.25;
				Geometry.samples(nodes.get(i - 1), steps.get(i - 1), 1, (sx, sz, along) -> {
					if (along > inside)
						return;
					x[count[0]] = (int) Math.floor(sx);
					z[count[0]] = (int) Math.floor(sz);
					arcs[count[0]++] = from + along;
				});
			}
			pointOf[i] = count[0];
			x[count[0]] = nodes.get(i).x();
			z[count[0]] = nodes.get(i).z();
			arcs[count[0]++] = at[i];
		}
		int points = count[0];
		arc = Arrays.copyOf(arcs, points);

		int[][] column = new int[points][];
		int sampled = 0;
		int previous = -1;
		double next = 0;
		for (int p = 0; p < points; p++) {
			if (arc[p] < next && p != points - 1)
				continue;
			column[p] = terrain.column(x[p], z[p]);
			sampled++;
			// between a wet sample and a dry one, the bank is narrowed down to two neighbouring points
			int near = previous;
			int far = p;
			while (near >= 0 && wet(column[near]) != wet(column[far]) && far - near > 1) {
				int middle = (near + far) >>> 1;
				column[middle] = terrain.column(x[middle], z[middle]);
				sampled++;
				if (wet(column[middle]) == wet(column[near]))
					near = middle;
				else
					far = middle;
			}
			previous = p;
			next = arc[p] + SAMPLE_SPACING;
		}
		double[] sampleArc = new double[sampled];
		int[] sampleSurface = new int[sampled];
		int[] sampleDepth = new int[sampled];
		double water = 0;
		for (int p = 0, k = 0; p < points; p++) {
			if (column[p] == null)
				continue;
			sampleArc[k] = arc[p];
			sampleSurface[k] = column[p][0];
			sampleDepth[k] = column[p][0] - column[p][1];
			if (k > 0 && Math.max(sampleDepth[k - 1], sampleDepth[k]) > 0)
				water += sampleArc[k] - sampleArc[k - 1];
			k++;
		}
		ground = new GroundLine(sampleArc, sampleSurface, sampleDepth);
		waterBlocks = (int) Math.round(water);

		surface = new double[points];
		depth = new int[points];
		for (int p = 0; p < points; p++) {
			surface[p] = ground.surface(arc[p]);
			depth[p] = ground.water(arc[p]);
		}
		// over wide water the deck rises higher, and nothing may pull the track down to the water there
		Terrain t = terrain.terrain();
		deck = new double[points];
		Arrays.fill(deck, Double.NEGATIVE_INFINITY);
		for (int s = 0; s < points;) {
			if (depth[s] == 0) {
				s++;
				continue;
			}
			int e = s;
			while (e + 1 < points && depth[e + 1] > 0)
				e++;
			// the water's own level: towards the banks the surface between two samples rises to the land
			double level = surface[s];
			for (int p = s + 1; p <= e; p++)
				level = Math.min(level, surface[p]);
			double height = Math.max(t.minY() + 8, Math.min(t.maxY() - 24, level + bridgeClearance(arc[e] - arc[s])));
			Arrays.fill(deck, s, e + 1, height);
			s = e + 1;
		}
	}

	private static boolean wet(int[] column) {
		return column[0] > column[1];
	}

	/** Track height above water {@code span} blocks across: low over brooks, a proper bridge over rivers and lakes. */
	static int bridgeClearance(double span) {
		double extra = Math.floor((span - NARROW_WATER) / 8);
		return (int) Math.max(WATER_CLEARANCE, Math.min(HIGH_BRIDGE_CLEARANCE, WATER_CLEARANCE + extra));
	}
}
