package cz.brunty.railgen.plan.v2;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.PriorityQueue;

import cz.brunty.railgen.plan.CostMap;
import cz.brunty.railgen.plan.Cursor;
import cz.brunty.railgen.plan.Dir;
import cz.brunty.railgen.plan.Geometry;
import cz.brunty.railgen.plan.Move;
import cz.brunty.railgen.plan.Region;
import cz.brunty.railgen.plan.TerrainCache;

/**
 * Finds a sequence of {@link Move}s from one cursor to another. A weighted A* over long moves follows the terrain
 * (cheap where flat and dry). From every state it reaches it also tries to land: to gain the goal's axis by one
 * sideways jog worked out in closed form and run straight in to the goal, so a route ends in a plain line and not in
 * a hunt for the exact block. A Dijkstra over single blocks is kept for goals that no landing reaches.
 *
 * <p>A way is first looked for in haste, which gives a straight one at little cost. Only one that crosses more than
 * a river is looked for again with care, which finds the way around a lake.
 */
final class RouteSearch {

	static final int DEEP_WATER = 6;
	static final int MAX_EXPANSIONS = 120_000;
	static final double GOAL_RADIUS = 48;
	static final int MAX_FINISH_ATTEMPTS = 6;
	static final int FINISH_WINDOW = 56;
	static final int MAX_FINISH_STATES = 150_000;
	/** The run in to the goal along its axis is costed in pieces of this many blocks, each of them once. */
	private static final int RUN_IN_PIECE = 8;
	/** A way found in haste that bridges water wider than this is looked for again with care. */
	static final double EASY_WATER = 48;
	/** Blocks between the points at which a move's terrain is looked at. */
	private static final double SAMPLE_SPACING = 2.0;
	private static final double DIAGONAL_EXTRA = Math.sqrt(2) - 1;

	private static final Move[] FINISH_MOVES = {
		new Move.Straight(1),
		new Move.Turn(1, Move.Radius.SMALL), new Move.Turn(-1, Move.Radius.SMALL),
		new Move.Turn(1, Move.Radius.MEDIUM), new Move.Turn(-1, Move.Radius.MEDIUM),
		new Move.Turn(1, Move.Radius.LARGE), new Move.Turn(-1, Move.Radius.LARGE),
	};

	private static final Move[] MACRO_MOVES = {
		new Move.Straight(16), new Move.Straight(8),
		new Move.Turn(1, Move.Radius.LARGE), new Move.Turn(-1, Move.Radius.LARGE)
	};
	/** Diagonal steps are longer: these cover about the same distance. */
	private static final Move[] DIAGONAL_MACRO_MOVES = {
		new Move.Straight(11), new Move.Straight(6),
		new Move.Turn(1, Move.Radius.LARGE), new Move.Turn(-1, Move.Radius.LARGE)
	};

	/** The pairs of curves a jog is made of, in the order they are tried: widest first. */
	private static final Move.Radius[][] JOGS = {
		{ Move.Radius.LARGE, Move.Radius.LARGE }, { Move.Radius.MEDIUM, Move.Radius.LARGE },
		{ Move.Radius.MEDIUM, Move.Radius.MEDIUM }, { Move.Radius.SMALL, Move.Radius.MEDIUM },
		{ Move.Radius.SMALL, Move.Radius.SMALL }
	};
	/** A sideways offset below this takes a small curve in a single jog; two wide jogs can do without. */
	private static final int NARROWEST_EASY_JOG = 2 * Move.Radius.MEDIUM.across;
	private static final Move.Radius[] WIDEST_FIRST = { Move.Radius.LARGE, Move.Radius.MEDIUM, Move.Radius.SMALL };

	/** The points at which a curve's terrain is looked at, relative to the block it starts from. */
	private record Shape(double[] xs, double[] zs, double length) {}

	private static final int RADII = Move.Radius.values().length;
	private static final Shape[] CURVES = new Shape[Dir.values().length * 2 * RADII];

