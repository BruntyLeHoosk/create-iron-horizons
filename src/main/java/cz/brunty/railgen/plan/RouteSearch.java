package cz.brunty.railgen.plan;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.PriorityQueue;

/**
 * Finds a sequence of {@link Move}s from one cursor to another. A weighted A* over long moves is after the way that
 * is cheapest to build. With every move it carries an estimate of the height of the track: over open ground the
 * track follows the ground as fast as its grade allows, curves stay level, and it never leaves the heights from which
 * it can still reach the goal's. A move costs its length and what the track at that height takes, as
 * {@link GradeLine} costs it: its climb, its fill and cutting, and bridge and tunnel where the ground lies far below
 * or above it. So a hill too steep to climb counts as the tunnel it would get, and a way round it is weighed against
 * that. Water is charged where the lattice shows it, and low ground a little, for the rivers the lattice misses.
 *
 * <p>From every state it reaches the search also tries to land: to gain the goal's axis by one sideways jog worked
 * out in closed form and run straight in to the goal, so a route ends in a plain line and not in a hunt for the exact
 * block. A Dijkstra over single blocks is kept for goals that no landing reaches.
 *
 * <p>A way is first looked for in haste, which gives a straight one at little cost. Only one that crosses more than
 * a river is looked for again with care, which finds the way around a lake.
 */
public final class RouteSearch {

	static final int DEEP_WATER = 6;
	static final int MAX_EXPANSIONS = 120_000;
	static final double GOAL_RADIUS = 48;
	static final int MAX_FINISH_ATTEMPTS = 6;
	static final int FINISH_WINDOW = 56;
	static final int MAX_FINISH_STATES = 150_000;
	/** The run in to the goal along its axis is costed in pieces of this many blocks, each of them once. */
	private static final int RUN_IN_PIECE = 8;
	/**
	 * Dry ground no higher than this over the sea counts as low: a river is narrower than the lattice and runs through
	 * such ground unseen more often than not.
	 */
	static final int LOW_GROUND = 3;
	/** A way found in haste that bridges water wider than this is looked for again with care. */
	static final double EASY_WATER = 48;
	/** Blocks between the points at which a move's terrain is looked at. */
	static final double SAMPLE_SPACING = 4.0;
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

	/**
	 * A state of the search: the track's last block and heading, and the estimate of its height {@code y} there and
	 * of how it is carried, as {@link GradeLine#kind} tells.
	 */
	private record Node(Cursor cursor, double g, double f, double y, int kind, Node parent, Move move,
		List<Move> landing) {}

	/**
	 * Costs on top of a block's length: what the track's climb and works cost by {@link GradeLine}'s measure, times
	 * {@code works}; per block of bridging water and of deep water on top; per block of ground so low that water is
	 * likely near; per curve and on top of that per medium and per small curve; per block of height by which the track
	 * gets further from the heights that still reach the goal's; and per block within reach of a village.
	 */
	record Weights(double works, double water, double deepWater, double lowGround, double turn, double medium,
		double small, double unreached, double village) {

		double curve(Move.Radius radius) {
			return turn + (radius == Move.Radius.SMALL ? small : radius == Move.Radius.MEDIUM ? medium : 0);
		}
	}

	/** Prefers going around hills and lakes, and a straight line to a winding one. */
	static final Weights AROUND = new Weights(1.0, 3.0, 3.0, 1.5, 20.0, 4.0, 60.0, 30.0, 20.0);
	/** Used when no way around is found, typically where a lake has to be crossed. */
	static final Weights ACROSS = new Weights(0.5, 0.5, 0.5, 0.0, 4.0, 2.0, 5.0, 5.0, 4.0);
	/** Shuns water above all: for a way that would otherwise cross more of it than a line may. */
	static final Weights DRY = new Weights(0.5, 8.0, 8.0, 4.0, 20.0, 4.0, 60.0, 30.0, 20.0);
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
	public record Result(List<Move> moves, double cost, double widestWater, int expansions, int finishAttempts,
		double closest) {

		public String describe() {
			return expansions + " expansions, " + finishAttempts + " finishing attempts, closest " + Math.round(closest)
				+ " blocks from the goal";
		}

		private Result after(Result earlier) {
			return new Result(moves, cost, widestWater, expansions + earlier.expansions, finishAttempts
				+ earlier.finishAttempts, Math.min(closest, earlier.closest));
		}
	}

