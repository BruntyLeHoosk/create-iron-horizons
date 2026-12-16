package cz.brunty.railgen.plan;

import java.util.Arrays;
import java.util.List;

/**
 * The heights a route should run at: the cheapest line through its long section. The line is straight between
 * stations a few blocks apart and may bend at them; it is found as the shortest path over the stations, the height at
 * each and the grade the line arrives with. What a line costs is what makes it look built with care: little
 * earth moved, few climbs, even grades, and bridges and tunnels only where they are worth their ends. Curves and runs
 * too short for a ramp stay level, and nowhere is the line steeper than the track can follow.
 */
final class GradeLine {

	/** Stations stand this far apart along a straight. */
	static final double STATION_SPACING = 17;
	/**
	 * Stations of a line that has to climb as steeply as the track can stand this far apart: over 25 blocks either
	 * grade rises by whole height steps, where a shorter piece would have to leave a part of a step unused.
	 */
	static final double STEEP_SPACING = 25;
	/** Heights are planned in steps of this. */
	static final double HEIGHT_STEP = 0.5;
	/** The smallest change of grade: one step of height more or less from one station to the next. */
	static final double GRADE_STEP = HEIGHT_STEP / STATION_SPACING;
	/** The line never runs deeper under the lowest ground of a route than this, nor higher above the highest. */
	static final int MARGIN = 12;

	/** Cost of a block of climb or descent. */
	static final double CLIMB = 3;
	/** Cost of bending the line by one {@link #GRADE_STEP}. */
	static final double BEND = 3;
	/** Cost of a block of track on an embankment, by its height and the square of it: the fill grows with both. */
	static final double FILL = 0.1;
	static final double FILL_SQUARE = 0.03;
	/** Cost of a block of track in a cutting, by its depth and the square of it. */
	static final double CUT = 0.15;
	static final double CUT_SQUARE = 0.04;
	/** Cost of a block of bridge, and what each block of its height adds. */
	static final double BRIDGE = 1.7;
	static final double BRIDGE_HEIGHT = 0.03;
	/** Cost of a block of tunnel. */
	static final double TUNNEL = 1.6;
	/** Cost of each end of a bridge and of each mouth of a tunnel: short ones are not worth it. */
	static final double ABUTMENT = 4;
	static final double PORTAL = 8;
	/** Cost of a block of track for each block it runs below the deck height of the water under it. */
	static final double UNDER_DECK = 3;
	/** The same for each block it runs lower than a low bridge would: there the water would be in the way. */
	static final double IN_WATER = 30;

	/** How a block of track is carried: on the ground, over a bridge or under the ground. */
	static final int GROUND = 0;
	static final int OVER = 1;
	static final int UNDER = 2;

	private final LongSection section;
	/** The point of the section at each station. */
	private final int[] point;

	private GradeLine(LongSection section, int[] point) {
		this.section = section;
		this.point = point;
	}