	static {
		for (Dir dir : Dir.values())
			for (int side = -1; side <= 1; side += 2)
				for (Move.Radius radius : Move.Radius.values()) {
					Cursor origin = new Cursor(0, 0, dir);
					Move.Turn turn = new Move.Turn(side, radius);
					List<double[]> points = new ArrayList<>();
					Geometry.samples(origin, turn, SAMPLE_SPACING, (x, z, arc) -> points.add(new double[] { x, z }));
					double[] xs = new double[points.size()];
					double[] zs = new double[points.size()];
					for (int i = 0; i < xs.length; i++) {
						xs[i] = points.get(i)[0];
						zs[i] = points.get(i)[1];
					}
					CURVES[curve(dir, turn)] = new Shape(xs, zs, Geometry.length(origin, turn));
				}
	}

	private static int curve(Dir dir, Move.Turn turn) {
		return (dir.ordinal() * 2 + (turn.side() + 1) / 2) * RADII + turn.radius().ordinal();
	}

	private record Node(Cursor cursor, double g, double f, Node parent, Move move, List<Move> landing) {}

	/**
	 * Costs on top of a block's length: per block of climbing, of bridging water and of deep water on top, per curve
	 * and on top of that per medium and per small curve.
	 */
	record Weights(double slope, double water, double deepWater, double turn, double medium, double small) {

		double curve(Move.Radius radius) {
			return turn + (radius == Move.Radius.SMALL ? small : radius == Move.Radius.MEDIUM ? medium : 0);
		}
	}

	/** Prefers going around hills and lakes, and a straight line to a winding one. */
	static final Weights AROUND = new Weights(2.0, 2.0, 3.0, 20.0, 4.0, 60.0);
	/** Used when no way around is found, typically where a lake has to be crossed. */
	static final Weights ACROSS = new Weights(1.0, 0.5, 0.5, 4.0, 2.0, 5.0);
	/**
	 * How much more a search trusts its estimate of the way still to go than the way it has come: the more, the
	 * sooner it finds a way and the less it looks for a better one.
	 */
	static final double HASTE = 2.2;
	static final double CARE = 1.4;
	static final double ACROSS_HASTE = 4.0;

	/**
	 * Moves from the start exactly to the goal with what they cost and the widest water they bridge, or null moves
	 * with statistics explaining the failure.
	 */
	record Result(List<Move> moves, double cost, double widestWater, int expansions, int finishAttempts,
		double closest) {

		String describe() {
			return expansions + " expansions, " + finishAttempts + " finishing attempts, closest " + Math.round(closest)
				+ " blocks from the goal";
		}

		private Result after(Result earlier) {
			return new Result(moves, cost, widestWater, expansions + earlier.expansions, finishAttempts
				+ earlier.finishAttempts, Math.min(closest, earlier.closest));
		}
	}

	private final Cursor goal;
	private final Region region;
	private final TerrainCache terrain;
	private final Weights w;
	private final double greed;
	/** Only ways that cost less than this are looked for. */
	private final double bound;
	/** What {@link #sample} has added up along the move being costed. */
	private double climbed;
	private int wet;
	private int deep;
	private double lastHeight;
	/** Cost of the last pieces of the goal's axis: of none, of one, of two and so on, as far as they were asked for. */
	private double[] runIn = new double[32];
	private int runInKnown = 1;
	/** The piece of the axis that leaves the region, counted back from the goal. */
	private int runInBlocked = Integer.MAX_VALUE;

	RouteSearch(Cursor goal, Region region, TerrainCache terrain, Weights w, double greed, double bound) {
		this.goal = goal;
		this.region = region;
		this.terrain = terrain;
		this.w = w;
		this.greed = greed;
		this.bound = bound;
	}