	private final Cursor start;
	private final double startHeight;
	private final Cursor goal;
	private final double goalHeight;
	private final Region region;
	private final Villages villages;
	private final TerrainCache terrain;
	private final int seaLevel;
	private final Weights w;
	private final double greed;
	/** Only ways that cost less than this are looked for. */
	private final double bound;
	/** The track being costed where {@link #sample} last looked at it: its height and how it is carried. */
	private double y;
	private int kind;
	/** The end the track being costed has to reach, and its height there. */
	private double toX;
	private double toZ;
	private double toHeight;
	/** What {@link #sample} has added up along the move being costed. */
	private double climbed;
	private double works;
	private double unreached;
	private double shortfall;
	private int wet;
	private int deep;
	private int low;
	private int inVillage;
	/**
	 * The last pieces of the goal's axis, costed back from the goal: the cost of none, of one, of two and so on, as far
	 * as they were asked for, and the track's height and carriage at the far end of each.
	 */
	private double[] runIn = new double[32];
	private double[] runInY = new double[32];
	private int[] runInKind = new int[32];
	private int runInKnown = 1;
	/** The piece of the axis that leaves the region, counted back from the goal. */
	private int runInBlocked = Integer.MAX_VALUE;

	RouteSearch(Cursor start, double startHeight, Cursor goal, double goalHeight, Region region, Villages villages,
		TerrainCache terrain, Weights w, double greed, double bound) {
		this.start = start;
		this.startHeight = startHeight;
		this.goal = goal;
		this.goalHeight = goalHeight;
		this.region = region;
		this.villages = villages;
		this.terrain = terrain;
		this.seaLevel = terrain.terrain().seaLevel();
		this.w = w;
		this.greed = greed;
		this.bound = bound;
		runInY[0] = goalHeight;
		runInKind[0] = kindAt(goal, goalHeight);
	}

	/**
	 * A way from {@code start}, where the track is at {@code startHeight}, to {@code goal}, where it is at
	 * {@code goalHeight}, that keeps clear of {@code villages} where it can. The goal's heading must be orthogonal, as
	 * that of every hub's port is.
	 */
	static Result find(Cursor start, double startHeight, Cursor goal, double goalHeight, Region region,
		Villages villages, TerrainCache terrain) {
		Result hasty = search(start, startHeight, goal, goalHeight, region, villages, terrain, AROUND, HASTE,
			Double.MAX_VALUE);
		if (hasty.moves() != null && hasty.widestWater() <= EASY_WATER)
			return hasty;
		// with care only a better way than the hasty one is worth finding
		Result careful = search(start, startHeight, goal, goalHeight, region, villages, terrain, AROUND, CARE, hasty
			.moves() != null ? hasty.cost() : Double.MAX_VALUE);
		// a landing is costed back from the goal, a way found forward from the start: only the latter compares two ways
		if (careful.moves() != null && (hasty.moves() == null || careful.cost() < hasty.cost()))
			return careful.after(hasty);
		if (hasty.moves() != null)
			return hasty.after(careful);
		return search(start, startHeight, goal, goalHeight, region, villages, terrain, ACROSS, ACROSS_HASTE,
			Double.MAX_VALUE).after(careful.after(hasty));
	}

	/** As {@link #find}, but a way that shuns water above all: for where the other crosses more than a line may. */
	static Result findDry(Cursor start, double startHeight, Cursor goal, double goalHeight, Region region,
		Villages villages, TerrainCache terrain) {
		return search(start, startHeight, goal, goalHeight, region, villages, terrain, DRY, CARE, Double.MAX_VALUE);
	}

