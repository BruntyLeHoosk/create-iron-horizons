package cz.brunty.railgen.trains;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import cz.brunty.railgen.plan.Dir;
import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.plan.HubPlan;
import cz.brunty.railgen.plan.Layout;
import cz.brunty.railgen.plan.NetworkPlan;
import cz.brunty.railgen.plan.Route;
import cz.brunty.railgen.query.NetworkQueries;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

/**
 * Picks the lines the trains run: stations in a row, each linked to the next by a route, the nearest to the world
 * spawn first. Lines never share a station, and so never a track either: Create trains do not wait for one another
 * without signals.
 */
public final class Lines {

	/** How many rings of cells around the spawn cell are searched. */
	static final int MAX_RING = 8;
	/** Stations of a regional train's line, and the fewest it makes do with where the network has no longer line. */
	static final int REGIONAL_STOPS = 3;
	static final int REGIONAL_MIN_STOPS = 2;
	/** Stations of the Colossus's line, and the fewest. */
	static final int COLOSSUS_STOPS = 5;
	static final int COLOSSUS_MIN_STOPS = 3;

	/** A station of a line: its name on the boards, where its block stands, and its cell. */
	public record Stop(String name, BlockPos station, int cellX, int cellZ) {
		public long cell() {
			return cellKey(cellX, cellZ);
		}

		/** The station of the same name for trains bound the other way. */
		public BlockPos reverse() {
			return station.west(HubPlan.StationSpot.REVERSE_OFFSET);
		}
	}

	/** The stops in the order the train calls at them, and the chunks holding the line's track and stations. */
	public record Line(boolean colossus, List<Stop> stops, Set<Long> trackChunks, Set<Long> stationChunks) {
		public long key() {
			return Lines.key(stops.getFirst().cell(), stops.getLast().cell());
		}
	}

	private Lines() {}

	public static long cellKey(int cx, int cz) {
		return ChunkPos.asLong(cx, cz);
	}

	/** Names a line apart from every other: the cell of its first stop and the cell of its last. */
	public static long key(long firstCell, long lastCell) {
		return firstCell * 31 + lastCell;
	}

	/**
	 * The line nearest to cell (scx, scz) for a regional train or for the Colossus that keeps clear of {@code
	 * usedCells} and is not one of {@code skippedLines}: as many stations as the train's line has, or fewer where the
	 * network near the spawn has no such line; null if none is found. Slow: it plans routes.
	 */
	public static Line find(NetworkPlan plan, int scx, int scz, boolean colossus, Set<Long> usedCells,
		Set<Long> skippedLines) {
		int most = colossus ? COLOSSUS_STOPS : REGIONAL_STOPS;
		int fewest = colossus ? COLOSSUS_MIN_STOPS : REGIONAL_MIN_STOPS;
		for (int stops = most; stops >= fewest; stops--)
			for (int ring = 0; ring <= MAX_RING; ring++)
				for (int dx = -ring; dx <= ring; dx++)
					for (int dz = -ring; dz <= ring; dz++) {
						if (Math.max(Math.abs(dx), Math.abs(dz)) != ring)
							continue;
						Hub first = usable(plan, scx + dx, scz + dz, usedCells);
						if (first == null)
							continue;
						List<Hub> hubs = new ArrayList<>(List.of(first));
						Line line = extend(plan, colossus, stops, hubs, new ArrayList<>(), usedCells, skippedLines);
						if (line != null)
							return line;
					}
		return null;
	}

