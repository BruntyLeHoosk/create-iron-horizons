package cz.brunty.railgen.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cz.brunty.railgen.network.MapStations.Station;
import cz.brunty.railgen.plan.Hub;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

/**
 * A development check of the map and the commands, for a client started with {@code -PdevShots}: once in a world it
 * runs the commands, opens the map, walks through selecting a station, a journey, the legend, zooming, searching and
 * following a train, saves a screenshot of each step into {@code screenshots/} and quits. Chat output lands in the log.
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

	private DevShots() {}

	static boolean enabled() {
		return System.getProperty("railgen.devShots") != null;
	}

	static void tick(Minecraft mc) {
		if (mc.player == null || mc.level == null)
			return;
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
			if ((ClientMapData.stations().isEmpty() || !ClientMapData.pendingRoutes().isEmpty()) && waited < MAX_WAIT) {
				waited += 20;
				step--;
				later(20);
				return;
			}
			LOGGER.info("DevShots: {} stations, {} routes, waited {} ticks", ClientMapData.stations().size(),
				ClientMapData.routes().size(), waited);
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
			later(1);
		}
		case 23 -> {
			mc.setScreen(null);
			command(mc, "railgen locate " + first.name());
			if (far != null)
				command(mc, "railgen route \"" + first.name() + "\" \"" + far.name() + "\"");
			command(mc, "railgen map " + (far != null ? far.name() : first.name()));
			later(100);
		}
		case 24 -> shot(mc, "07-map-command");
		case 25 -> {
			mc.setScreen(null);
			mc.options.chatVisibility().set(net.minecraft.world.entity.player.ChatVisiblity.FULL);
			later(10);
		}
		case 26 -> {
			mc.gui.getChat().clearMessages(false);
			command(mc, "railgen stations 1");
			command(mc, "railgen info");
			later(60);
		}
		case 27 -> {
			// the chat shows only recent lines for a while; open it to see them all
			mc.setScreen(new net.minecraft.client.gui.screens.ChatScreen(""));
			later(10);
		}
		case 28 -> shot(mc, "08-chat");
		case 29 -> {
			LOGGER.info("DevShots: done");
			mc.stop();
		}
		default -> {}
		}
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
