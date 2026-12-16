package cz.brunty.railgen.plan;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Gives a planned route its heights. The terrain under the route is sampled into a {@link LongSection}, the cheapest
 * line through it within a gentle grade is planned as a {@link GradeLine}, and that line is turned into flat stretches
 * and ramps that Create accepts. A climb is a chain of long ramps joined end to end, which the world side tilts into
 * one smooth slope the way Create smooths a slope a player builds. Curves stay flat; only straight runs climb.
 */
public final class ProfileBuilder {

	/** How much worse a ramp may follow the desired heights per block it is longer: long ramps mean fewer joints. */
	static final double LONG_RAMP_BONUS = 0.005;
	/** The steepest a line climbs, and each of its ramps: gentler than the ramps Create allows (1 in 6 and steeper). */
	static final double MAX_GRADE = 0.12;
	/** Steeper, but still gentler than the ramps Create allows along an axis. */
	static final double STEEP_GRADE = 0.16;
	/**
	 * Blocks of level track at each end, next to a station: more than the station's loading gauge reaches past its own
	 * track, which a ramp starting where the two meet would leave cut a block too low.
	 */
	static final int LEVEL_END = 4;

	private ProfileBuilder() {}

	/** The finished layout, or the reason why the heights at both ends cannot be joined. */
	public record Result(Layout layout, String failure, int waterBlocks) {}

	public static Result build(Cursor start, List<Move> moves, int startY, int endY, TerrainCache terrain) {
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
		double[] line = GradeLine.plan(section, planar, arc, grade, GradeLine.STATION_SPACING, startY, endY, terrain
			.terrain());
		if (line == null) {
			grade = grades(nodes, planar, true);
			line = GradeLine.plan(section, planar, arc, grade, GradeLine.STEEP_SPACING, startY, endY, terrain.terrain());
		}
		if (line == null)
			return new Result(null, "grade limit cannot reach " + endY + " from " + startY + " over " + Math.round(arc[n - 1])
				+ " blocks", section.waterBlocks);
		double[] desired = clampGrade(line, arc, grade, startY, endY);
		return discretize(nodes, planar, desired, grade, startY, endY, section);
	}

