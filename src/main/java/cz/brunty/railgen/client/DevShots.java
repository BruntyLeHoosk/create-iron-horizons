package cz.brunty.railgen.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cz.brunty.railgen.network.MapStations.Station;
import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.plan.NetworkPlan;
import cz.brunty.railgen.plan.RouteSummary;
import cz.brunty.railgen.world.Plans;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.server.IntegratedServer;

/**
 * A development check of the map and the commands, for a client started with {@code -PdevShots}: once in a world it
 * runs the commands, opens the map, walks through selecting a station, a journey, the legend, zooming, searching,
 * following a train, a tunnel, the farthest zoom, searching the whole network and reopening the map, saves a
 * screenshot of each step into {@code screenshots/} and quits. Chat output lands in the log.
 */
final class DevShots {

	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");
	/** Longest wait for the server to plan what the map shows. */
	private static final int MAX_WAIT = 20 * 90;

	private static int tick = -1;
	private static int step;
	private static int next;
	private static int waited;
	private static Station first;
	private static Station far;
	/** A station the map has not loaded, to search the whole network for. */
	private static Hub farHub;
	private static int guiScale;

	private DevShots() {}

	static boolean enabled() {
		return System.getProperty("railgen.devShots") != null;
	}

	static void tick(Minecraft mc) {
		if (mc.player == null || mc.level == null) {
			DevTour.confirmStart(mc);
			return;
		}
		// the tutorial's hints would cover the map's top bar
		mc.getToasts().clear();
		tick++;
		if (tick < next)
			return;
		switch (step++) {
		case 0 -> {
			command(mc, "railgen help");
			command(mc, "railgen nearest");
			command(mc, "railgen stations 2");
			command(mc, "railgen info");
			later(60);
		}
		case 1 -> {
			mc.setScreen(RailwayMapScreen.atPlayer());
			later(40);
		}
		case 2 -> {
			// wait until the server has planned the lines around
			int ticks = waited;
			if (stay(!ClientMapData.stations().isEmpty() && ClientMapData.pendingRoutes().isEmpty(), 20))
				return;
			LOGGER.info("DevShots: {} stations, {} lines, waited {} ticks", ClientMapData.stations().size(),
				ClientMapData.lines().size(), ticks);
			later(10);
		}
		case 3 -> shot(mc, "01-overview");
		case 4 -> {
			List<Station> stations = new ArrayList<>(ClientMapData.stations());
			double px = mc.player.getX();
			double pz = mc.player.getZ();
			stations.sort(Comparator.comparingDouble(s -> Math.hypot(s.x() - px, s.z() - pz)));
			first = stations.stream().filter(s -> s.kind() != Hub.Kind.ABANDONED).findFirst().orElse(stations.getFirst());
			far = null;
			ClientMapData.Journey best = null;
			for (Station s : stations) {
				ClientMapData.Journey j = ClientMapData.journey(first, s);
				if (j != null && (best == null || j.stops().size() > best.stops().size())) {
					best = j;
					far = s;
				}
			}
			map(mc).devSelect(first);
			later(10);
		}
		case 5 -> shot(mc, "02-selected");
		case 6 -> {
			if (far != null && !far.equals(first))
				map(mc).devJourney(first, far);
			later(10);
		}
		case 7 -> shot(mc, "03-journey");
		case 8 -> {
			map(mc).devLegend(true);
			later(10);
		}
		case 9 -> shot(mc, "04-legend");
		case 10 -> {
			map(mc).devLegend(false);
			map(mc).devSelect(first);
			map(mc).devZoom(0.9);
			later(10);
		}
		case 11 -> shot(mc, "05-zoom");
		case 12 -> {
			map(mc).devZoom(0.2);
			map(mc).devSearch(first.name().substring(0, Math.min(3, first.name().length())));
			later(10);
		}
		case 13 -> shot(mc, "06-search");
		case 14 -> {
			map(mc).devSearch("");
			map(mc).devHover(first);
			later(10);
		}
		case 15 -> shot(mc, "06b-tooltip-station");
		case 16 -> {
			map(mc).devHoverRoute();
			later(10);
		}
		case 17 -> shot(mc, "06c-tooltip-route");
		case 18 -> {
			map(mc).devHover(null);
			// the trains need their lines generated first; on a world without them this shows the map only
			if (!map(mc).devFollowTrain())
				LOGGER.info("DevShots: no train to follow");
			later(40);
		}
		case 19 -> shot(mc, "06d-train");
		case 20 -> {
			map(mc).devHoverFollowed();
			later(5);
		}
		case 21 -> shot(mc, "06e-train-tooltip");
		case 22 -> {
			map(mc).devHover(null);
			double[] tunnel = tunnel();
			if (tunnel != null) {
				map(mc).devCentre(tunnel[0], tunnel[1]);
				map(mc).devZoom(0.8);
			} else
				LOGGER.info("DevShots: no tunnel on the map");
			later(10);
		}
		case 23 -> shot(mc, "06f-tunnel");
		case 24 -> {
			// the farthest zoom at the smallest interface shows the most, more than one request covers
			guiScale = mc.options.guiScale().get();
			mc.options.guiScale().set(1);
			mc.resizeDisplay();
			map(mc).devSelect(null);
			map(mc).devCentre(mc.player.getX(), mc.player.getZ());
			map(mc).devZoom(0);
			later(4);
		}
		// the squares around the first ones are asked for as those arrive, their lines dotted until then
		case 25 -> shot(mc, "06g-zoomed-out-loading");
		case 26 -> {
			if (stay(ClientMapData.pendingRoutes().isEmpty(), 20))
				return;
			later(10);
		}
		case 27 -> shot(mc, "06h-zoomed-out");
		case 28 -> {
			mc.options.guiScale().set(guiScale);
			mc.resizeDisplay();
			map(mc).devSelect(first);
			later(4);
		}
		case 29 -> {
			farHub = farHub(mc);
			if (farHub == null)
				LOGGER.info("DevShots: no station beyond the loaded map");
			map(mc).devSearch(farHub == null ? "Nowhere" : farHub.name());
			later(10);
		}
		case 30 -> shot(mc, "06i-search-network");
		case 31 -> {
			map(mc).devSearchNetwork();
			later(2);
		}
		case 32 -> {
			Station selected = map(mc).devSelected();
			if (stay(farHub == null || selected != null && selected.name().equals(farHub.name()), 2))
				return;
			later(1);
		}
		// straight after the jump the lines around are still being planned
		case 33 -> shot(mc, "06j-found");
		case 34 -> {
			if (stay(ClientMapData.pendingRoutes().isEmpty(), 20))
				return;
			later(10);
		}
		case 35 -> shot(mc, "06k-found-loaded");
		case 36 -> {
			map(mc).devLegend(true);
			mc.setScreen(null);
			later(10);
		}
		case 37 -> {
			mc.setScreen(RailwayMapScreen.atPlayer());
			later(10);
		}
		// zoom, legend and selection as left, centred on the player
		case 38 -> shot(mc, "06l-reopened");
		case 39 -> {
			map(mc).devLegend(false);
			later(1);
		}
		case 40 -> {
			mc.setScreen(null);
			command(mc, "railgen locate " + first.name());
			if (far != null)
				command(mc, "railgen route \"" + first.name() + "\" \"" + far.name() + "\"");
			command(mc, "railgen map " + (far != null ? far.name() : first.name()));
			later(100);
		}
		case 41 -> shot(mc, "07-map-command");
		case 42 -> {
			mc.setScreen(null);
			mc.options.chatVisibility().set(net.minecraft.world.entity.player.ChatVisiblity.FULL);
			later(10);
		}
		case 43 -> {
			mc.gui.getChat().clearMessages(false);
			command(mc, "railgen stations 1");
			command(mc, "railgen info");
			later(60);
		}
		case 44 -> {
			// the chat shows only recent lines for a while; open it to see them all
			mc.setScreen(new net.minecraft.client.gui.screens.ChatScreen(""));
			later(10);
		}
		case 45 -> shot(mc, "08-chat");
		case 46 -> {
			LOGGER.info("DevShots: done");
			mc.stop();
		}
		default -> {}
		}
	}

