package cz.brunty.railgen.client;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cz.brunty.railgen.debug.TrainShots;
import cz.brunty.railgen.trains.TrainService;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;

/**
 * A screenshot tour of what the generator built, for a client started by {@code ./gradlew runTour}: once in a world
 * it makes the player a spectator at noon in clear weather, hides the HUD, flies to each camera stop of the tour file
 * that {@code -Drailgen.devTour} names (lines of {@code name x y z yaw pitch}, the camera's eye and angles, as the
 * self test writes them), waits until the world around has arrived and been drawn, saves
 * {@code screenshots/tour-<index>-<name>.png} and quits. Screens that would wait for a click at an unattended start
 * are confirmed. A tour of the trains has the stops and the parade of {@link TrainShots} instead; a line
 * {@code !renew} has the network's trains taken away first and built again as they are designed now.
 */
final class DevTour {

	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");
	/** Ticks for the spectator mode, the time and the weather to take hold before the first stop. */
	private static final int SETTLE = 100;
	/** Ticks at a stop before the world around may count as drawn, and the longest wait for it. */
	private static final int MIN_WAIT = 60;
	private static final int MAX_WAIT = 600;
	/** Ticks the renderer must have had no sections left to compile before a shot. */
	private static final int QUIET = 20;
	/** Chunks around the camera, every way, that must have arrived before a shot. */
	private static final int NEAR = 8;
	/** Longest wait for the world to open. */
	private static final int MAX_START = 20 * 300;
	/** Buttons that let an unattended start go on: load without a backup, continue, proceed, yes. */
	private static final List<String> GO_ON = List.of("selectWorld.backupJoinSkipButton", "gui.continue", "gui.proceed",
		"gui.yes");

	/** Ticks the camera rides beside a running train before its shot. */
	private static final int RIDE = 60;
	/** Longest wait for a train to stand at a station, or to be on its way. */
	private static final int MAX_TRAIN_WAIT = 20 * 60 * 6;

	/** {@code train}: the mod's train whose design {@code view} places the camera in, or -1 for a camera in the world. */
	private record Stop(String name, double x, double y, double z, float yaw, float pitch, int train, double[] view,
		boolean moving) {}

	private static List<Stop> stops;
	/** Where the tour wants the parade of the trains built, or null. */
	private static BlockPos parade;
	/** Whether the tour wants the network's trains built anew, as they are designed now. */
	private static boolean renew;
	/** The stop being waited for; -1 while settling, {@code stops.size()} when done. */
	private static int stop = -1;
	private static int waited;
	private static int quiet;
	private static int starting;
	private static int timedOut;
	/** Ticks the current stop has waited for its train, and the stop the server last put the camera at a train for. */
	private static int trainWait;
	private static volatile int framed = -1;
	/** What the server last made of a stop at a train, and of which stop. */
	private static volatile TrainShots.Shot shot;
	private static volatile int shotOf = -1;
	/** Stops at a train that got no screenshot. */
	private static int skipped;

	private DevTour() {}

	static boolean enabled() {
		return System.getProperty("railgen.devTour") != null;
	}

	static void tick(Minecraft mc) {
		if (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null) {
			if (stops == null)
				waitForWorld(mc);
			return;
		}
		if (stops == null) {
			begin(mc);
			return;
		}
		if (mc.screen instanceof PauseScreen)
			mc.setScreen(null);
		mc.getToasts().clear();
		waited++;
		if (stop < 0) {
			if (waited >= SETTLE)
				go(mc, 0);
			return;
		}
		if (stop >= stops.size()) {
			// the last screenshot is written in the background
			if (waited >= 40)
				mc.stop();
			return;
		}
		Stop at = stops.get(stop);
		if (at.train() >= 0 && !atTrain(mc, at))
			return;
		if (at.moving())
			// the world beside a running train never comes to rest
			quiet = waited >= RIDE ? QUIET : 0;
		else
			quiet = waited >= MIN_WAIT && drawn(mc) ? quiet + 1 : 0;
		if (quiet < QUIET && waited < MAX_WAIT)
			return;
		if (quiet < QUIET) {
			timedOut++;
			LOGGER.warn("DevTour: {} not drawn completely after {} ticks", stops.get(stop).name(), waited);
		}
		int ticks = waited;
		Screenshot.grab(mc.gameDirectory, String.format(Locale.ROOT, "tour-%02d-%s.png", stop, stops.get(stop).name()),
			mc.getMainRenderTarget(), message -> LOGGER.info("DevTour: {} after {} ticks", message.getString(), ticks));
		go(mc, stop + 1);
	}

	/**
	 * Has the server put the camera at the stop's train: once for a train standing at a station, every tick beside a
	 * running one. False, and the stop's wait begins anew, until it has; a train that never comes is given up.
	 */
	private static boolean atTrain(Minecraft mc, Stop at) {
		if (framed == stop && !at.moving())
			return true;
		boolean hidden = TrainShots.Shot.HIDDEN == shot && shotOf == stop;
		// a running train comes out from behind what hides it
		if (hidden && !at.moving() || ++trainWait > MAX_TRAIN_WAIT) {
			LOGGER.warn(hidden ? "DevTour: the world hides train {} from {} and from every camera near it; no screenshot"
				: "DevTour: train {} was never where {} wants it; no screenshot", at.train(), at.name());
			skipped++;
			go(mc, stop + 1);
			return false;
		}
		int asked = stop;
		UUID id = mc.player.getUUID();
		IntegratedServer server = mc.getSingleplayerServer();
		server.execute(() -> {
			ServerPlayer player = server.getPlayerList().getPlayer(id);
			if (player == null)
				return;
			TrainShots.Shot result = TrainShots.frame(server.overworld(), player, at.train(), at.view(), at.moving());
			shot = result;
			shotOf = asked;
			if (result == TrainShots.Shot.FRAMED)
				framed = asked;
			else if (at.moving() && framed == asked)
				// the train slowed down or went behind something: the ride begins anew
				framed = -1;
		});
		if (framed != stop)
			waited = 0;
		return framed == stop;
	}