	/**
	 * The planned height at every node of a route from {@code startY} to {@code endY}, or null if the grade limit
	 * cannot join the two.
	 *
	 * @param planar  how each node joins the next: neighbouring blocks or a curve
	 * @param arc     arc length of each node
	 * @param grade   the steepest the track can climb from each node to the next
	 * @param spacing how far apart stations stand along a straight
	 */
	static double[] plan(LongSection section, List<Layout.Link> planar, double[] arc, double[] grade, double spacing,
		int startY, int endY, Terrain terrain) {
		int n = arc.length;
		int[] station = new int[n];
		// the ends of a straight and of a curve lie at whole heights, as the blocks of the track there will
		boolean[] whole = new boolean[n];
		whole[0] = true;
		int stations = 1;
		for (int i = 0; i < n - 1;) {
			int b = i + 1;
			if (planar.get(i) == Layout.Link.ADJ) {
				// a straight is cut where it begins and ends to climb
				while (b < n - 1 && planar.get(b) == Layout.Link.ADJ && grade[b] == grade[i])
					b++;
				// what can climb is cut into pieces; one too short for a ramp joins the piece before it
				int piece = (int) Math.round(spacing / (arc[i + 1] - arc[i]));
				for (int s = i + piece; grade[i] > 0 && b - s >= Layout.rampLength(1); s += piece)
					station[stations++] = s;
			}
			whole[stations] = true;
			station[stations++] = b;
			i = b;
		}
		int last = stations - 1;
		if (last == 0)
			return startY == endY ? new double[] { startY } : null;

		// how far the height can change over each piece, in height steps, and from either end up to each station
		double[] length = new double[last];
		int[] reach = new int[last];
		int[] fromStart = new int[stations];
		int widest = 0;
		for (int k = 0; k < last; k++) {
			length[k] = arc[station[k + 1]] - arc[station[k]];
			reach[k] = (int) Math.floor(grade[station[k]] * length[k] / HEIGHT_STEP + 1e-9);
			fromStart[k + 1] = fromStart[k] + reach[k];
			widest = Math.max(widest, reach[k]);
		}
		double lowest = Double.MAX_VALUE;
		double highest = -Double.MAX_VALUE;
		for (int p = 0; p < section.arc.length; p++) {
			lowest = Math.min(lowest, section.surface[p]);
			highest = Math.max(highest, Math.max(section.surface[p], section.deck[p]));
		}
		int start = (int) Math.round(startY / HEIGHT_STEP);
		int end = (int) Math.round(endY / HEIGHT_STEP);
		int floor = (int) Math.ceil(Math.max(terrain.minY() + 8, Math.min(Math.min(startY, endY), lowest - MARGIN))
			/ HEIGHT_STEP);
		int ceiling = (int) Math.floor(Math.min(terrain.maxY() - 24, Math.max(Math.max(startY, endY), highest + MARGIN))
			/ HEIGHT_STEP);
		int[] lo = new int[stations];
		int[] hi = new int[stations];
		for (int k = last, toEnd = 0; k >= 0; k--) {
			lo[k] = Math.max(floor, Math.max(start - fromStart[k], end - toEnd));
			hi[k] = Math.min(ceiling, Math.min(start + fromStart[k], end + toEnd));
			if (lo[k] > hi[k])
				return null;
			if (k > 0)
				toEnd += reach[k - 1];
		}

		// cost[k]: the cheapest line to station k for each height there and each change of height over the piece
		// before it; from[k]: the change of height over the piece before that one on this line
		GradeLine line = new GradeLine(section, Arrays.stream(station, 0, stations).map(i -> section.pointOf[i])
			.toArray());
		int grades = 2 * widest + 1;
		double[][] cost = new double[stations][];
		byte[][] from = new byte[stations][];
		for (int k = 0; k < stations; k++) {
			cost[k] = new double[(hi[k] - lo[k] + 1) * grades];
			from[k] = new byte[cost[k].length];
			Arrays.fill(cost[k], Double.MAX_VALUE);
		}
		cost[0][(start - lo[0]) * grades + widest] = 0;
		for (int k = 0; k < last; k++) {
			double before = k == 0 ? 1 : length[k - 1];
			for (int h = lo[k]; h <= hi[k]; h++) {
				int here = (h - lo[k]) * grades;
				boolean reached = false;
				for (int g = 0; g < grades && !reached; g++)
					reached = cost[k][here + g] < Double.MAX_VALUE;
				if (!reached)
					continue;
				for (int rise = -reach[k]; rise <= reach[k]; rise++) {
					int next = h + rise;
					if (next < lo[k + 1] || next > hi[k + 1] || whole[k + 1] && next * HEIGHT_STEP != Math.rint(next
						* HEIGHT_STEP))
						continue;
					double works = line.works(k, h * HEIGHT_STEP, next * HEIGHT_STEP);
					double slope = rise * HEIGHT_STEP / length[k];
					int there = (next - lo[k + 1]) * grades + rise + widest;
					for (int g = 0; g < grades; g++) {
						double so = cost[k][here + g];
						if (so == Double.MAX_VALUE)
							continue;
						double total = so + works + BEND * Math.abs(slope - (g - widest) * HEIGHT_STEP / before)
							/ GRADE_STEP;
						if (total < cost[k + 1][there]) {
							cost[k + 1][there] = total;
							from[k + 1][there] = (byte) g;
						}
					}
				}
			}
		}

		// the line arrives level, as it left
		int arrive = -1;
		double best = Double.MAX_VALUE;
		for (int g = 0; g < grades; g++) {
			double so = cost[last][(end - lo[last]) * grades + g];
			if (so == Double.MAX_VALUE)
				continue;
			double total = so + BEND * Math.abs((g - widest) * HEIGHT_STEP / length[last - 1]) / GRADE_STEP;
			if (total < best) {
				best = total;
				arrive = g;
			}
		}
		if (arrive < 0)
			return null;
		double[] height = new double[stations];
		for (int k = last, h = end, g = arrive; k >= 0; k--) {
			height[k] = h * HEIGHT_STEP;
			int earlier = from[k][(h - lo[k]) * grades + g];
			h -= g - widest;
			g = earlier;
		}
		double[] desired = new double[n];
		for (int k = 0; k < last; k++)
			for (int i = station[k]; i <= station[k + 1]; i++)
				desired[i] = height[k] + (height[k + 1] - height[k]) * (arc[i] - arc[station[k]]) / length[k];
		return desired;
	}

	/** What the line from height {@code from} at station {@code k} to height {@code to} at the next one costs. */
	private double works(int k, double from, double to) {
		int first = point[k];
		int last = point[k + 1];
		double start = section.arc[first];
		double length = section.arc[last] - start;
		int was = kind(from, section.surface[first], section.depth[first]);
		double cost = CLIMB * Math.abs(to - from);
		for (int p = first + 1; p <= last; p++) {
			double y = from + (to - from) * (section.arc[p] - start) / length;
			int now = kind(y, section.surface[p], section.depth[p]);
			double block = block(now, y - section.surface[p]);
			if (y < section.deck[p]) {
				double low = section.surface[p] + LongSection.WATER_CLEARANCE;
				block += UNDER_DECK * (section.deck[p] - y) + IN_WATER * Math.max(0, low - y);
			}
			cost += block * (section.arc[p] - section.arc[p - 1]);
			if (now != was) {
				cost += end(was) + end(now);
				was = now;
			}
		}
		return cost;
	}

	/** What a block of track costs that is carried as {@code kind} says and runs {@code above} the surface. */
	static double block(int kind, double above) {
		if (kind == UNDER)
			return TUNNEL;
		if (kind == OVER)
			return BRIDGE + BRIDGE_HEIGHT * Math.max(0, above);
		return above >= 0 ? (FILL + FILL_SQUARE * above) * above : (CUT - CUT_SQUARE * above) * -above;
	}

	/** What it costs to end a bridge or a tunnel. */
	static double end(int kind) {
		return kind == OVER ? ABUTMENT : kind == UNDER ? PORTAL : 0;
	}

	/** How track at {@code y} is carried over a surface with water of a depth, by the rules the runs start from. */
	static int kind(double y, double surface, int depth) {
		return Earthworks.tunnel(y, surface) ? UNDER : Earthworks.bridge(y, surface, depth) ? OVER : GROUND;
	}
}