	/**
	 * Whether to stay at this step, looking again in {@code every} ticks: until {@code done}, but no longer than
	 * {@link #MAX_WAIT}.
	 */
	private static boolean stay(boolean done, int every) {
		if (!done && waited < MAX_WAIT) {
			waited += every;
			step--;
			later(every);
			return true;
		}
		waited = 0;
		return false;
	}

	/** The middle of the longest tunnelled stretch of the lines received, or null if there is none. */
	private static double[] tunnel() {
		double[] best = null;
		double longest = 0;
		for (ClientMapData.Line l : ClientMapData.lines()) {
			int[] line = l.route().summary().line();
			for (int i = 0; i + 5 < line.length; i += 3) {
				double length = Math.hypot(line[i + 3] - line[i], line[i + 4] - line[i + 1]);
				if (line[i + 2] == RouteSummary.TUNNEL && length > longest) {
					longest = length;
					best = new double[] { (line[i] + line[i + 3]) / 2.0, (line[i + 1] + line[i + 4]) / 2.0 };
				}
			}
		}
		return best;
	}

	/** A station a good way east of the player that the map has not loaded, from the server's plan. */
	private static Hub farHub(Minecraft mc) {
		IntegratedServer server = mc.getSingleplayerServer();
		NetworkPlan plan = server == null ? null : Plans.get(server.overworld());
		if (plan == null)
			return null;
		int cx = NetworkPlan.cellOf(mc.player.getBlockX());
		int cz = NetworkPlan.cellOf(mc.player.getBlockZ());
		for (int dx = 14; dx <= 24; dx++)
			for (int dz = -2; dz <= 2; dz++) {
				Hub hub = plan.hub(cx + dx, cz + dz);
				if (hub != null && hub.kind() != Hub.Kind.ABANDONED && ClientMapData.station(cx + dx, cz + dz) == null)
					return hub;
			}
		return null;
	}

	private static RailwayMapScreen map(Minecraft mc) {
		if (mc.screen instanceof RailwayMapScreen screen)
			return screen;
		RailwayMapScreen screen = RailwayMapScreen.atPlayer();
		mc.setScreen(screen);
		return screen;
	}

	private static void command(Minecraft mc, String command) {
		LOGGER.info("DevShots: /{}", command);
		mc.player.connection.sendCommand(command);
	}

	private static void shot(Minecraft mc, String name) {
		Screenshot.grab(mc.gameDirectory, "railgen-" + name + ".png", mc.getMainRenderTarget(),
			message -> LOGGER.info("DevShots: {}", message.getString()));
		later(10);
	}

	private static void later(int ticks) {
		next = tick + ticks;
	}
}