	/** The goal's heading must be orthogonal, as that of every hub's port is. */
	static Result find(Cursor start, Cursor goal, Region region, TerrainCache terrain) {
		Result hasty = find(start, goal, region, terrain, AROUND, HASTE, Double.MAX_VALUE);
		if (hasty.moves() != null && hasty.widestWater() <= EASY_WATER)
			return hasty;
		// with care only a better way than the hasty one is worth finding
		Result careful = find(start, goal, region, terrain, AROUND, CARE, hasty.moves() != null ? hasty.cost()
			: Double.MAX_VALUE);
		if (careful.moves() != null)
			return careful.after(hasty);
		if (hasty.moves() != null)
			return hasty.after(careful);
		return find(start, goal, region, terrain, ACROSS, ACROSS_HASTE, Double.MAX_VALUE).after(careful).after(hasty);
	}

	static Result find(Cursor start, Cursor goal, Region region, TerrainCache terrain, Weights w, double greed,
		double bound) {
		if (goal.dir().diagonal())
			throw new IllegalArgumentException("a route ends on an orthogonal heading: " + goal);
		return new RouteSearch(goal, region, terrain, w, greed, bound).from(start);
	}

	private Result from(Cursor start) {
		PriorityQueue<Node> open = new PriorityQueue<>((a, b) -> Double.compare(a.f, b.f));
		CostMap best = new CostMap();
		open.add(new Node(start, 0, greed * heuristic(start), null, null, null));
		best.put(coarseKey(start), 0);
		List<Node> near = new ArrayList<>();
		List<List<Move>> landings = new ArrayList<>();
		int expansions = 0;
		double closest = Double.MAX_VALUE;

		while (!open.isEmpty() && expansions < MAX_EXPANSIONS) {
			Node node = open.poll();
			if (node.landing != null) {
				List<Move> moves = reconstruct(node.parent);
				moves.addAll(node.landing);
				return found(start, moves, expansions, 0);
			}
			if (best.get(coarseKey(node.cursor)) < node.g)
				continue;
			expansions++;

			Cursor c = node.cursor;
			if (c.equals(goal))
				return found(start, reconstruct(node), expansions, 0);
			double distance = c.distanceTo(goal.x(), goal.z());
			closest = Math.min(closest, distance);
			if (near.size() < MAX_FINISH_ATTEMPTS && distance <= GOAL_RADIUS && Math.abs(c.dir().stepsTo(goal.dir()))
				<= 2)
				near.add(node);

			landings.clear();
			landings(c, goal, landings);
			for (List<Move> landing : landings) {
				double cost = landingCost(c, landing);
				if (cost >= 0 && node.g + cost < bound)
					open.add(new Node(goal, node.g + cost, node.g + cost, node, null, landing));
			}

			int off = Math.abs(goal.dir().stepsTo(c.dir()));
			for (Move move : c.dir().diagonal() ? DIAGONAL_MACRO_MOVES : MACRO_MOVES) {
				Cursor next = c.advance(move);
				int nextOff = Math.abs(goal.dir().stepsTo(next.dir()));
				// a route never runs backwards: that way lie hooks and loops
				if (nextOff > 2 && nextOff >= off)
					continue;
				double cost = evaluate(c, move);
				if (cost < 0)
					continue;
				double g = node.g + cost;
				long key = coarseKey(next);
				double left = heuristic(next);
				if (best.get(key) <= g || g + left >= bound)
					continue;
				best.put(key, g);
				open.add(new Node(next, g, g + greed * left, node, move, null));
			}
		}
		// a search within a bound is after a better way than one already found, which finishing by hand is not
		for (int i = 0; i < near.size() && bound == Double.MAX_VALUE; i++) {
			List<Move> tail = finish(near.get(i).cursor, goal, region, w);
			if (tail != null) {
				List<Move> moves = reconstruct(near.get(i));
				moves.addAll(tail);
				return found(start, moves, expansions, i + 1);
			}
		}
		return new Result(null, 0, 0, expansions, bound == Double.MAX_VALUE ? near.size() : 0, closest);
	}