	private static Result search(Cursor start, double startHeight, Cursor goal, double goalHeight, Region region,
		Villages villages, TerrainCache terrain, Weights w, double greed, double bound) {
		if (goal.dir().diagonal())
			throw new IllegalArgumentException("a route ends on an orthogonal heading: " + goal);
		return new RouteSearch(start, startHeight, goal, goalHeight, region, villages, terrain, w, greed, bound)
			.search();
	}

	private int kindAt(Cursor c, double height) {
		int depth = terrain.approxWaterDepth(c.x() + 0.5, c.z() + 0.5);
		return GradeLine.kind(height, depth == 0 ? terrain.approxSurface(c.x() + 0.5, c.z() + 0.5) : seaLevel, depth);
	}

	private Result search() {
		PriorityQueue<Node> open = new PriorityQueue<>((a, b) -> Double.compare(a.f, b.f));
		CostMap best = new CostMap();
		open.add(new Node(start, 0, greed * heuristic(start), startHeight, kindAt(start, startHeight), null, null, null));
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
				return found(moves, expansions, 0);
			}
			if (best.get(coarseKey(node.cursor)) < node.g)
				continue;
			expansions++;

			Cursor c = node.cursor;
			if (c.equals(goal))
				return found(reconstruct(node), expansions, 0);
			double distance = c.distanceTo(goal.x(), goal.z());
			closest = Math.min(closest, distance);
			if (near.size() < MAX_FINISH_ATTEMPTS && distance <= GOAL_RADIUS && Math.abs(c.dir().stepsTo(goal.dir()))
				<= 2)
				near.add(node);

			landings.clear();
			landings(c, goal, landings);
			for (List<Move> landing : landings) {
				double cost = landingCost(node, landing);
				if (cost >= 0 && node.g + cost < bound)
					open.add(new Node(goal, node.g + cost, node.g + cost, goalHeight, runInKind[0], node, null, landing));
			}

