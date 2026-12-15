package cz.brunty.railgen.query;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

import cz.brunty.railgen.plan.Dir;
import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.plan.Journeys;
import cz.brunty.railgen.plan.NetworkPlan;
import cz.brunty.railgen.plan.Route;
import cz.brunty.railgen.plan.RouteSummary;
import cz.brunty.railgen.runtime.PlanAhead;

/**
 * Questions about the planned network for commands and the map, answered on the planning threads: planning samples
 * the terrain generator, a route can take a second, and the server thread must never wait for that.
 */
public final class NetworkQueries {

	/** How many name cycles (48 by 36 cells) around the asker a station name is looked for. */
	private static final int LOCATE_CYCLES = 1;
	/** The four sides a hub can have lines on, in the order they are listed. */
	public static final Dir[] SIDES = { Dir.N, Dir.E, Dir.S, Dir.W };

	private NetworkQueries() {}

	private static Executor executor() {
		return PlanAhead.executor();
	}

	/** The stations of the square of cells {@code radius} around cell (cx, cz), nearest to (x, z) first. */
	public static CompletableFuture<List<Hub>> stationsAround(NetworkPlan plan, double x, double z, int radius) {
		int cx = NetworkPlan.cellOf((int) Math.floor(x));
		int cz = NetworkPlan.cellOf((int) Math.floor(z));
		List<CompletableFuture<Hub>> futures = new ArrayList<>();
		for (int dx = -radius; dx <= radius; dx++)
			for (int dz = -radius; dz <= radius; dz++) {
				int hx = cx + dx;
				int hz = cz + dz;
				futures.add(CompletableFuture.supplyAsync(() -> plan.hub(hx, hz), executor()));
			}
		return CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).thenApply(v -> {
			List<Hub> hubs = new ArrayList<>();
			for (CompletableFuture<Hub> f : futures)
				if (f.join() != null)
					hubs.add(f.join());
			hubs.sort(Comparator.comparingDouble(h -> distance(h, x, z)));
			return hubs;
		});
	}

	/** The stations at most {@code blocks} from (x, z), nearest first. */
	public static CompletableFuture<List<Hub>> stationsWithin(NetworkPlan plan, double x, double z, double blocks) {
		return stationsAround(plan, x, z, (int) Math.ceil(blocks / NetworkPlan.CELL)).thenApply(hubs -> hubs.stream()
			.filter(hub -> distance(hub, x, z) <= blocks).toList());
	}

	/** The station called {@code name} nearest to (x, z); the future holds null if there is none. */
	public static CompletableFuture<Hub> locate(NetworkPlan plan, String name, double x, double z) {
		return CompletableFuture.supplyAsync(() -> plan.locate(name, NetworkPlan.cellOf((int) Math.floor(x)),
			NetworkPlan.cellOf((int) Math.floor(z)), LOCATE_CYCLES), executor());
	}

	/** The lines leaving a hub on each side: a summary of the route, or empty where there is none. */
	public static CompletableFuture<Map<Dir, Optional<RouteSummary>>> lines(NetworkPlan plan, Hub hub) {
		Map<Dir, CompletableFuture<Optional<RouteSummary>>> futures = new EnumMap<>(Dir.class);
		for (Dir side : SIDES)
			futures.put(side, CompletableFuture.supplyAsync(() -> {
				Route route = plan.link(hub.cellX(), hub.cellZ(), side);
				return Optional.ofNullable(route).map(RouteSummary::of);
			}, executor()));
		return CompletableFuture.allOf(futures.values().toArray(CompletableFuture[]::new)).thenApply(v -> {
			Map<Dir, Optional<RouteSummary>> lines = new EnumMap<>(Dir.class);
			futures.forEach((side, f) -> lines.put(side, f.join()));
			return lines;
		});
	}

	/** The neighbouring hub across {@code side}, or null. */
	public static Hub neighbour(NetworkPlan plan, Hub hub, Dir side) {
		return plan.hub(hub.cellX() + side.dx, hub.cellZ() + side.dz);
	}

	/** Margins in cells around the two stations searched in turn: a missing route may need a wide detour. */
	private static final int[] MARGINS = { 1, 2, 4 };

	/**
	 * The shortest journey between two stations. Every route in the search area is planned at once, on the planning
	 * threads, before the search, and the area widens when no way is found; the future fails with {@link TooFar} beyond
	 * {@link Journeys#MAX_CELLS} and holds null where no way joins them. The wider searches stay on the threads of the
	 * world that asked: once it has stopped, they fail.
	 */
	public static CompletableFuture<Journeys.Journey> journey(NetworkPlan plan, Hub from, Hub to) {
		if (Journeys.cells(Journeys.area(from, to, MARGINS[0])) > Journeys.MAX_CELLS)
			return CompletableFuture.failedFuture(new TooFar());
		return journey(plan, from, to, 0, executor());
	}

	private static CompletableFuture<Journeys.Journey> journey(NetworkPlan plan, Hub from, Hub to, int attempt,
		Executor executor) {
		int[] area = Journeys.area(from, to, MARGINS[attempt]);
		if (Journeys.cells(area) > Journeys.MAX_CELLS)
			return CompletableFuture.completedFuture(null);
		List<CompletableFuture<Route>> routes = new ArrayList<>();
		for (int[] key : Journeys.routes(area))
			routes.add(CompletableFuture.supplyAsync(() -> plan.route(key[0], key[1], key[2] == 1 ? Dir.E : Dir.S),
				executor));
		return CompletableFuture.allOf(routes.toArray(CompletableFuture[]::new))
			.thenApplyAsync(v -> Journeys.find(plan, from, to, area), executor)
			.thenCompose(found -> found != null || attempt + 1 == MARGINS.length ? CompletableFuture.completedFuture(found)
				: journey(plan, from, to, attempt + 1, executor));
	}

	/** Thrown into a journey's future when the two stations are too far apart to plan everything between them. */
	public static final class TooFar extends RuntimeException {
		TooFar() {
			super(null, null, false, false);
		}
	}

	/** Names of the stations around (x, z), for completing commands. */
	public static CompletableFuture<List<String>> namesAround(NetworkPlan plan, double x, double z, int radius) {
		return stationsAround(plan, x, z, radius).thenApply(hubs -> hubs.stream().map(Hub::name).toList());
	}

	public static double distance(Hub hub, double x, double z) {
		return Math.hypot(hub.x() + 0.5 - x, hub.z() + 0.5 - z);
	}

	/**
	 * Where a visitor stands at a station: on the platform beside the main line, a block above it. Freight yards have
	 * their platform on the north side, every other station on the south side.
	 */
	public static double[] platform(Hub hub) {
		return platform(hub.x(), hub.y(), hub.z(), hub.kind());
	}

	/** {@link #platform(Hub)} of a station known only by its centre and kind, as the map knows it. */
	public static double[] platform(int x, int y, int z, Hub.Kind kind) {
		int side = kind == Hub.Kind.FREIGHT ? -3 : 3;
		return new double[] { x + 0.5, y + 1, z + side + 0.5 };
	}
}