	private Result found(Cursor start, List<Move> moves, int expansions, int finishAttempts) {
		List<Move> merged = mergeStraights(moves);
		double cost = 0;
		// blocks of the water being crossed, and of the widest crossed so far
		double[] water = new double[2];
		Cursor at = start;
		for (Move move : merged) {
			double part = evaluate(at, move);
			// the finishing moves are checked against the region at other points than a move is costed at
			cost += part < 0 ? Geometry.length(at, move) : part;
			Geometry.samples(at, move, SAMPLE_SPACING, (x, z, arc) -> {
				water[0] = terrain.approxWaterDepth(x, z) > 0 ? water[0] + SAMPLE_SPACING : 0;
				water[1] = Math.max(water[1], water[0]);
			});
			at = at.advance(move);
		}
		return new Result(merged, cost, water[1], expansions, finishAttempts, 0);
	}

	/**
	 * The length of track still needed on the eight headings, and the curves needed to end on the goal's heading. On
	 * flat dry ground it is exact for a state that can still land, so the search does not wander there.
	 */
	private double heuristic(Cursor c) {
		int dx = Math.abs(goal.x() - c.x());
		int dz = Math.abs(goal.z() - c.z());
		return Math.max(dx, dz) + DIAGONAL_EXTRA * Math.min(dx, dz) + w.turn() * Math.abs(c.dir().stepsTo(goal.dir()));
	}

	private static long coarseKey(Cursor c) {
		return (((long) (c.x() >> 3) & 0x7FFFFFL) << 26) | (((long) (c.z() >> 3) & 0x7FFFFFL) << 3) | c.dir().ordinal();
	}

	private static long exactKey(int x, int z, Dir dir) {
		return (((long) x) << 35) ^ (((long) z & 0xFFFFFFFFL) << 3) ^ dir.ordinal();
	}

	/**
	 * Adds to {@code out} the ways to bring {@code c} onto the goal's axis and along it to the goal with curves only
	 * where the track changes sides: straight on; from a diagonal towards the axis, one curve; from beside the axis
	 * on the goal's heading, a jog of two curves with a diagonal of just the right length between them, and where the
	 * axis is so near that such a jog needs a small curve, also a wide jog beyond the axis and a wide one back.
	 */
	static void landings(Cursor c, Cursor goal, List<List<Move>> out) {
		Dir heading = goal.dir();
		Dir right = heading.rotate(2);
		int along = (goal.x() - c.x()) * heading.dx + (goal.z() - c.z()) * heading.dz;
		int lateral = (goal.x() - c.x()) * right.dx + (goal.z() - c.z()) * right.dz;
		int offset = Math.abs(lateral);
		int side = Integer.signum(lateral);
		if (c.dir() == heading) {
			if (offset == 0) {
				if (along > 0)
					out.add(List.of(new Move.Straight(along)));
				return;
			}
			for (Move.Radius[] jog : JOGS)
				if (jog[0].across + jog[1].across <= offset) {
					List<Move> moves = new ArrayList<>(4);
					int used = jog(moves, side, jog[1], offset - jog[0].across - jog[1].across, jog[0]);
					if (runIn(moves, along - used))
						out.add(moves);
					break;
				}
			if (offset < NARROWEST_EASY_JOG) {
				Move.Radius wide = Move.Radius.LARGE;
				List<Move> moves = new ArrayList<>(6);
				int used = jog(moves, side, wide, offset, wide) + jog(moves, -side, wide, 0, wide);
				if (runIn(moves, along - used))
					out.add(moves);
			}
		} else if (side != 0 && c.dir() == heading.rotate(side)) {
			for (Move.Radius radius : WIDEST_FIRST)
				if (radius.across <= offset) {
					List<Move> moves = new ArrayList<>(3);
					if (offset > radius.across)
						moves.add(new Move.Straight(offset - radius.across));
					moves.add(new Move.Turn(-side, radius));
					if (runIn(moves, along - (offset - radius.across) - radius.along))
						out.add(moves);
					break;
				}
		}
	}