	/**
	 * The first line of {@code stops} stations that goes on from {@code hubs}, keeping straight on where it can;
	 * {@code sides[i]} leads from {@code hubs[i]} to {@code hubs[i + 1]}.
	 */
	private static Line extend(NetworkPlan plan, boolean colossus, int stops, List<Hub> hubs, List<Dir> sides,
		Set<Long> used, Set<Long> skipped) {
		if (hubs.size() == stops) {
			Line line = line(plan, colossus, hubs, sides);
			return line != null && !skipped.contains(line.key()) ? line : null;
		}
		Hub last = hubs.getLast();
		for (Dir side : onwards(sides.isEmpty() ? null : sides.getLast())) {
			Hub next = linked(plan, last, side, used);
			if (next == null || hubs.stream().anyMatch(h -> h.cellX() == next.cellX() && h.cellZ() == next.cellZ()))
				continue;
			hubs.add(next);
			sides.add(side);
			Line line = extend(plan, colossus, stops, hubs, sides, used, skipped);
			if (line != null)
				return line;
			hubs.removeLast();
			sides.removeLast();
		}
		return null;
	}

	/** Straight on first, then round a corner; the way back leads to a station the line already has. */
	private static List<Dir> onwards(Dir previous) {
		List<Dir> sides = new ArrayList<>(List.of(NetworkQueries.SIDES));
		if (previous != null) {
			sides.remove(previous.opposite());
			sides.remove(previous);
			sides.addFirst(previous);
		}
		return sides;
	}

	/** The hub of cell (cx, cz) if it has a working station and no other line uses it. */
	private static Hub usable(NetworkPlan plan, int cx, int cz, Set<Long> used) {
		if (used.contains(cellKey(cx, cz)))
			return null;
		Hub hub = plan.hub(cx, cz);
		return hub == null || hub.kind() == Hub.Kind.ABANDONED ? null : hub;
	}

	/** The usable neighbour across {@code side} if a route joins the two. */
	private static Hub linked(NetworkPlan plan, Hub hub, Dir side, Set<Long> used) {
		if (plan.link(hub.cellX(), hub.cellZ(), side) == null)
			return null;
		return usable(plan, hub.cellX() + side.dx, hub.cellZ() + side.dz, used);
	}

	/** {@code sides[i]} leads from {@code hubs[i]} to {@code hubs[i + 1]}; null if a hub has no station after all. */
	private static Line line(NetworkPlan plan, boolean colossus, List<Hub> hubs, List<Dir> sides) {
		List<Stop> stops = new ArrayList<>();
		Set<Long> track = new LinkedHashSet<>();
		Set<Long> stations = new LinkedHashSet<>();
		for (Hub hub : hubs) {
			HubPlan hubPlan = plan.hubPlan(hub.cellX(), hub.cellZ());
			if (hubPlan == null)
				return null;
			HubPlan.StationSpot spot = mainLineStation(hubPlan);
			if (spot == null)
				return null;
			BlockPos pos = new BlockPos(spot.x(), spot.y(), spot.z());
			Stop stop = new Stop(spot.name(), pos, hub.cellX(), hub.cellZ());
			stops.add(stop);
			stations.add(ChunkPos.asLong(pos));
			stations.add(ChunkPos.asLong(stop.reverse()));
			for (Layout layout : hubPlan.paths())
				addChunks(track, layout);
		}
		for (int i = 0; i < sides.size(); i++) {
			Hub from = hubs.get(i);
			Route route = plan.link(from.cellX(), from.cellZ(), sides.get(i));
			if (route == null)
				return null;
			addChunks(track, route.layout());
		}
		return new Line(colossus, List.copyOf(stops), track, stations);
	}

	/** The station of the hub's main line, where both its trains and the generated platforms are. */
	static HubPlan.StationSpot mainLineStation(HubPlan hubPlan) {
		for (HubPlan.StationSpot spot : hubPlan.stations())
			if (spot.z() + spot.targetDz() == hubPlan.hub().z())
				return spot;
		return null;
	}

	private static void addChunks(Set<Long> chunks, Layout layout) {
		for (Layout.Block b : layout.blocks())
			for (int dx = -1; dx <= 1; dx++)
				for (int dz = -1; dz <= 1; dz++)
					chunks.add(ChunkPos.asLong((b.x() >> 4) + dx, (b.z() >> 4) + dz));
	}
}
