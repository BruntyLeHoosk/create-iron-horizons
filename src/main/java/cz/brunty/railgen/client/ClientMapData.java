package cz.brunty.railgen.client;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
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
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * What the client knows of the network: every station and route the server has sent this session. The map asks for
 * the cells around its view, and the server answers with what it has not sent yet.
 */
public final class ClientMapData {

	private static final Map<Long, Station> stations = new HashMap<>();
	private static final Set<Long> knownCells = new HashSet<>();
	private static final Map<Long, MapRoute> routes = new HashMap<>();
	private static final Set<Long> requestedCells = new HashSet<>();
	private static final Set<Long> requestedRoutes = new HashSet<>();
	private static int version;

	private ClientMapData() {}

	/** Asks for the square of cells {@code radius} around (cellX, cellZ) unless all of it was asked for before. */
	public static void request(int cellX, int cellZ, int radius) {
		boolean covered = true;
		for (int x = cellX - radius; x <= cellX + radius && covered; x++)
			for (int z = cellZ - radius; z <= cellZ + radius && covered; z++)
				covered = requestedCells.contains(MapStations.cell(x, z));
		if (covered)
			return;
		for (int x = cellX - radius; x <= cellX + radius; x++)
			for (int z = cellZ - radius; z <= cellZ + radius; z++)
				requestedCells.add(MapStations.cell(x, z));
		for (int[] key : MapRequest.routes(cellX, cellZ, radius))
			requestedRoutes.add(MapRoute.key(key[0], key[1], key[2] == 1));
		PacketDistributor.sendToServer(new MapRequest(cellX, cellZ, radius));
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
		version++;
	}

	public static void clear() {
		stations.clear();
		knownCells.clear();
		routes.clear();
		requestedCells.clear();
		requestedRoutes.clear();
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

	public static Collection<MapRoute> routes() {
		return routes.values();
	}

	/** Routes asked for that have not arrived yet, as keys of {@link MapRoute#key}. */
	public static List<Long> pendingRoutes() {
		List<Long> pending = new ArrayList<>();
		for (long key : requestedRoutes)
			if (!routes.containsKey(key))
				pending.add(key);
		return pending;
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

	/** A journey along the routes the client knows, with the rough length of each leg from hub to hub. */
	public record Journey(List<Station> stops, List<Integer> legs, Set<Long> routes) {
		public int length() {
			return legs.stream().mapToInt(Integer::intValue).sum();
		}

		public boolean stops(Station station) {
			return stops.contains(station);
		}
	}

	/** The shortest journey between two stations over the routes received so far, or null if they do not join. */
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
				int leg = route.summary().length() + here.kind().halfX() + next.kind().halfX();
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