	/**
	 * Adds a curve to {@code side}, {@code diagonal} blocks of diagonal and a curve back, and returns how far along
	 * the heading that takes the track.
	 */
	private static int jog(List<Move> moves, int side, Move.Radius out, int diagonal, Move.Radius back) {
		moves.add(new Move.Turn(side, out));
		if (diagonal > 0)
			moves.add(new Move.Straight(diagonal));
		moves.add(new Move.Turn(-side, back));
		return out.along + diagonal + back.along;
	}

	/** Adds the straight run of {@code left} blocks in to the goal; false if the goal is already passed. */
	private static boolean runIn(List<Move> moves, int left) {
		if (left > 0)
			moves.add(new Move.Straight(left));
		return left >= 0;
	}

	/** Cost of a landing from {@code c}, or -1 when it leaves the allowed region. */
	private double landingCost(Cursor c, List<Move> landing) {
		double cost = 0;
		Cursor at = c;
		int last = landing.size() - 1;
		for (int i = 0; i <= last; i++) {
			Move move = landing.get(i);
			// a landing's last straight is its run in along the goal's axis
			double part = i == last && move instanceof Move.Straight run ? runIn(run.steps()) : evaluate(at, move);
			if (part < 0)
				return -1;
			cost += part;
			at = at.advance(move);
		}
		if (!at.equals(goal))
			throw new IllegalStateException("landing from " + c + " by " + landing + " ends on " + at + ", not " + goal);
		return cost;
	}

	/** Cost of the last {@code left} blocks of the goal's axis, or -1 where they leave the allowed region. */
	private double runIn(int left) {
		int pieces = left / RUN_IN_PIECE;
		while (runInKnown <= pieces && runInKnown < runInBlocked) {
			double piece = evaluate(beforeGoal(runInKnown * RUN_IN_PIECE), new Move.Straight(RUN_IN_PIECE));
			if (piece < 0) {
				runInBlocked = runInKnown;
				break;
			}
			if (runInKnown == runIn.length)
				runIn = Arrays.copyOf(runIn, 2 * runIn.length);
			runIn[runInKnown] = runIn[runInKnown - 1] + piece;
			runInKnown++;
		}
		if (pieces >= runInBlocked)
			return -1;
		int rest = left - pieces * RUN_IN_PIECE;
		if (rest == 0)
			return runIn[pieces];
		double first = evaluate(beforeGoal(left), new Move.Straight(rest));
		return first < 0 ? -1 : first + runIn[pieces];
	}

	private Cursor beforeGoal(int blocks) {
		return new Cursor(goal.x() - goal.dir().dx * blocks, goal.z() - goal.dir().dz * blocks, goal.dir());
	}

	/** Cost of a move, or -1 when it leaves the allowed region. */
	double evaluate(Cursor c, Move move) {
		climbed = 0;
		wet = 0;
		deep = 0;
		lastHeight = terrain.approxSurface(c.x() + 0.5, c.z() + 0.5);
		double length;
		int samples;
		double curve = 0;
		if (move instanceof Move.Straight straight) {
			Dir dir = c.dir();
			length = straight.steps() * dir.stepLength();
			samples = Math.max(1, (int) Math.ceil(length / SAMPLE_SPACING));
			for (int i = 1; i <= samples; i++) {
				double steps = (double) straight.steps() * i / samples;
				if (!sample(c.x() + 0.5 + dir.dx * steps, c.z() + 0.5 + dir.dz * steps))
					return -1;
			}
		} else {
			Move.Turn turn = (Move.Turn) move;
			Shape shape = CURVES[curve(c.dir(), turn)];
			length = shape.length;
			samples = shape.xs.length;
			for (int i = 0; i < samples; i++)
				if (!sample(c.x() + shape.xs[i], c.z() + shape.zs[i]))
					return -1;
			curve = w.curve(turn.radius());
		}
		return length + w.slope() * climbed + (w.water() * wet + w.deepWater() * deep) * length / samples + curve;
	}

