package cz.brunty.railgen.plan;

import java.util.ArrayList;
import java.util.List;

/**
 * Gives a planned route its heights. The terrain under the route is smoothed and limited to a gentle grade, then
 * turned into flat stretches and ramps that Create accepts. Curves stay flat; only straight runs climb.
 */
public final class ProfileBuilder {

	/** Height of the track above a water surface. */
	static final int WATER_CLEARANCE = 2;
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
		double[] desired = clampGrade(smooth, arc, grade, startY, endY);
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
				int rise = lastRun ? closingRise(desired, k, b, dir, cur, endY) : followingRise(desired, k, b, dir, cur);
				if (rise != 0) {
					int len = Layout.rampLength(Math.abs(rise));
					cur += rise;
					k += len;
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

	/** Rise of a ramp starting at node {@code k} that follows the desired heights, or 0 to stay flat. */
	private static int followingRise(double[] desired, int k, int runEnd, Dir dir, int cur) {
		for (int a = Layout.maxRise(dir); a >= 1; a--) {
			int len = Layout.rampLength(a);
			if (k + len > runEnd)
				continue;
			double want = desired[k + len] - cur;
			if (want >= a - 0.5)
				return a;
			if (-want >= a - 0.5)
				return -a;
		}
		return 0;
	}

	/** Like {@link #followingRise} on the final run, but only towards the end height and early enough to reach it. */
	private static int closingRise(double[] desired, int k, int runEnd, Dir dir, int cur, int endY) {
		int need = endY - cur;
		if (need == 0)
			return 0;
		int max = Math.min(Math.abs(need), Layout.maxRise(dir));
		if (Math.abs(need) >= capacity(runEnd - k, dir)) {
			int a = max;
			while (a > 0 && k + Layout.rampLength(a) > runEnd)
				a--;
			return Integer.signum(need) * a;
		}
		int follow = followingRise(desired, k, runEnd, dir, cur);
		if (Integer.signum(follow) != Integer.signum(need))
			return 0;
		return Integer.signum(need) * Math.min(Math.abs(follow), max);
	}

	private static Layout.Block block(Cursor c, int y) {
		return new Layout.Block(c.x(), y, c.z(), c.dir());
	}
}