	private static void waitForWorld(Minecraft mc) {
		if (++starting > MAX_START) {
			LOGGER.error("DevTour: no world after {} seconds, giving up", MAX_START / 20);
			stops = List.of();
			mc.stop();
			return;
		}
		confirmStart(mc);
	}

	/** Clicks through the screens before the world: the accessibility onboarding, and prompts to go on. */
	static void confirmStart(Minecraft mc) {
		if (mc.screen instanceof AccessibilityOnboardingScreen onboarding) {
			LOGGER.info("DevTour: skipping the accessibility onboarding");
			onboarding.onClose();
			return;
		}
		if (mc.screen == null)
			return;
		for (GuiEventListener child : mc.screen.children())
			if (child instanceof Button button && GO_ON.stream().anyMatch(key -> button.getMessage().getString().equals(
				I18n.get(key)))) {
				LOGGER.info("DevTour: confirming \"{}\" with \"{}\"", mc.screen.getTitle().getString(), button
					.getMessage().getString());
				button.onPress();
				return;
			}
	}

	private static void begin(Minecraft mc) {
		Path file = Path.of(System.getProperty("railgen.devTour"));
		try {
			stops = read(file);
		} catch (IOException | RuntimeException e) {
			LOGGER.error("DevTour: cannot read the tour {}", file, e);
			stops = List.of();
			stop = 0;
			return;
		}
		LOGGER.info("DevTour: {} stops from {}", stops.size(), file);
		mc.options.hideGui = true;
		mc.options.pauseOnLostFocus = false;
		mc.options.renderDistance().set(16);
		mc.options.fov().set(70);
		mc.options.cloudStatus().set(CloudStatus.OFF);
		if (mc.screen != null)
			mc.setScreen(null);
		UUID id = mc.player.getUUID();
		IntegratedServer server = mc.getSingleplayerServer();
		server.execute(() -> {
			ServerPlayer player = server.getPlayerList().getPlayer(id);
			if (player != null)
				player.setGameMode(GameType.SPECTATOR);
			GameRules rules = server.getGameRules();
			rules.getRule(GameRules.RULE_DAYLIGHT).set(false, server);
			rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, server);
			rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
			ServerLevel level = server.overworld();
			level.setDayTime(6000);
			level.setWeatherParameters(1_000_000, 0, false, false);
			if (parade != null)
				TrainShots.parade(level, parade);
			if (renew)
				TrainService.renew(level);
		});
		waited = 0;
	}

	private static List<Stop> read(Path file) throws IOException {
		List<Stop> stops = new ArrayList<>();
		for (String line : Files.readAllLines(file)) {
			if (line.isBlank())
				continue;
			String[] f = line.trim().split("\\s+");
			if (f[0].equals("!parade"))
				parade = new BlockPos(Integer.parseInt(f[1]), Integer.parseInt(f[2]), Integer.parseInt(f[3]));
			else if (f[0].equals("!renew"))
				renew = true;
			else if (f[1].startsWith("@")) {
				double[] view = new double[6];
				for (int i = 0; i < view.length; i++)
					view[i] = Double.parseDouble(f[2 + i]);
				stops.add(new Stop(f[0], 0, 0, 0, 0, 0, Integer.parseInt(f[1].substring(1)), view, f.length > 8));
			} else
				stops.add(new Stop(f[0], Double.parseDouble(f[1]), Double.parseDouble(f[2]), Double.parseDouble(f[3]),
					Float.parseFloat(f[4]), Float.parseFloat(f[5]), -1, null, false));
		}
		return stops;
	}

	private static void go(Minecraft mc, int next) {
		stop = next;
		waited = 0;
		quiet = 0;
		trainWait = 0;
		IntegratedServer server = mc.getSingleplayerServer();
		if (next >= stops.size() || stops.get(next).train() < 0)
			server.execute(TrainShots::release);
		if (next >= stops.size()) {
			LOGGER.info("DevTour: done, {} screenshots in {}, {} of them before the world around was drawn; {} stops "
				+ "got none", stops.size() - skipped, mc.gameDirectory.toPath().resolve("screenshots").toAbsolutePath()
					.normalize(), timedOut, skipped);
			return;
		}
		Stop s = stops.get(next);
		if (s.train() >= 0)
			return;
		double feet = s.y() - mc.player.getEyeHeight();
		UUID id = mc.player.getUUID();
		server.execute(() -> {
			ServerPlayer player = server.getPlayerList().getPlayer(id);
			if (player != null)
				player.teleportTo(server.overworld(), s.x(), feet, s.z(), s.yaw(), s.pitch());
		});
	}

	/** Whether the player stands at the stop, the chunks around have arrived and the renderer has compiled them. */
	private static boolean drawn(Minecraft mc) {
		Stop s = stops.get(stop);
		if (s.train() < 0 && (Math.abs(mc.player.getX() - s.x()) > 0.5 || Math.abs(mc.player.getEyeY() - s.y()) > 0.5
			|| Math.abs(mc.player.getZ() - s.z()) > 0.5) || !mc.levelRenderer.hasRenderedAllSections())
			return false;
		ChunkPos at = mc.player.chunkPosition();
		for (int dx = -NEAR; dx <= NEAR; dx++)
			for (int dz = -NEAR; dz <= NEAR; dz++)
				if (!mc.level.getChunkSource().hasChunk(at.x + dx, at.z + dz))
					return false;
		return true;
	}
}