	/**
	 * The steepest the track may climb from each node to the next. Curves stay flat, and so do the first and the last
	 * {@link #LEVEL_END} blocks of the route and what is left of a straight where that is too short for a ramp; the
	 * rest climbs at most {@link #MAX_GRADE}, or where that cannot join the two ends, along an axis
	 * {@link #STEEP_GRADE}.
	 */
	private static double[] grades(List<Cursor> nodes, List<Layout.Link> planar, boolean steep) {
		int m = nodes.size() - 1;
		double[] grade = new double[m];
		for (int i = 0; i < m;) {
			if (planar.get(i) == Layout.Link.TURN) {
				i++;
				continue;
			}
			int b = i;
			while (b < m && planar.get(b) == Layout.Link.ADJ)
				b++;
			int from = Math.max(i, LEVEL_END);
			int to = Math.min(b, m - LEVEL_END);
			if (to - from >= Layout.rampLength(1))
				Arrays.fill(grade, from, to, steep && !nodes.get(i).dir().diagonal() ? STEEP_GRADE : MAX_GRADE);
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

	/**
	 * The highest a ramp of {@code length} blocks of track may rise: within what Create places and no steeper than
	 * {@code grade}. 0 where no ramp is that short.
	 */
	static int steepestRise(int length, Dir dir, double grade) {
		if (length > Layout.maxRampSteps(dir))
			return 0;
		int rise = (int) Math.min(Layout.maxRise(dir), Math.floor(grade * length * dir.stepLength() + 1e-9));
		while (rise > 0 && Layout.rampLength(rise) > length)
			rise--;
		return rise;
	}

	/** The largest total height change that ramps chained within each number of blocks up to {@code steps} can make. */
	static int[] capacity(int steps, Dir dir, double grade) {
		int[] most = new int[steps + 1];
		for (int s = 1; s <= steps; s++) {
			most[s] = most[s - 1];
			for (int length = Layout.rampLength(1); length <= Math.min(s, Layout.maxRampSteps(dir)); length++)
				most[s] = Math.max(most[s], steepestRise(length, dir, grade) + most[s - length]);
		}
		return most;
	}

	/**
	 * A stretch of a straight that can climb, from node {@code from} to node {@code to}.
	 *
	 * @param grade the steepest a ramp on it may be
	 * @param most  the largest height change its last blocks can make, by their number
	 * @param after the largest height change the stretches after it can make between them
	 */
	private record Climb(int from, int to, Dir dir, double grade, int[] most, int after) {

		/** The largest height change the track can still make from node {@code k} of the stretch on. */
		int ahead(int k) {
			return most[to - k] + after;
		}
	}

	private static List<Climb> climbs(List<Cursor> nodes, double[] grade) {
		List<Climb> climbs = new ArrayList<>();
		for (int i = 0; i < grade.length;) {
			int to = i + 1;
			while (to < grade.length && grade[to] == grade[i] && nodes.get(to).dir() == nodes.get(i).dir())
				to++;
			if (grade[i] > 0)
				climbs.add(new Climb(i, to, nodes.get(i).dir(), grade[i], capacity(to - i, nodes.get(i).dir(), grade[i]),
					0));
			i = to;
		}
		for (int c = climbs.size() - 2; c >= 0; c--) {
			Climb climb = climbs.get(c);
			Climb next = climbs.get(c + 1);
			climbs.set(c, new Climb(climb.from, climb.to, climb.dir, climb.grade, climb.most, next.ahead(next.from)));
		}
		return climbs;
	}

	/**
	 * Turns the desired heights into level track and ramps. The track follows them as closely as whole blocks and the
	 * grade allow, and never further than what is left of the route can make up for: wherever the ramps of the route
	 * can join its two ends at all, it arrives.
	 */
	private static Result discretize(List<Cursor> nodes, List<Layout.Link> planar, double[] desired, double[] grade,
		int startY, int endY, LongSection section) {
		int m = nodes.size() - 1;
		List<Climb> climbs = climbs(nodes, grade);
		int reach = climbs.isEmpty() ? 0 : climbs.getFirst().ahead(climbs.getFirst().from);
		if (Math.abs(endY - startY) > reach)
			return new Result(null, "ramps can change the height by " + reach + " blocks, not from " + startY + " to "
				+ endY, section.waterBlocks);
		List<Layout.Block> blocks = new ArrayList<>();
		List<Layout.Link> links = new ArrayList<>();
		int cur = startY;
		blocks.add(block(nodes.get(0), cur));
		int next = 0;
		for (int k = 0; k < m;) {
			Climb climb = next < climbs.size() && climbs.get(next).from <= k ? climbs.get(next) : null;
			int[] ramp = climb == null ? null : ramp(desired, k, climb, cur, endY);
			if (ramp != null) {
				cur += ramp[1];
				k += ramp[0];
				links.add(Layout.Link.RAMP);
			} else
				links.add(planar.get(k++));
			blocks.add(block(nodes.get(k), cur));
			if (climb != null && k == climb.to)
				next++;
		}
		if (cur != endY)
			throw new IllegalStateException("track ends at " + cur + " instead of " + endY);
		return new Result(new Layout(blocks, links, section.ground), null, section.waterBlocks);
	}

	/**
	 * The ramp from node {@code k} of a stretch as {length, rise}, or null to stay level for a block: the ramp that
	 * best follows the desired heights; or where the track has fallen behind them, the steepest towards them; or where
	 * staying level would put the end height out of reach, the steepest towards that. No ramp puts it out of reach.
	 */
	private static int[] ramp(double[] desired, int k, Climb climb, int cur, int endY) {
		int need = endY - cur;
		int longest = Math.min(Layout.maxRampSteps(climb.dir), climb.to - k);
		int[] following = null;
		int[] catchingUp = null;
		int[] closing = null;
		double bestScore = Double.MAX_VALUE;
		double steepestBehind = 0;
		double steepestClosing = 0;
		for (int length = Layout.rampLength(1); length <= longest; length++) {
			int steepest = steepestRise(length, climb.dir, climb.grade);
			if (steepest == 0)
				continue;
			int left = climb.ahead(k + length);
			double want = desired[k + length] - cur;
			int rise = (int) Math.max(-steepest, Math.min(steepest, Math.round(want)));
			if (rise != 0 && Math.abs(need - rise) <= left) {
				if (Math.abs(want - rise) <= 0.5) {
					// every such ramp ends where the desired height reaches a whole block; longer ones mean fewer joints
					double deviation = 0;
					for (int j = 1; j <= length; j++)
						deviation = Math.max(deviation, Math.abs(cur + rise * (double) j / length - desired[k + j]));
					double score = deviation - LONG_RAMP_BONUS * length;
					if (score < bestScore) {
						bestScore = score;
						following = new int[] { length, rise };
					}
				} else if ((double) steepest / length > steepestBehind) {
					steepestBehind = (double) steepest / length;
					catchingUp = new int[] { length, rise };
				}
			}
			int towards = Integer.signum(need) * Math.min(Math.abs(need), steepest);
			if (towards != 0 && Math.abs(need - towards) <= left && (double) Math.abs(towards) / length > steepestClosing) {
				steepestClosing = (double) Math.abs(towards) / length;
				closing = new int[] { length, towards };
			}
		}
		if (following != null)
			return following;
		if (catchingUp != null)
			return catchingUp;
		return Math.abs(need) <= climb.ahead(k + 1) ? null : closing;
	}

	private static Layout.Block block(Cursor c, int y) {
		return new Layout.Block(c.x(), y, c.z(), c.dir());
	}
}
