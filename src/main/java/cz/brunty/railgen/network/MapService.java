package cz.brunty.railgen.network;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cz.brunty.railgen.plan.Dir;
import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.plan.NetworkPlan;
import cz.brunty.railgen.plan.Route;
import cz.brunty.railgen.plan.RouteSummary;
import cz.brunty.railgen.runtime.PlanAhead;
import cz.brunty.railgen.trains.TrainSnapshots;
import cz.brunty.railgen.world.Plans;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Answers the map's requests. Stations and routes are planned on the planning threads and sent as each is ready;
 * each player is sent every cell and route once, as the client keeps what it was sent.
 */
public final class MapService {

	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");
	/**
	 * How far from the player, in cells, the map may look: everything it shows has to be planned, a second or so per
	 * route, so a client cannot have the server plan the whole world.
	 */
	public static final int MAX_CELLS_AWAY = 32;

	/** Per player, on the server thread only. */
	private static final Map<UUID, Sent> sessions = new HashMap<>();

	private static final class Sent {
		final Set<Long> cells = new HashSet<>();
		final Set<Long> routes = new HashSet<>();
		long trainsSentAt = -MIN_TRAINS_INTERVAL_TICKS;
	}

	/** The map asks for the trains a few times a second; answering more often only costs the server. */
	private static final int MIN_TRAINS_INTERVAL_TICKS = 4;

	private MapService() {}

	static void onRequest(MapRequest request, IPayloadContext context) {
		if (!(context.player() instanceof ServerPlayer player))
			return;
		MinecraftServer server = player.getServer();
		if (server == null)
			return;
		// the network is in the overworld; from the nether it is looked at where the player would come out
		double scale = player.level().dimensionType().coordinateScale();
		int playerX = NetworkPlan.cellOf((int) Math.floor(player.getX() * scale));
		int playerZ = NetworkPlan.cellOf((int) Math.floor(player.getZ() * scale));
		if (Math.max(Math.abs(request.cellX() - playerX), Math.abs(request.cellZ() - playerZ)) > MAX_CELLS_AWAY)
			return;
		Sent sent = sessions.computeIfAbsent(player.getUUID(), id -> new Sent());
		NetworkPlan plan = Plans.get(server.overworld());
		if (plan == null)
			return;
		int radius = Math.max(0, Math.min(MapRequest.MAX_RADIUS, request.radius()));
		sendStations(server, player, sent, plan, request.cellX(), request.cellZ(), radius + 1);
		for (int[] key : MapRequest.routes(request.cellX(), request.cellZ(), radius)) {
			long id = MapRoute.key(key[0], key[1], key[2] == 1);
			if (!sent.routes.add(id))
				continue;
			Dir dir = key[2] == 1 ? Dir.E : Dir.S;
			CompletableFuture.supplyAsync(() -> plan.route(key[0], key[1], dir), PlanAhead.executor())
				.whenComplete((route, error) -> server.execute(() -> {
					if (error != null) {
						LOGGER.error("Could not plan a route for the map", error);
						return;
					}
					send(player, new MapRoute(key[0], key[1], key[2] == 1, summary(route)));
				}));
		}
	}

	static void onTrainsRequest(MapTrainsRequest request, IPayloadContext context) {
		if (!(context.player() instanceof ServerPlayer player) || player.getServer() == null)
			return;
		Sent sent = sessions.computeIfAbsent(player.getUUID(), id -> new Sent());
		long now = player.getServer().getTickCount();
		if (now - sent.trainsSentAt < MIN_TRAINS_INTERVAL_TICKS)
			return;
		sent.trainsSentAt = now;
		send(player, TrainSnapshots.of(player.getServer().overworld()));
	}

	private static RouteSummary summary(Route route) {
		return route == null ? null : RouteSummary.of(route);
	}

	private static void sendStations(MinecraftServer server, ServerPlayer player, Sent sent, NetworkPlan plan, int cx,
		int cz, int radius) {
		List<int[]> cells = new ArrayList<>();
		for (int x = cx - radius; x <= cx + radius; x++)
			for (int z = cz - radius; z <= cz + radius; z++)
				if (sent.cells.add(MapStations.cell(x, z)))
					cells.add(new int[] { x, z });
		if (cells.isEmpty())
			return;
		List<CompletableFuture<Hub>> hubs = new ArrayList<>();
		for (int[] c : cells)
			hubs.add(CompletableFuture.supplyAsync(() -> plan.hub(c[0], c[1]), PlanAhead.executor()));
		CompletableFuture.allOf(hubs.toArray(CompletableFuture[]::new)).whenComplete((v, error) -> server.execute(() -> {
			if (error != null) {
				LOGGER.error("Could not plan the stations for the map", error);
				return;
			}
			List<MapStations.Station> stations = new ArrayList<>();
			List<Long> empty = new ArrayList<>();
			for (int i = 0; i < cells.size(); i++) {
				Hub hub = hubs.get(i).join();
				if (hub != null)
					stations.add(MapStations.Station.of(hub));
				else
					empty.add(MapStations.cell(cells.get(i)[0], cells.get(i)[1]));
			}
			send(player, new MapStations(stations, empty));
		}));
	}

	private static void send(ServerPlayer player, net.minecraft.network.protocol.common.custom.CustomPacketPayload payload) {
		if (!player.hasDisconnected())
			PacketDistributor.sendToPlayer(player, payload);
	}

	public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
		sessions.remove(event.getEntity().getUUID());
	}

	public static void onServerStopped(ServerStoppedEvent event) {
		sessions.clear();
	}
}
