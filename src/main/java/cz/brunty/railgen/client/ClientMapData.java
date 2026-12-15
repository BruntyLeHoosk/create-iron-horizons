package cz.brunty.railgen.client;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

import cz.brunty.railgen.network.MapRequest;
import cz.brunty.railgen.network.MapRoute;
import cz.brunty.railgen.network.MapStations;
import cz.brunty.railgen.network.MapStations.Station;
import cz.brunty.railgen.plan.Dir;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * What the client knows of the network: every station and route the server has sent this session. The map asks for
 * the cells around its view, and the server answers with what it has not sent yet. The client waits for a bounded
 * number of routes at a time, and what has not arrived after {@link #ANSWER_WITHIN_MS} is asked for again.
 */
public final class ClientMapData {

	/** The server answers within this unless it left the request out; then it is asked for again. */
	static final long ANSWER_WITHIN_MS = 30_000;

	private static final Map<Long, Station> stations = new HashMap<>();
	private static final Set<Long> knownCells = new HashSet<>();
	private static final Map<Long, MapRoute> routes = new HashMap<>();
	private static final Map<Long, Line> lines = new HashMap<>();
	private static final Set<Long> requestedCells = new HashSet<>();
	private static final Set<Long> requestedRoutes = new HashSet<>();
	/** Routes asked for that have not arrived yet. */
	private static final Set<Long> pending = new HashSet<>();
	private static final ArrayDeque<Asked> asked = new ArrayDeque<>();
	private static long sentAt;
	private static int version;

	/** A request: when it was sent, and the cells and routes it asked for first. */
	private record Asked(long at, long[] cells, long[] routes) {}

	/** A route that has a line, with the box of blocks the line lies in, so the map passes over it when off screen. */
	record Line(MapRoute route, int minX, int minZ, int maxX, int maxZ) {

		static Line of(MapRoute route) {
			int[] line = route.summary().line();
			int minX = Integer.MAX_VALUE;
			int minZ = Integer.MAX_VALUE;
			int maxX = Integer.MIN_VALUE;
			int maxZ = Integer.MIN_VALUE;
			for (int i = 0; i + 2 < line.length; i += 3) {
				minX = Math.min(minX, line[i]);
				maxX = Math.max(maxX, line[i]);
				minZ = Math.min(minZ, line[i + 1]);
				maxZ = Math.max(maxZ, line[i + 1]);
			}
			return new Line(route, minX, minZ, maxX, maxZ);
		}

		/** Whether the line comes within the box of world coordinates from (x0, z0) to (x1, z1). */
		boolean meets(double x0, double z0, double x1, double z1) {
			return maxX + 1 >= x0 && minX <= x1 && maxZ + 1 >= z0 && minZ <= z1;
		}
	}

	private ClientMapData() {}

	/**
	 * Asks for the square of cells {@code radius} around (cellX, cellZ) unless all of it was asked for before. True if
	 * it was; false if it is asked for now, or has to wait until fewer routes are on their way or the last request is
	 * not so recent.
	 */
	public static boolean request(int cellX, int cellZ, int radius) {
		long now = Util.getMillis();
		expire(now);
		List<Long> cells = new ArrayList<>();
		for (int x = cellX - radius; x <= cellX + radius; x++)
			for (int z = cellZ - radius; z <= cellZ + radius; z++)
				if (!requestedCells.contains(MapStations.cell(x, z)))
					cells.add(MapStations.cell(x, z));
		List<Long> fresh = new ArrayList<>();
		for (int[] key : MapRequest.routes(cellX, cellZ, radius)) {
			long route = MapRoute.key(key[0], key[1], key[2] == 1);
			if (!requestedRoutes.contains(route))
				fresh.add(route);
		}
		if (cells.isEmpty() && fresh.isEmpty())
			return true;
		if (pending.size() + fresh.size() > MapRequest.MAX_PENDING_ROUTES || now - sentAt < 1000 / MapRequest.MAX_PER_SECOND
			|| !serverHasMap())
			return false;
		requestedCells.addAll(cells);
		requestedRoutes.addAll(fresh);
		for (long route : fresh)
			if (!routes.containsKey(route))
				pending.add(route);
		asked.add(new Asked(now, cells.stream().mapToLong(Long::longValue).toArray(),
			fresh.stream().mapToLong(Long::longValue).toArray()));
		sentAt = now;
		PacketDistributor.sendToServer(new MapRequest(cellX, cellZ, radius));
		return false;
	}

	/**
	 * Squares of cells, as {cellX, cellZ, radius}, that together cover the cells from (x0, z0) to (x1, z1): one if it
	 * fits in a request, else squares of the largest radius from the corner on, the one nearest the middle first.
	 */
	static List<int[]> squares(int x0, int z0, int x1, int z1) {
		int span = Math.max(x1 - x0, z1 - z0) + 1;
		int side = 2 * MapRequest.MAX_RADIUS + 1;
		int midX = Math.floorDiv(x0 + x1, 2);
		int midZ = Math.floorDiv(z0 + z1, 2);
		if (span <= side)
			return List.of(new int[] { midX, midZ, Math.max(1, span / 2) });
		List<int[]> squares = new ArrayList<>();
		for (int x = x0; x <= x1; x += side)
			for (int z = z0; z <= z1; z += side)
				squares.add(new int[] { x + MapRequest.MAX_RADIUS, z + MapRequest.MAX_RADIUS, MapRequest.MAX_RADIUS });
		squares.sort(Comparator.comparingInt(q -> Math.max(Math.abs(q[0] - midX), Math.abs(q[1] - midZ))));
		return squares;
	}

	/** Forgets having asked for what has not arrived long after, so it is asked for again. */
	private static void expire(long now) {
		while (!asked.isEmpty() && now - asked.peek().at() > ANSWER_WITHIN_MS) {
			Asked a = asked.poll();
			for (long cell : a.cells())
				if (!knownCells.contains(cell))
					requestedCells.remove(cell);
			for (long route : a.routes())
				if (pending.remove(route))
					requestedRoutes.remove(route);
		}
	}

	/** Whether the server runs the mod, so it answers the map. */
	static boolean serverHasMap() {
		Minecraft minecraft = Minecraft.getInstance();
		return minecraft.getConnection() != null && minecraft.getConnection().hasChannel(MapRequest.TYPE);
	}

	static void accept(MapStations payload) {
		for (Station s : payload.stations()) {
			stations.put(MapStations.cell(s.cellX(), s.cellZ()), s);
			knownCells.add(MapStations.cell(s.cellX(), s.cellZ()));
		}
		knownCells.addAll(payload.emptyCells());
		version++;
	}

	static void accept(MapRoute route) {
		routes.put(route.key(), route);
		pending.remove(route.key());
		if (route.summary() != null)
			lines.put(route.key(), Line.of(route));
		else
			lines.remove(route.key());
		version++;
	}

	public static void clear() {
		stations.clear();
		knownCells.clear();
		routes.clear();
		lines.clear();
		requestedCells.clear();
		requestedRoutes.clear();
		pending.clear();
		asked.clear();
		sentAt = 0;
		version++;
	}

	/** Changes whenever something arrives, so the map knows to look again. */
	public static int version() {
		return version;
	}

	public static Collection<Station> stations() {
		return stations.values();
	}

	public static Station station(int cellX, int cellZ) {
		return stations.get(MapStations.cell(cellX, cellZ));
	}

	/** The routes received that have a line. */
	static Collection<Line> lines() {
		return lines.values();
	}

	/** Routes asked for that have not arrived yet, as keys of {@link MapRoute#key}. */
	public static Collection<Long> pendingRoutes() {
		return Collections.unmodifiableSet(pending);
	}

	/** Whether the route leaving the hub of cell (cellX, cellZ) towards {@code side} has been asked for. */
	public static boolean requested(int cellX, int cellZ, Dir side) {
		return requestedRoutes.contains(key(cellX, cellZ, side));
	}

	/** The route leaving the hub of cell (cellX, cellZ) towards {@code side} (N, E, S or W), or null if not here yet. */
	public static MapRoute route(int cellX, int cellZ, Dir side) {
		return routes.get(key(cellX, cellZ, side));
	}

	static long key(int cellX, int cellZ, Dir side) {
		return switch (side) {
		case E -> MapRoute.key(cellX, cellZ, true);
		case W -> MapRoute.key(cellX - 1, cellZ, true);
		case S -> MapRoute.key(cellX, cellZ, false);
		case N -> MapRoute.key(cellX, cellZ - 1, false);
		default -> throw new IllegalArgumentException(String.valueOf(side));
		};
	}

	/** A journey along the routes the client knows, with the length of each leg from hub to hub. */
	public record Journey(List<Station> stops, List<Integer> legs, Set<Long> routes) {
		public int length() {
			return legs.stream().mapToInt(Integer::intValue).sum();
		}

		public boolean stops(Station station) {
			return stops.contains(station);
		}
	}

	/**
	 * The shortest journey between two stations over the routes received so far, or null if they do not join. Legs are
	 * measured as {@code Journeys.find} on the server measures them, so the map and chat agree.
	 */
	public static Journey journey(Station from, Station to) {
		record Node(Station station, int distance) {}
		Map<Station, Integer> best = new HashMap<>();
		Map<Station, Station> previous = new HashMap<>();
		Map<Station, Integer> legTo = new HashMap<>();
		Map<Station, Long> routeTo = new HashMap<>();
		PriorityQueue<Node> open = new PriorityQueue<>((a, b) -> Integer.compare(a.distance, b.distance));
		open.add(new Node(from, 0));
		best.put(from, 0);
		while (!open.isEmpty()) {
			Node node = open.poll();
			if (node.distance > best.get(node.station))
				continue;
			if (node.station.equals(to))
				break;
			Station here = node.station;
			for (Dir side : new Dir[] { Dir.N, Dir.E, Dir.S, Dir.W }) {
				MapRoute route = route(here.cellX(), here.cellZ(), side);
				Station next = station(here.cellX() + side.dx, here.cellZ() + side.dz);
				if (route == null || route.summary() == null || next == null)
					continue;
				int leg = route.summary().length() + here.kind().portDistance(side)
					+ next.kind().portDistance(side.opposite());
				int distance = node.distance + leg;
				Integer known = best.get(next);
				if (known != null && known <= distance)
					continue;
				best.put(next, distance);
				previous.put(next, here);
				legTo.put(next, leg);
				routeTo.put(next, route.key());
				open.add(new Node(next, distance));
			}
		}
		if (!best.containsKey(to))
			return null;
		List<Station> stops = new ArrayList<>();
		List<Integer> legs = new ArrayList<>();
		Set<Long> used = new HashSet<>();
		for (Station s = to; s != null; s = previous.get(s)) {
			stops.add(s);
			if (previous.containsKey(s)) {
				legs.add(legTo.get(s));
				used.add(routeTo.get(s));
			}
		}
		Collections.reverse(stops);
		Collections.reverse(legs);
		return new Journey(List.copyOf(stops), List.copyOf(legs), Set.copyOf(used));
	}
}