			int off = Math.abs(goal.dir().stepsTo(c.dir()));
			for (Move move : c.dir().diagonal() ? DIAGONAL_MACRO_MOVES : MACRO_MOVES) {
				Cursor next = c.advance(move);
				int nextOff = Math.abs(goal.dir().stepsTo(next.dir()));
				// a route never runs backwards: that way lie hooks and loops
				if (nextOff > 2 && nextOff >= off)
					continue;
				double cost = evaluate(c, move, node.y, node.kind);
				if (cost < 0)
					continue;
				double g = node.g + cost;
				long key = coarseKey(next);
				double left = heuristic(next);
				if (best.get(key) <= g || g + left >= bound)
					continue;
				best.put(key, g);
				open.add(new Node(next, g, g + greed * left, y, kind, node, move, null));
			}
		}
		// a search within a bound is after a better way than one already found, which finishing by hand is not
		for (int i = 0; i < near.size() && bound == Double.MAX_VALUE; i++) {
			List<Move> tail = finish(near.get(i).cursor, goal, region, w);
			if (tail != null) {
				List<Move> moves = reconstruct(near.get(i));
				moves.addAll(tail);
				return found(moves, expansions, i + 1);
			}
		}
		return new Result(null, 0, 0, expansions, bound == Double.MAX_VALUE ? near.size() : 0, closest);
	}

	private Result found(List<Move> moves, int expansions, int finishAttempts) {
		List<Move> merged = mergeStraights(moves);
		double cost = 0;
		// blocks of the water being crossed, and of the widest crossed so far
		double[] water = new double[2];
		Cursor at = start;
		double atY = startHeight;
		int atKind = kindAt(start, startHeight);
		for (Move move : merged) {
			double part = evaluate(at, move, atY, atKind);
			// the finishing moves are checked against the region at other points than a move is costed at
			cost += part < 0 ? Geometry.length(at, move) : part;
			atY = y;
			atKind = kind;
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

	/** Cost of a landing from a state, or -1 when it leaves the allowed region. */
	private double landingCost(Node from, List<Move> landing) {
		double cost = 0;
		Cursor at = from.cursor;
		double atY = from.y;
		int atKind = from.kind;
		int last = landing.size() - 1;
		for (int i = 0; i <= last; i++) {
			Move move = landing.get(i);
			// a landing's last straight is its run in along the goal's axis
			double part = i == last && move instanceof Move.Straight run ? runIn(run.steps(), atY, atKind)
				: evaluate(at, move, atY, atKind);
			if (part < 0)
				return -1;
			cost += part;
			atY = y;
			atKind = kind;
			at = at.advance(move);
		}
		if (!at.equals(goal))
			throw new IllegalStateException("landing from " + from.cursor + " by " + landing + " ends on " + at + ", not "
				+ goal);
		return cost;
	}

	/**
	 * Cost of the last {@code left} blocks of the goal's axis for track that comes to them at a height, or -1 where
	 * they leave the allowed region. The whole pieces among them are costed once, back from the goal; where the track
	 * coming in meets them at another height, the climb between the two is still to pay.
	 */
	private double runIn(int left, double fromY, int fromKind) {
		int pieces = left / RUN_IN_PIECE;
		while (runInKnown <= pieces && runInKnown < runInBlocked) {
			double piece = pieceBack(runInKnown);
			if (piece < 0) {
				runInBlocked = runInKnown;
				break;
			}
			if (runInKnown == runIn.length) {
				runIn = Arrays.copyOf(runIn, 2 * runIn.length);
				runInY = Arrays.copyOf(runInY, runIn.length);
				runInKind = Arrays.copyOf(runInKind, runIn.length);
			}
			runIn[runInKnown] = runIn[runInKnown - 1] + piece;
			runInY[runInKnown] = y;
			runInKind[runInKnown] = kind;
			runInKnown++;
		}
		if (pieces >= runInBlocked)
			return -1;
		int rest = left - pieces * RUN_IN_PIECE;
		double first = 0;
		double meets = fromY;
		if (rest > 0) {
			first = evaluate(beforeGoal(left), new Move.Straight(rest), fromY, fromKind);
			if (first < 0)
				return -1;
			meets = y;
		}
		return first + runIn[pieces] + w.works() * GradeLine.CLIMB * Math.abs(meets - runInY[pieces]);
	}

	/**
	 * Cost of the {@code number}th piece of the goal's axis before the goal, by track that comes back from the goal
	 * over the pieces after it and has the start to reach; -1 where the piece leaves the allowed region.
	 */
	private double pieceBack(int number) {
		Cursor near = beforeGoal((number - 1) * RUN_IN_PIECE);
		begin(near, runInY[number - 1], runInKind[number - 1], start, startHeight);
		int samples = (int) Math.ceil(RUN_IN_PIECE / SAMPLE_SPACING);
		for (int i = 1; i <= samples; i++) {
			double back = (double) RUN_IN_PIECE * i / samples;
			if (!sample(near.x() + 0.5 - goal.dir().dx * back, near.z() + 0.5 - goal.dir().dz * back, (double) RUN_IN_PIECE
				/ samples, true))
				return -1;
		}
		return cost(RUN_IN_PIECE, samples);
	}

	private Cursor beforeGoal(int blocks) {
		return new Cursor(goal.x() - goal.dir().dx * blocks, goal.z() - goal.dir().dz * blocks, goal.dir());
	}

	/**
	 * Cost of a move by track that leaves {@code c} at height {@code fromY}, carried as {@code fromKind} says, or -1
	 * when it leaves the allowed region. The track's height and carriage at the end of the move are left in
	 * {@link #y} and {@link #kind}.
	 */
	double evaluate(Cursor c, Move move, double fromY, int fromKind) {
		begin(c, fromY, fromKind, goal, goalHeight);
		double length;
		int samples;
		double curve = 0;
		if (move instanceof Move.Straight straight) {
			Dir dir = c.dir();
			length = straight.steps() * dir.stepLength();
			samples = Math.max(1, (int) Math.ceil(length / SAMPLE_SPACING));
			for (int i = 1; i <= samples; i++) {
				double steps = (double) straight.steps() * i / samples;
				if (!sample(c.x() + 0.5 + dir.dx * steps, c.z() + 0.5 + dir.dz * steps, length / samples, true))
					return -1;
			}
		} else {
			Move.Turn turn = (Move.Turn) move;
			Shape shape = CURVES[curve(c.dir(), turn)];
			length = shape.length;
			samples = shape.xs.length;
			for (int i = 0; i < samples; i++)
				if (!sample(c.x() + shape.xs[i], c.z() + shape.zs[i], length / samples, false))
					return -1;
			curve = w.curve(turn.radius());
		}
		return cost(length, samples) + curve;
	}

	/** Takes up the track at {@code from}, on its way to {@code to} where it has to be at {@code height}. */
	private void begin(Cursor from, double fromY, int fromKind, Cursor to, double height) {
		y = fromY;
		kind = fromKind;
		toX = to.x() + 0.5;
		toZ = to.z() + 0.5;
		toHeight = height;
		climbed = 0;
		works = 0;
		unreached = 0;
		wet = 0;
		deep = 0;
		low = 0;
		inVillage = 0;
		shortfall = shortfall(from.x() + 0.5, from.z() + 0.5);
	}

	/** What the stretch of {@code length} blocks costs that {@link #sample} has looked at in so many samples. */
	private double cost(double length, int samples) {
		return length + w.works() * (GradeLine.CLIMB * climbed + works) + (w.water() * wet + w.deepWater() * deep + w
			.lowGround() * low + w.village() * inVillage) * length / samples + w.unreached() * unreached;
	}

	/** By how much the track at (x, z) is off the heights from which the grade still reaches its end's. */
	private double shortfall(double x, double z) {
		return Math.max(0, Math.abs(y - toHeight) - reach(x, z));
	}

	/** How far the track's height can still change between (x, z) and its end. */
	private double reach(double x, double z) {
		double dx = Math.abs(toX - x);
		double dz = Math.abs(toZ - z);
		return ProfileBuilder.MAX_GRADE * (Math.max(dx, dz) + DIAGONAL_EXTRA * Math.min(dx, dz));
	}

	/**
	 * Takes the track on by {@code step} blocks to (x, z); false where that leaves the allowed region. Track that
	 * {@code climbs}, as it does on a straight, follows the ground while it runs on it and rises to the deck over
	 * water; in a tunnel and on a bridge over land it only makes for the height of its end.
	 */
	private boolean sample(double x, double z, double step, boolean climbs) {
		if (!region.allows(x, z))
			return false;
		if (villages.reach(x, z))
			inVillage++;
		int depth = terrain.approxWaterDepth(x, z);
		// water lies at sea level: between a wet node and a dry one the lattice's surface is neither's
		double surface = depth == 0 ? terrain.approxSurface(x, z) : seaLevel;
		if (climbs) {
			double target = depth == 0 ? surface : surface + (depth > DEEP_WATER ? LongSection.HIGH_BRIDGE_CLEARANCE
				: LongSection.WATER_CLEARANCE);
			if (kind != GradeLine.GROUND && (depth == 0 || target < y))
				target = target > y ? Math.max(y, Math.min(target, toHeight)) : Math.min(y, Math.max(target, toHeight));
			double reach = reach(x, z);
			target = Math.max(toHeight - reach, Math.min(toHeight + reach, target));
			double most = ProfileBuilder.MAX_GRADE * step;
			double rise = Math.max(-most, Math.min(most, target - y));
			y += rise;
			climbed += Math.abs(rise);
		}
		double left = shortfall(x, z);
		unreached += Math.max(0, left - shortfall);
		shortfall = left;
		int now = GradeLine.kind(y, surface, depth);
		if (depth > 0) {
			wet++;
			if (depth > DEEP_WATER)
				deep++;
		} else {
			if (surface <= seaLevel + LOW_GROUND)
				low++;
			works += GradeLine.block(now, y - surface) * step;
		}
		if (now != kind) {
			works += GradeLine.end(kind) + GradeLine.end(now);
			kind = now;
		}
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

	public static List<Move> mergeStraights(List<Move> moves) {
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
