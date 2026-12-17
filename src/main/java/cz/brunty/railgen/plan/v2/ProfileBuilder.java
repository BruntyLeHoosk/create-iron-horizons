package cz.brunty.railgen.plan.v2;

import java.util.ArrayList;
import java.util.List;

import cz.brunty.railgen.plan.Cursor;
import cz.brunty.railgen.plan.Dir;
import cz.brunty.railgen.plan.Geometry;
import cz.brunty.railgen.plan.Layout;
import cz.brunty.railgen.plan.Move;
import cz.brunty.railgen.plan.TerrainCache;

/**
 * Gives a planned route its heights. The terrain under the route is sampled into a {@link LongSection}, the cheapest
 * line through it within a gentle grade is planned as a {@link GradeLine}, and that line is turned into flat stretches
 * and ramps that Create accepts. A climb is a chain of long ramps joined end to end, which the world side tilts into
 * one smooth slope the way Create smooths a slope a player builds. Curves stay flat; only straight runs climb.
 */
final class ProfileBuilder {

	/** How much worse a ramp may follow the desired heights per block it is longer: long ramps mean fewer joints. */
	static final double LONG_RAMP_BONUS = 0.005;
	/** Below the gentlest ramp Create allows (1 in 6), so the discrete track can always keep up. */
	static final double MAX_GRADE = 0.12;
	/** Steeper, but still gentler than the ramps Create allows along an axis (1 in 6 and steeper). */
	static final double STEEP_GRADE = 0.16;
	/**
	 * Blocks of level track at each end, next to a station: more than the station's loading gauge reaches past its own
	 * track, which a ramp starting where the two meet would leave cut a block too low.
	 */
	static final int LEVEL_END = 4;

	private ProfileBuilder() {}

	/** The finished layout, or the reason why the heights at both ends cannot be joined. */
	record Result(Layout layout, String failure, int waterBlocks) {}

	static Result build(Cursor start, List<Move> moves, int startY, int endY, TerrainCache terrain) {
		List<Cursor> nodes = new ArrayList<>();
		List<Layout.Link> planar = new ArrayList<>();
		List<Move> steps = new ArrayList<>();
		nodes.add(start);
		Cursor c = start;
		for (Move m : moves) {
			if (m instanceof Move.Straight s) {
				for (int i = 0; i < s.steps(); i++) {
					steps.add(new Move.Straight(1));
					c = c.advance(steps.getLast());
					nodes.add(c);
					planar.add(Layout.Link.ADJ);
				}
			} else {
				steps.add(m);
				c = c.advance(m);
				nodes.add(c);
				planar.add(Layout.Link.TURN);
			}
		}

		int n = nodes.size();
		double[] arc = new double[n];
		for (int i = 1; i < n; i++)
			arc[i] = arc[i - 1] + Geometry.length(nodes.get(i - 1), steps.get(i - 1));
		LongSection section = new LongSection(nodes, steps, arc, terrain);

		double[] grade = grades(nodes, planar, false);
		double[] line = GradeLine.plan(section, planar, arc, grade, startY, endY, terrain.terrain());
		if (line == null) {
			grade = grades(nodes, planar, true);
			line = GradeLine.plan(section, planar, arc, grade, startY, endY, terrain.terrain());
		}
		if (line == null)
			return new Result(null, "grade limit cannot reach " + endY + " from " + startY + " over " + Math.round(arc[n - 1])
				+ " blocks", section.waterBlocks);
		double[] desired = clampGrade(line, arc, grade, startY, endY);
		return discretize(nodes, planar, desired, startY, endY, section);
	}

	/**
	 * The steepest the track may climb from each node to the next. Curves stay flat and straights too short for a ramp
	 * cannot climb either; the others climb at most {@link #MAX_GRADE}, or where that cannot join the two ends, those
	 * along an axis {@link #STEEP_GRADE}.
	 */
	private static double[] grades(List<Cursor> nodes, List<Layout.Link> planar, boolean steep) {
		int n = nodes.size();
		double[] grade = new double[n - 1];
		for (int i = 0; i < n - 1; ) {
			if (planar.get(i) == Layout.Link.TURN) {
				grade[i++] = 0;
				continue;
			}
			int b = i;
			while (b < n - 1 && planar.get(b) == Layout.Link.ADJ)
				b++;
			double g = b - i < Layout.rampLength(1) ? 0
				: steep && !nodes.get(i).dir().diagonal() ? STEEP_GRADE : MAX_GRADE;
			for (int k = i; k < b; k++)
				grade[k] = g;
			i = b;
		}
		return grade;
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
		int endY, LongSection section) {
		int m = nodes.size() - 1;
		List<Layout.Block> blocks = new ArrayList<>();
		List<Layout.Link> links = new ArrayList<>();
		int cur = startY;
		blocks.add(block(nodes.get(0), cur));

		int i = 0;
		while (i < m) {
			if (planar.get(i) == Layout.Link.TURN) {
				blocks.add(block(nodes.get(i + 1), cur));
				links.add(Layout.Link.TURN);
				i++;
				continue;
			}
			int b = i;
			while (b < m && planar.get(b) == Layout.Link.ADJ)
				b++;
			boolean lastRun = b == m;
			int runEnd = lastRun ? b - LEVEL_END : b;
			Dir dir = nodes.get(i).dir();
			if (dir != nodes.get(i + 1).dir())
				throw new IllegalStateException("straight run changes heading at " + nodes.get(i));
			int k = i;
			while (k < b) {
				int[] ramp = null;
				if (k >= LEVEL_END && k < runEnd) {
					ramp = followingRamp(desired, k, runEnd, dir, cur, lastRun, endY);
					// on the final run, stay level only while the end height can still be reached
					if (ramp == null && lastRun && Math.abs(endY - cur) > capacity(runEnd - k - 1, dir))
						ramp = closingRamp(k, runEnd, dir, cur, endY);
				}
				if (ramp != null) {
					cur += ramp[1];
					k += ramp[0];
					blocks.add(block(nodes.get(k), cur));
					links.add(Layout.Link.RAMP);
				} else {
					k++;
					blocks.add(block(nodes.get(k), cur));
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
				+ " blocks, desired height there " + Math.round(desired[m - lastRun]), section.waterBlocks);
		}
		return new Result(new Layout(blocks, links, section.ground), null, section.waterBlocks);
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
