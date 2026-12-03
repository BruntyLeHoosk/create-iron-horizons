package cz.brunty.railgen.plan;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * The shortest way along the planned routes from one station to another. Routes join hubs of neighbouring cells only,
 * so the search stays within the cells spanned by both stations and a margin around them, where a detour can go round
 * a missing route.
 */
public final class Journeys {

	/** The search area is refused beyond this many cells: every route in it has to be planned. */
	public static final int MAX_CELLS = 400;

	private Journeys() {}

	/**
	 * A way from the first stop to the last; {@code legs.get(i)} is the rough length of track from stop i to stop
	 * i + 1, hub to hub.
	 */
	public record Journey(List<Hub> stops, List<Integer> legs) {
		public int length() {
			return legs.stream().mapToInt(Integer::intValue).sum();
		}
	}

	/** The cells to search between two stations, as {minX, minZ, maxX, maxZ}. */
	public static int[] area(Hub from, Hub to, int margin) {
		return new int[] { Math.min(from.cellX(), to.cellX()) - margin, Math.min(from.cellZ(), to.cellZ()) - margin,
			Math.max(from.cellX(), to.cellX()) + margin, Math.max(from.cellZ(), to.cellZ()) + margin };
	}

	public static int cells(int[] area) {
		return (area[2] - area[0] + 1) * (area[3] - area[1] + 1);
	}

	/**
	 * Every route inside {@code area}, as {cellX, cellZ, east ? 1 : 0}, for planning them all at once before a search.
	 */
	public static List<int[]> routes(int[] area) {
		List<int[]> keys = new ArrayList<>();
		for (int cx = area[0]; cx <= area[2]; cx++)
			for (int cz = area[1]; cz <= area[3]; cz++) {
				if (cx < area[2])
					keys.add(new int[] { cx, cz, 1 });
				if (cz < area[3])
					keys.add(new int[] { cx, cz, 0 });
			}
		return keys;
	}

	/** The shortest journey within {@code area}, or null when the routes there do not join the two stations. */
	public static Journey find(NetworkPlan plan, Hub from, Hub to, int[] area) {
		if (from.cellX() == to.cellX() && from.cellZ() == to.cellZ())
			return new Journey(List.of(from), List.of());
		record Node(Hub hub, int distance) {}
		Map<Long, Integer> best = new HashMap<>();
		Map<Long, Hub> previous = new HashMap<>();
		Map<Long, Integer> legTo = new HashMap<>();
		PriorityQueue<Node> open = new PriorityQueue<>((a, b) -> Integer.compare(a.distance, b.distance));
		open.add(new Node(from, 0));
		best.put(key(from), 0);
		while (!open.isEmpty()) {
			Node node = open.poll();
			Hub hub = node.hub;
			if (node.distance > best.get(key(hub)))
				continue;
			if (hub.cellX() == to.cellX() && hub.cellZ() == to.cellZ())
				break;
			for (Dir side : new Dir[] { Dir.N, Dir.E, Dir.S, Dir.W }) {
				int nx = hub.cellX() + side.dx;
				int nz = hub.cellZ() + side.dz;
				if (nx < area[0] || nx > area[2] || nz < area[1] || nz > area[3])
					continue;
				Route route = plan.link(hub.cellX(), hub.cellZ(), side);
				Hub next = route == null ? null : plan.hub(nx, nz);
				if (next == null)
					continue;
				int leg = RouteSummary.of(route).length() + hub.portDistance(side) + next.portDistance(side.opposite());
				int distance = node.distance + leg;
				Integer known = best.get(key(next));
				if (known != null && known <= distance)
					continue;
				best.put(key(next), distance);
				previous.put(key(next), hub);
				legTo.put(key(next), leg);
				open.add(new Node(next, distance));
			}
		}
		if (!best.containsKey(key(to)))
			return null;
		List<Hub> stops = new ArrayList<>();
		List<Integer> legs = new ArrayList<>();
		for (Hub h = to; h != null; h = previous.get(key(h))) {
			stops.add(h);
			if (previous.containsKey(key(h)))
				legs.add(legTo.get(key(h)));
		}
		Collections.reverse(stops);
		Collections.reverse(legs);
		return new Journey(List.copyOf(stops), List.copyOf(legs));
	}

	private static long key(Hub hub) {
		return ((long) hub.cellX() << 32) ^ (hub.cellZ() & 0xFFFFFFFFL);
	}
}
