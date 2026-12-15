package cz.brunty.railgen.plan;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Gives a planned route its heights. The terrain under the route is smoothed and limited to a gentle grade, then
 * turned into flat stretches and ramps that Create accepts. A climb is a chain of long ramps joined end to end, which
 * the world side tilts into one smooth slope the way Create smooths a slope a player builds. Curves stay flat; only
 * straight runs climb.
 */
public final class ProfileBuilder {

	/** Height of the track above a water surface where the water is narrow. */
	static final int WATER_CLEARANCE = 2;
	/** Height of the track above wide water: the deck stands well clear of it, as on a real bridge. */
	static final int HIGH_BRIDGE_CLEARANCE = 8;
	/** Water up to this many blocks across keeps the low clearance; beyond it the deck rises a block per 8 blocks. */
	static final double NARROW_WATER = 16;
	/** How much worse a ramp may follow the desired heights per block it is longer: long ramps mean fewer joints. */
	static final double LONG_RAMP_BONUS = 0.005;
	static final double SMOOTH_RADIUS = 16;
	/** Below the gentlest ramp Create allows (1 in 6), so the discrete track can always keep up. */
	static final double MAX_GRADE = 0.12;
	/** Terrain is sampled this far apart along the route and interpolated in between. */
	static final double SAMPLE_SPACING = 8;

	private ProfileBuilder() {}

	/** The finished layout, or the reason why the heights at both ends cannot be joined. */
	public record Result(Layout layout, String failure, int waterBlocks) {}

	public static Result build(Cursor start, List<Move> moves, int startY, int endY, TerrainCache terrain) {
		List<Cursor> nodes = new ArrayList<>();
		List<Layout.Link> planar = new ArrayList<>();
		nodes.add(start);
		Cursor c = start;
		for (Move m : moves) {
			if (m instanceof Move.Straight s) {
				for (int i = 0; i < s.steps(); i++) {
					c = c.advance(new Move.Straight(1));
					nodes.add(c);
					planar.add(Layout.Link.ADJ);
				}
			} else {
				Cursor next = c.advance(m);
				nodes.add(next);
				planar.add(Layout.Link.TURN);
				c = next;
			}
		}

		int n = nodes.size();
		double[] arc = new double[n];
		for (int i = 1; i < n; i++) {
			Cursor prev = nodes.get(i - 1);
			Move step = planar.get(i - 1) == Layout.Link.ADJ ? new Move.Straight(1)
				: new Move.Turn(prev.dir().stepsTo(nodes.get(i).dir()), radiusOf(prev, nodes.get(i)));
			arc[i] = arc[i - 1] + Geometry.length(prev, step);
		}

		Terrain t = terrain.terrain();
		double[] raw = new double[n];
		int[] surface = new int[n];
		int[] depth = new int[n];
		int waterBlocks = 0;
		int previous = -1;
		double nextSample = 0;
		for (int i = 0; i < n; i++) {
			if (arc[i] < nextSample && i != n - 1)
				continue;
			int[] col = terrain.column(nodes.get(i).x(), nodes.get(i).z());
			boolean water = col[0] > col[1];
			double y = water ? col[0] + WATER_CLEARANCE : col[0];
			raw[i] = Math.max(t.minY() + 8, Math.min(t.maxY() - 24, y));
			surface[i] = col[0];
			depth[i] = col[0] - col[1];
			if (water && previous >= 0)
				waterBlocks += (int) Math.round(arc[i] - arc[previous]);
			for (int k = previous + 1; k < i && previous >= 0; k++) {
				double f = (arc[k] - arc[previous]) / (arc[i] - arc[previous]);
				raw[k] = raw[previous] + (raw[i] - raw[previous]) * f;
				surface[k] = (int) Math.round(surface[previous] + (surface[i] - surface[previous]) * f);
				depth[k] = Math.max(depth[previous], depth[i]);
			}
			previous = i;
			nextSample = arc[i] + SAMPLE_SPACING;
		}

		// over wide water the deck rises higher, and nothing below may pull the track down to the water there
		double[] floor = new double[n];
		Arrays.fill(floor, Double.NEGATIVE_INFINITY);
		for (int s = 0; s < n; ) {
			if (depth[s] <= 0) {
				s++;
				continue;
			}
			int e = s;
			while (e + 1 < n && depth[e + 1] > 0)
				e++;
			// the water's own level: interpolation between samples gives the edges of the span the banks' height
			int level = Integer.MAX_VALUE;
			for (int k = s; k <= e; k++)
				level = Math.min(level, surface[k]);
			int deck = Math.max(t.minY() + 8, Math.min(t.maxY() - 24, level + bridgeClearance(arc[e] - arc[s])));
			for (int k = s; k <= e; k++) {
				floor[k] = deck;
				raw[k] = Math.max(raw[k], deck);
			}
			s = e + 1;
		}

		double[] grade = new double[n - 1];
		for (int i = 0; i < n - 1; ) {
			if (planar.get(i) == Layout.Link.TURN) {
				grade[i++] = 0;
				continue;
			}
			int b = i;
			while (b < n - 1 && planar.get(b) == Layout.Link.ADJ)
				b++;
			// curves stay flat and runs too short for a ramp cannot climb either
			double g = b - i >= Layout.rampLength(1) ? MAX_GRADE : 0;
			for (int k = i; k < b; k++)
				grade[k] = g;
			i = b;
		}

		double[] smooth = smooth(raw, arc, SMOOTH_RADIUS);
		double[] desired = clampGrade(lift(smooth, floor, arc, grade), arc, grade, startY, endY);
		if (Math.abs(desired[0] - startY) > 0.5)
			return new Result(null, "grade limit cannot reach " + endY + " from " + startY + " over " + Math.round(arc[n - 1])
				+ " blocks", waterBlocks);
		return discretize(nodes, planar, desired, startY, endY, waterBlocks, surface, depth);
	}

