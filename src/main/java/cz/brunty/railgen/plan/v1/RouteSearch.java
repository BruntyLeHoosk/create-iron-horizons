package cz.brunty.railgen.plan.v1;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

import cz.brunty.railgen.plan.Cursor;
import cz.brunty.railgen.plan.Dir;
import cz.brunty.railgen.plan.Geometry;
import cz.brunty.railgen.plan.Move;
import cz.brunty.railgen.plan.Region;
import cz.brunty.railgen.plan.TerrainCache;

/**
 * Finds a sequence of {@link Move}s from one cursor to another. A weighted A* over long moves follows the terrain
 * (cheap where flat and dry), then a Dijkstra over single blocks lands exactly on the target cursor.
 */
final class RouteSearch {

	static final int DEEP_WATER = 6;
	static final int MAX_EXPANSIONS = 120_000;
	static final double GOAL_RADIUS = 48;
	static final int MAX_FINISH_ATTEMPTS = 6;
	static final int FINISH_WINDOW = 56;
	static final int MAX_FINISH_STATES = 150_000;
	static final double FINISH_TURN_COST = 4.0;

	private static final Move[] FINISH_MOVES = {
		new Move.Straight(1),
		new Move.Turn(1, Move.Radius.SMALL), new Move.Turn(-1, Move.Radius.SMALL),
		new Move.Turn(1, Move.Radius.MEDIUM), new Move.Turn(-1, Move.Radius.MEDIUM),
		new Move.Turn(1, Move.Radius.LARGE), new Move.Turn(-1, Move.Radius.LARGE),
	};

	private RouteSearch() {}

	private record Node(Cursor cursor, double g, double f, Node parent, Move move) {}

	/** Costs per block of climbing, of bridging water and of deep water on top, per curve, and the A* greed. */
	record Weights(double slope, double water, double deepWater, double turn, double heuristic) {}

	/** Prefers going around hills and lakes. */
	static final Weights CAREFUL = new Weights(2.0, 2.0, 3.0, 6.0, 2.2);
	/** Used when the careful search runs out of work, typically where a lake has to be crossed. */
	static final Weights DIRECT = new Weights(1.0, 0.5, 0.5, 4.0, 4.0);

	/** Moves from the start exactly to the goal, or null with statistics explaining the failure. */
	public record Result(List<Move> moves, int expansions, int finishAttempts, double closest) {
		public String describe() {
			return expansions + " expansions, " + finishAttempts + " finishing attempts, closest " + Math.round(closest)
				+ " blocks from the goal";
		}
	}

	public static Result find(Cursor start, Cursor goal, Region region, TerrainCache terrain) {
		Result careful = find(start, goal, region, terrain, CAREFUL);
		if (careful.moves() != null)
			return careful;
		Result direct = find(start, goal, region, terrain, DIRECT);
		return direct.moves() != null ? direct
			: new Result(null, careful.expansions() + direct.expansions(),
				careful.finishAttempts() + direct.finishAttempts(), Math.min(careful.closest(), direct.closest()));
	}

	static Result find(Cursor start, Cursor goal, Region region, TerrainCache terrain, Weights w) {
		PriorityQueue<Node> open = new PriorityQueue<>((a, b) -> Double.compare(a.f, b.f));
		Map<Long, Double> best = new HashMap<>();
		open.add(new Node(start, 0, w.heuristic() * heuristic(start, goal), null, null));
		best.put(coarseKey(start), 0d);
		int expansions = 0;
		int finishAttempts = 0;
		double closest = Double.MAX_VALUE;

		while (!open.isEmpty() && expansions < MAX_EXPANSIONS) {
			Node node = open.poll();
			Double known = best.get(coarseKey(node.cursor));
			if (known != null && known < node.g)
				continue;
			expansions++;

			Cursor c = node.cursor;
			closest = Math.min(closest, c.distanceTo(goal.x(), goal.z()));
			if (finishAttempts < MAX_FINISH_ATTEMPTS && c.distanceTo(goal.x(), goal.z()) <= GOAL_RADIUS
				&& Math.abs(c.dir().stepsTo(goal.dir())) <= 2) {
				finishAttempts++;
				List<Move> tail = finish(c, goal, region);
				if (tail != null) {
					List<Move> moves = reconstruct(node);
					moves.addAll(tail);
					return new Result(mergeStraights(moves), expansions, finishAttempts, 0);
				}
				if (finishAttempts == MAX_FINISH_ATTEMPTS)
					break;
			}

			for (Move move : macroMoves(c.dir())) {
				double cost = evaluate(c, move, region, terrain, w);
				if (cost < 0)
					continue;
				Cursor next = c.advance(move);
				double g = node.g + cost;
				long key = coarseKey(next);
				Double prev = best.get(key);
				if (prev != null && prev <= g)
					continue;
				best.put(key, g);
				open.add(new Node(next, g, g + w.heuristic() * heuristic(next, goal), node, move));
			}
		}
		return new Result(null, expansions, finishAttempts, closest);
	}