	private boolean sample(double x, double z) {
		if (!region.allows(x, z))
			return false;
		double height = terrain.approxSurface(x, z);
		climbed += Math.abs(height - lastHeight);
		lastHeight = height;
		int depth = terrain.approxWaterDepth(x, z);
		if (depth > 0)
			wet++;
		if (depth > DEEP_WATER)
			deep++;
		return true;
	}

	private record FinishNode(Cursor cursor, double g, FinishNode parent, Move move) {}

	/**
	 * Shortest sequence of small moves from {@code from} landing exactly on {@code goal}, or null. It never heads
	 * more than a right angle off the goal's heading, so it cannot loop back on itself.
	 */
	static List<Move> finish(Cursor from, Cursor goal, Region region, Weights w) {
		int minX = Math.min(from.x(), goal.x()) - FINISH_WINDOW;
		int maxX = Math.max(from.x(), goal.x()) + FINISH_WINDOW;
		int minZ = Math.min(from.z(), goal.z()) - FINISH_WINDOW;
		int maxZ = Math.max(from.z(), goal.z()) + FINISH_WINDOW;

		PriorityQueue<FinishNode> open = new PriorityQueue<>((a, b) -> Double.compare(a.g, b.g));
		CostMap best = new CostMap();
		open.add(new FinishNode(from, 0, null, null));
		best.put(exactKey(from.x(), from.z(), from.dir()), 0);

		while (!open.isEmpty()) {
			FinishNode node = open.poll();
			Cursor c = node.cursor;
			if (best.get(exactKey(c.x(), c.z(), c.dir())) < node.g)
				continue;
			if (c.equals(goal)) {
				List<Move> moves = new ArrayList<>();
				for (FinishNode n = node; n.parent != null; n = n.parent)
					moves.add(n.move);
				Collections.reverse(moves);
				return moves;
			}
			if (best.size() > MAX_FINISH_STATES)
				return null;

			for (Move move : FINISH_MOVES) {
				Cursor next = c.advance(move);
				if (next.x() < minX || next.x() > maxX || next.z() < minZ || next.z() > maxZ)
					continue;
				if (Math.abs(goal.dir().stepsTo(next.dir())) > 2 || !fits(c, move, region))
					continue;
				double g = node.g + Geometry.length(c, move) + (move instanceof Move.Turn turn ? 2 * w.curve(turn.radius())
					: 0);
				long key = exactKey(next.x(), next.z(), next.dir());
				if (best.get(key) <= g)
					continue;
				best.put(key, g);
				open.add(new FinishNode(next, g, node, move));
			}
		}
		return null;
	}

	private static boolean fits(Cursor c, Move move, Region region) {
		boolean[] ok = { true };
		Geometry.samples(c, move, 1.0, (x, z, arc) -> {
			if (ok[0] && !region.allows(x, z))
				ok[0] = false;
		});
		return ok[0];
	}

	private static List<Move> reconstruct(Node node) {
		List<Move> moves = new ArrayList<>();
		for (Node n = node; n.parent != null; n = n.parent)
			moves.add(n.move);
		Collections.reverse(moves);
		return moves;
	}

	static List<Move> mergeStraights(List<Move> moves) {
		List<Move> merged = new ArrayList<>(moves.size());
		for (Move m : moves) {
			if (m instanceof Move.Straight s && !merged.isEmpty() && merged.getLast() instanceof Move.Straight last)
				merged.set(merged.size() - 1, new Move.Straight(last.steps() + s.steps()));
			else
				merged.add(m);
		}
		return merged;
	}
}