	static Move.Radius radiusOf(Cursor from, Cursor to) {
		int side = from.dir().stepsTo(to.dir());
		for (Move.Radius r : Move.Radius.values()) {
			int[] off = Geometry.turnOffset(from.dir(), side, r);
			if (from.x() + off[0] == to.x() && from.z() + off[1] == to.z())
				return r;
		}
		throw new IllegalStateException("no radius joins " + from + " and " + to);
	}

	static double[] smooth(double[] raw, double[] arc, double radius) {
		int n = raw.length;
		double[] out = new double[n];
		int lo = 0;
		int hi = 0;
		double sum = 0;
		int count = 0;
		for (int i = 0; i < n; i++) {
			while (hi < n && arc[hi] <= arc[i] + radius) {
				sum += raw[hi++];
				count++;
			}
			while (arc[lo] < arc[i] - radius) {
				sum -= raw[lo++];
				count--;
			}
			out[i] = sum / count;
		}
		return out;
	}

	/** Track height above water {@code span} blocks across: low over brooks, a proper bridge over rivers and lakes. */
	static int bridgeClearance(double span) {
		double extra = Math.floor((span - NARROW_WATER) / 8);
		return (int) Math.max(WATER_CLEARANCE, Math.min(HIGH_BRIDGE_CLEARANCE, WATER_CLEARANCE + extra));
	}

	/**
	 * Raises {@code values} to at least {@code floor}, and the approaches to it as far as the grade limit needs, so the
	 * track climbs to a bridge in time instead of being smoothed down to the water.
	 */
	static double[] lift(double[] values, double[] floor, double[] arc, double[] grade) {
		int n = values.length;
		double[] envelope = floor.clone();
		for (int i = 1; i < n; i++)
			envelope[i] = Math.max(envelope[i], envelope[i - 1] - grade[i - 1] * (arc[i] - arc[i - 1]));
		for (int i = n - 2; i >= 0; i--)
			envelope[i] = Math.max(envelope[i], envelope[i + 1] - grade[i] * (arc[i + 1] - arc[i]));
		double[] out = new double[n];
		for (int i = 0; i < n; i++)
			out[i] = Math.max(values[i], envelope[i]);
		return out;
	}

	/** Limits the grade both ways so that each end can reach the other from its fixed height. */
	static double[] clampGrade(double[] values, double[] arc, double[] grade, int startY, int endY) {
		int n = values.length;
		double[] y = values.clone();
		y[0] = startY;
		for (int i = 1; i < n; i++) {
			double d = grade[i - 1] * (arc[i] - arc[i - 1]);
			y[i] = Math.max(y[i - 1] - d, Math.min(y[i - 1] + d, y[i]));
		}
		y[n - 1] = endY;
		for (int i = n - 2; i >= 0; i--) {
			double d = grade[i] * (arc[i + 1] - arc[i]);
			y[i] = Math.max(y[i + 1] - d, Math.min(y[i + 1] + d, y[i]));
		}
		return y;
	}

	/** Largest total height change chained ramps can make within {@code steps} blocks. */
	static int capacity(int steps, Dir dir) {
		int total = 0;
		int left = steps;
		while (left >= Layout.rampLength(1)) {
			int rise = Math.min(Layout.maxRise(dir), Math.max(1, left / 5));
			while (rise > 1 && Layout.rampLength(rise) > left)
				rise--;
			total += rise;
			left -= Layout.rampLength(rise);
		}
		return total;
	}