	private static Move[] macroMoves(Dir dir) {
		int longSteps = dir.diagonal() ? 11 : 16;
		int shortSteps = dir.diagonal() ? 6 : 8;
		return new Move[] {
			new Move.Straight(longSteps), new Move.Straight(shortSteps),
			new Move.Turn(1, Move.Radius.LARGE), new Move.Turn(-1, Move.Radius.LARGE)
		};
	}

	private static double heuristic(Cursor c, Cursor goal) {
		return c.distanceTo(goal.x(), goal.z());
	}

	private static long coarseKey(Cursor c) {
		return (((long) (c.x() >> 3) & 0x7FFFFFL) << 26) | (((long) (c.z() >> 3) & 0x7FFFFFL) << 3) | c.dir().ordinal();
	}

	private static long exactKey(int x, int z, Dir dir) {
		return (((long) x) << 35) ^ (((long) z & 0xFFFFFFFFL) << 3) ^ dir.ordinal();
	}

	/** Cost of a move, or -1 when it leaves the allowed region. */
	static double evaluate(Cursor c, Move move, Region region, TerrainCache terrain, Weights w) {
		double[] acc = new double[4]; // slope, water, deep water, invalid flag
		double[] prev = { terrain.approxSurface(c.x() + 0.5, c.z() + 0.5) };
		Geometry.samples(c, move, 2.0, (x, z, arc) -> {
			if (acc[3] != 0)
				return;
			if (!region.allows(x, z)) {
				acc[3] = 1;
				return;
			}
			double h = terrain.approxSurface(x, z);
			acc[0] += Math.abs(h - prev[0]);
			prev[0] = h;
			int depth = terrain.approxWaterDepth(x, z);
			if (depth > 0)
				acc[1] += 2;
			if (depth > DEEP_WATER)
				acc[2] += 2;
		});
		if (acc[3] != 0)
			return -1;
		double cost = Geometry.length(c, move) + w.slope() * acc[0] + w.water() * acc[1] + w.deepWater() * acc[2];
		if (move instanceof Move.Turn)
			cost += w.turn();
		return cost;
	}

	private record FinishNode(Cursor cursor, double g, FinishNode parent, Move move) {}

	/** Shortest sequence of small moves from {@code from} landing exactly on {@code goal}, or null. */
	static List<Move> finish(Cursor from, Cursor goal, Region region) {
		int minX = Math.min(from.x(), goal.x()) - FINISH_WINDOW;
		int maxX = Math.max(from.x(), goal.x()) + FINISH_WINDOW;
		int minZ = Math.min(from.z(), goal.z()) - FINISH_WINDOW;
		int maxZ = Math.max(from.z(), goal.z()) + FINISH_WINDOW;

		PriorityQueue<FinishNode> open = new PriorityQueue<>((a, b) -> Double.compare(a.g, b.g));
		Map<Long, Double> best = new HashMap<>();
		open.add(new FinishNode(from, 0, null, null));
		best.put(exactKey(from.x(), from.z(), from.dir()), 0d);

		while (!open.isEmpty()) {
			FinishNode node = open.poll();
			Cursor c = node.cursor;
			Double known = best.get(exactKey(c.x(), c.z(), c.dir()));
			if (known != null && known < node.g)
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
				if (!fits(c, move, region))
					continue;
				double g = node.g + Geometry.length(c, move) + (move instanceof Move.Turn ? FINISH_TURN_COST : 0);
				long key = exactKey(next.x(), next.z(), next.dir());
				Double prev = best.get(key);
				if (prev != null && prev <= g)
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
