package cz.brunty.railgen.client;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import cz.brunty.railgen.network.MapRequest;
import cz.brunty.railgen.network.MapRoute;
import cz.brunty.railgen.network.MapStations;
import cz.brunty.railgen.network.MapStations.Station;
import cz.brunty.railgen.plan.Dir;
import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.plan.Journeys;
import cz.brunty.railgen.plan.NetworkPlan;
import cz.brunty.railgen.plan.PlanRules;
import cz.brunty.railgen.plan.Route;
import cz.brunty.railgen.plan.RouteSummary;
import cz.brunty.railgen.plan.SyntheticTerrain;

class ClientMapDataTest {

	/** The cells the server sends in these tests, as {minX, minZ, maxX, maxZ}. */
	private static final int[] AREA = { 0, 0, 2, 2 };
	private static final Dir[] SIDES = { Dir.N, Dir.E, Dir.S, Dir.W };

	private static NetworkPlan plan;
	private static List<Hub> hubs;

	@BeforeAll
	static void plan() {
		plan = new NetworkPlan(12345L, new SyntheticTerrain(24), PlanRules.NEWEST);
		hubs = new ArrayList<>();
		for (int cx = AREA[0]; cx <= AREA[2]; cx++)
			for (int cz = AREA[1]; cz <= AREA[3]; cz++)
				if (plan.hub(cx, cz) != null)
					hubs.add(plan.hub(cx, cz));
	}

	/** Gives the client the stations and routes of the area, as the server sends them. */
	private static void receive() {
		ClientMapData.accept(new MapStations(hubs.stream().map(Station::of).toList(), List.of()));
		for (int[] key : Journeys.routes(AREA)) {
			Route route = plan.route(key[0], key[1], key[2] == 1 ? Dir.E : Dir.S);
			ClientMapData.accept(new MapRoute(key[0], key[1], key[2] == 1, route == null ? null : RouteSummary.of(route)));
		}
	}

	@AfterEach
	void forget() {
		ClientMapData.clear();
	}

	@Test
	void eachSideFindsTheRouteThePlanLinksThere() {
		receive();
		int linked = 0;
		for (Hub hub : hubs)
			for (Dir side : SIDES) {
				int nx = hub.cellX() + side.dx;
				int nz = hub.cellZ() + side.dz;
				if (nx < AREA[0] || nx > AREA[2] || nz < AREA[1] || nz > AREA[3])
					continue;
				Route route = plan.link(hub.cellX(), hub.cellZ(), side);
				MapRoute received = ClientMapData.route(hub.cellX(), hub.cellZ(), side);
				assertNotNull(received, hub.name() + " " + side);
				if (route == null) {
					assertNull(received.summary(), hub.name() + " " + side);
					continue;
				}
				linked++;
				assertArrayEquals(RouteSummary.of(route).line(), received.summary().line(), hub.name() + " " + side);
			}
		assertTrue(linked > 0, "the area has routes");
	}

	@Test
	void theMapPlansTheSameJourneysAsChat() {
		receive();
		int found = 0;
		for (Hub from : hubs)
			for (Hub to : hubs) {
				Journeys.Journey server = Journeys.find(plan, from, to, AREA);
				ClientMapData.Journey client = ClientMapData.journey(Station.of(from), Station.of(to));
				String what = from.name() + " → " + to.name();
				if (server == null) {
					assertNull(client, what);
					continue;
				}
				assertNotNull(client, what);
				assertEquals(server.legs(), client.legs(), what);
				assertEquals(server.length(), client.length(), what);
				assertEquals(server.stops().stream().map(Station::of).toList(), client.stops(), what);
				if (server.stops().size() > 2)
					found++;
			}
		assertTrue(found > 0, "some journeys pass a station on the way");
	}

	@Test
	void squaresCoverTheViewNearestFirst() {
		for (int[] view : new int[][] { { 0, 0, 0, 0 }, { -2, 3, 1, 6 }, { -5, -5, 5, 5 }, { -11, -4, 9, 12 } }) {
			List<int[]> squares = ClientMapData.squares(view[0], view[1], view[2], view[3]);
			Set<Long> covered = new HashSet<>();
			for (int[] q : squares) {
				assertTrue(q[2] >= 1 && q[2] <= MapRequest.MAX_RADIUS, "radius " + q[2]);
				for (int x = q[0] - q[2]; x <= q[0] + q[2]; x++)
					for (int z = q[1] - q[2]; z <= q[1] + q[2]; z++)
						covered.add(MapStations.cell(x, z));
			}
			for (int x = view[0]; x <= view[2]; x++)
				for (int z = view[1]; z <= view[3]; z++)
					assertTrue(covered.contains(MapStations.cell(x, z)), "cell " + x + ", " + z);
			int midX = Math.floorDiv(view[0] + view[2], 2);
			int midZ = Math.floorDiv(view[1] + view[3], 2);
			for (int i = 1; i < squares.size(); i++)
				assertTrue(distance(squares.get(i - 1), midX, midZ) <= distance(squares.get(i), midX, midZ));
		}
	}

	private static int distance(int[] square, int x, int z) {
		return Math.max(Math.abs(square[0] - x), Math.abs(square[1] - z));
	}
}