	private static Result discretize(List<Cursor> nodes, List<Layout.Link> planar, double[] desired, int startY,
		int endY, int waterBlocks, int[] surface, int[] depth) {
		List<Integer> kept = new ArrayList<>();
		kept.add(0);
		int m = nodes.size() - 1;
		List<Layout.Block> blocks = new ArrayList<>();
		List<Layout.Link> links = new ArrayList<>();
		int cur = startY;
		blocks.add(block(nodes.get(0), cur));

		int i = 0;
		while (i < m) {
			if (planar.get(i) == Layout.Link.TURN) {
				blocks.add(block(nodes.get(i + 1), cur));
				kept.add(i + 1);
				links.add(Layout.Link.TURN);
				i++;
				continue;
			}
			int b = i;
			while (b < m && planar.get(b) == Layout.Link.ADJ)
				b++;
			boolean lastRun = b == m;
			Dir dir = nodes.get(i).dir();
			if (dir != nodes.get(i + 1).dir())
				throw new IllegalStateException("straight run changes heading at " + nodes.get(i));
			int k = i;
			while (k < b) {
				int[] ramp = followingRamp(desired, k, b, dir, cur, lastRun, endY);
				// on the final run, stay level only while the end height can still be reached
				if (ramp == null && lastRun && Math.abs(endY - cur) > capacity(b - k - 1, dir))
					ramp = closingRamp(k, b, dir, cur, endY);
				if (ramp != null) {
					cur += ramp[1];
					k += ramp[0];
					blocks.add(block(nodes.get(k), cur));
					kept.add(k);
					links.add(Layout.Link.RAMP);
				} else {
					k++;
					blocks.add(block(nodes.get(k), cur));
					kept.add(k);
					links.add(Layout.Link.ADJ);
				}
			}
			i = b;
		}
		if (cur != endY) {
			int lastRun = 0;
			for (int j = planar.size() - 1; j >= 0 && planar.get(j) == Layout.Link.ADJ; j--)
				lastRun++;
			return new Result(null, "track ends at " + cur + " instead of " + endY + "; final straight is " + lastRun
				+ " blocks, desired height there " + Math.round(desired[m - lastRun]), waterBlocks);
		}
		int[] ground = new int[kept.size()];
		int[] water = new int[kept.size()];
		for (int j = 0; j < kept.size(); j++) {
			ground[j] = surface[kept.get(j)];
			water[j] = depth[kept.get(j)];
		}
		return new Result(new Layout(blocks, links, ground, water), null, waterBlocks);
	}

	/**
	 * The ramp from node {@code k} that best follows the desired heights, as {length, rise}, or null to stay level for
	 * a block. Every ramp ends where the desired height reaches a whole block, and longer ramps are preferred, so a
	 * steady climb becomes a chain of ramps joined end to end; where none does, see {@link #catchUpRamp}. On the final
	 * run a ramp must leave the end height reachable.
	 */
	private static int[] followingRamp(double[] desired, int k, int runEnd, Dir dir, int cur, boolean closing,
		int endY) {
		int[] best = null;
		double bestScore = Double.MAX_VALUE;
		int longest = Math.min(Layout.maxRampSteps(dir), runEnd - k);
		for (int len = Layout.rampLength(1); len <= longest; len++) {
			double want = desired[k + len] - cur;
			int rise = (int) Math.max(-Layout.maxRise(dir), Math.min(Layout.maxRise(dir), Math.round(want)));
			if (rise == 0 || Layout.rampLength(Math.abs(rise)) > len || Math.abs(want - rise) > 0.5)
				continue;
			if (closing && Math.abs(endY - cur - rise) > capacity(runEnd - k - len, dir))
				continue;
			double deviation = 0;
			for (int j = 1; j <= len; j++)
				deviation = Math.max(deviation, Math.abs(cur + rise * (double) j / len - desired[k + j]));
			double score = deviation - LONG_RAMP_BONUS * len;
			if (score < bestScore) {
				bestScore = score;
				best = new int[] { len, rise };
			}
		}
		return best != null ? best : catchUpRamp(desired, k, longest, runEnd, dir, cur, closing, endY);
	}

	/**
	 * The steepest ramp towards desired heights that the track has fallen so far behind that no ramp ends on them
	 * any more, or null if it has not. Without it the track would stay level from there on and fall further behind
	 * with every block: on a diagonal the desired heights can climb faster than ramps do.
	 */
	private static int[] catchUpRamp(double[] desired, int k, int longest, int runEnd, Dir dir, int cur, boolean closing,
		int endY) {
		int[] best = null;
		double steepest = 0;
		for (int len = Layout.rampLength(1); len <= longest; len++) {
			int rise = Layout.maxRise(dir);
			while (Layout.rampLength(rise) > len)
				rise--;
			double want = desired[k + len] - cur;
			if (Math.abs(want) < rise + 0.5)
				continue;
			if (want < 0)
				rise = -rise;
			if (closing && Math.abs(endY - cur - rise) > capacity(runEnd - k - len, dir))
				continue;
			double grade = Math.abs(rise) / (double) len;
			if (grade > steepest) {
				steepest = grade;
				best = new int[] { len, rise };
			}
		}
		return best;
	}

	/** The steepest ramp towards the end height that fits the rest of the final run, or null if none does. */
	private static int[] closingRamp(int k, int runEnd, Dir dir, int cur, int endY) {
		int need = endY - cur;
		int a = Math.min(Math.abs(need), Layout.maxRise(dir));
		while (a > 0 && Layout.rampLength(a) > runEnd - k)
			a--;
		return a == 0 ? null : new int[] { Layout.rampLength(a), Integer.signum(need) * a };
	}

	private static Layout.Block block(Cursor c, int y) {
		return new Layout.Block(c.x(), y, c.z(), c.dir());
	}
}
