package cz.brunty.railgen.client;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.mojang.blaze3d.platform.NativeImage;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;

import cz.brunty.railgen.CreateRailgen;
import cz.brunty.railgen.RailgenConfig;
import net.caffeinemc.mods.sodium.client.util.FlawlessFrames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Films the shots of the file {@code -Drailgen.film} names into {@code film/<index>-<name>.mp4} of the game
 * directory, through ffmpeg, and quits. The film's lines:
 * <ul>
 * <li>{@code time <ticks>}, {@code dwell <seconds>}, {@code rate <ticks a second>}: the time of day, how long the
 * trains stand at stations, and how slowly the game runs while a shot rolls, so that every frame is drawn;</li>
 * <li>{@code shot <name> <seconds> [train <x> <y> <z> <lead>]}: a shot that waits, with train, until the head of a
 * running train coming nearer would reach the point in {@code lead} seconds at its present speed;</li>
 * <li>{@code map <name> <seconds>}: a shot of the railway map;</li>
 * <li>keys of the shot above, spread evenly over its length: {@code x y z yaw pitch} or {@code x y z tx ty tz}, the
 * camera's eye and its angles or the point it looks at; {@code x z pixelsPerBlock} on the map.</li>
 * </ul>
 * The camera runs a Catmull-Rom spline through the keys. A frame is taken whenever the game has gone on by a thirtieth
 * of a second since the last, and the camera stands where the spline has it at the game's time of that frame.
 */
@Mod(value = CreateRailgen.MOD_ID, dist = Dist.CLIENT)
public final class PromoFilm {

	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");
	private static final int FPS = 30;
	/** Ticks the world gets before the first shot, and at a key while being drawn: at least, and at most. */
	private static final int SETTLE = 100;
	private static final int MIN_WAIT = 40;
	private static final int MAX_WAIT = 20 * 40;
	private static final int MAP_WAIT = 20 * 10;
	/** Chunks around the camera, every way, that must have arrived before it may go on. */
	private static final int NEAR = 6;
	/** Blocks between the places the camera visits before a shot, so that the land along it is there. */
	private static final double SCOUT_STEP = 40;
	/** Longest wait for a train. */
	private static final int MAX_TRAIN_WAIT = 20 * 60 * 12;
	/** Blocks a tick: a train this fast is on its way between two stations. */
	private static final double RUNNING = 0.4;

	private record Shot(String name, double seconds, boolean map, double[] trigger, List<double[]> keys) {}

	private enum Phase { START, SCOUT, TRAIN, ROLL, DONE }

	private final List<Shot> shots = new ArrayList<>();
	private int time = 1000;
	private int dwell = -1;
	private float rate = 5;

	private Phase phase = Phase.START;
	private int shot;
	private int waited;
	private int quiet;
	private List<Vec3> scout;
	private int scouted;
	/** Client ticks since the shot began to roll, and the game time of the next frame, in ticks. */
	private int ticks;
	private double next;
	private double now;
	private int frames;
	private int repeats;
	private long rolled;
	private Process ffmpeg;
	private Thread writer;
	private BlockingQueue<byte[]> queue;
	private volatile double[] trigger;
	private volatile boolean arrived;
	private final Map<UUID, Double> distances = new HashMap<>();

	public PromoFilm() {
		String file = System.getProperty("railgen.film");
		if (file == null)
			return;
		try {
			read(Path.of(file));
		} catch (IOException | RuntimeException e) {
			throw new IllegalStateException("PromoFilm: cannot read " + file, e);
		}
		LOGGER.info("PromoFilm: {} shots from {}", shots.size(), file);
		FlawlessFrames.getProvider().apply(CreateRailgen.MOD_ID).accept(true);
		NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, event -> tick(Minecraft.getInstance()));
		NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Pre.class, event -> place(Minecraft.getInstance(), event
			.getPartialTick().getGameTimeDeltaPartialTick(true)));
		NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Post.class, event -> take(Minecraft.getInstance()));
		NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, event -> watch(event.getServer().overworld()));
	}

	private void read(Path file) throws IOException {
		for (String line : Files.readAllLines(file)) {
			if (line.isBlank())
				continue;
			String[] f = line.trim().split("\\s+");
			switch (f[0]) {
				case "time" -> time = Integer.parseInt(f[1]);
				case "dwell" -> dwell = Integer.parseInt(f[1]);
				case "rate" -> rate = Float.parseFloat(f[1]);
				case "shot", "map" -> {
					double[] at = f.length > 3 && f[3].equals("train") ? new double[] { Double.parseDouble(f[4]),
						Double.parseDouble(f[5]), Double.parseDouble(f[6]), Double.parseDouble(f[7]) } : null;
					shots.add(new Shot(f[1], Double.parseDouble(f[2]), f[0].equals("map"), at, new ArrayList<>()));
				}
				default -> {
					double[] key = new double[f.length];
					for (int i = 0; i < f.length; i++)
						key[i] = Double.parseDouble(f[i]);
					Shot s = shots.getLast();
					if (s.map() ? key.length != 3 : key.length != 5 && key.length != 6)
						throw new IllegalArgumentException("a key of " + s.name() + " has " + key.length + " numbers");
					s.keys().add(s.map() ? key : target(key));
				}
			}
		}
		for (Shot s : shots)
			if (s.keys().isEmpty())
				throw new IllegalArgumentException(s.name() + " has no keys");
	}

	/** A key as eye and the point it looks at, 64 blocks ahead for one given by its angles. */
	private static double[] target(double[] key) {
		if (key.length == 6)
			return key;
		double yaw = Math.toRadians(key[3]);
		double pitch = Math.toRadians(key[4]);
		double flat = Math.cos(pitch) * 64;
		return new double[] { key[0], key[1], key[2], key[0] - Math.sin(yaw) * flat, key[1] - Math.sin(pitch) * 64,
			key[2] + Math.cos(yaw) * flat };
	}

	private void tick(Minecraft mc) {
		if (phase == Phase.DONE)
			return;
		if (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null) {
			DevTour.confirmStart(mc);
			return;
		}
		mc.getToasts().clear();
		waited++;
		switch (phase) {
			case START -> {
				if (waited == 1)
					begin(mc);
				else if (waited >= SETTLE)
					start(mc, 0);
			}
			case SCOUT -> scout(mc);
			case TRAIN -> {
				if (arrived)
					roll(mc);
				else if (waited > MAX_TRAIN_WAIT) {
					LOGGER.warn("PromoFilm: no train came for {}", shots.get(shot).name());
					trigger = null;
					start(mc, shot + 1);
				}
			}
			case ROLL -> {
				ticks++;
				if (now >= shots.get(shot).seconds() * 20)
					cut(mc);
			}
			default -> {}
		}
	}

	private void begin(Minecraft mc) {
		mc.options.hideGui = true;
		mc.options.pauseOnLostFocus = false;
		mc.options.renderDistance().set(12);
		mc.options.fov().set(60);
		mc.options.fovEffectScale().set(0.0);
		mc.options.bobView().set(false);
		mc.options.enableVsync().set(false);
		if (mc.screen != null)
			mc.setScreen(null);
		if (dwell > 0)
			RailgenConfig.DWELL_SECONDS.set(dwell);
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
			level.setDayTime(time);
			level.setWeatherParameters(1_000_000, 0, false, false);
		});
	}

	/** Visits the places along the shot, then waits for its train or rolls it. */
	private void start(Minecraft mc, int index) {
		shot = index;
		if (shot >= shots.size()) {
			LOGGER.info("PromoFilm: done, {} shots in {}", shots.size(), film(mc));
			phase = Phase.DONE;
			mc.stop();
			return;
		}
		Shot s = shots.get(shot);
		scout = new ArrayList<>();
		if (s.map()) {
			RailwayMapScreen map = RailwayMapScreen.atPlayer();
			mc.setScreen(map);
			map.devLegend(true);
			map.jumpTo(s.keys().getFirst()[0], s.keys().getFirst()[1], null);
			map.devZoom(s.keys().getFirst()[2]);
			scout.add(mc.player.getEyePosition());
		} else {
			int samples = 0;
			for (int i = 1; i < s.keys().size(); i++)
				samples += (int) Math.ceil(eye(s.keys().get(i - 1)).distanceTo(eye(s.keys().get(i))) / SCOUT_STEP);
			for (int i = samples; i >= 0; i--)
				scout.add(eye(pose(s, samples == 0 ? 0 : (double) i / samples)));
		}
		scouted = 0;
		phase = Phase.SCOUT;
		visit(mc, scout.getFirst());
	}

	private void scout(Minecraft mc) {
		Vec3 at = scout.get(scouted);
		// the map asks the server for what it shows
		int least = shots.get(shot).map() ? MAP_WAIT : MIN_WAIT;
		quiet = waited >= least && drawn(mc, at) ? quiet + 1 : 0;
		if (quiet < 20 && waited < MAX_WAIT)
			return;
		if (quiet < 20)
			LOGGER.warn("PromoFilm: {} not drawn at {} after {} ticks", shots.get(shot).name(), at, waited);
		if (++scouted < scout.size()) {
			visit(mc, scout.get(scouted));
			return;
		}
		Shot s = shots.get(shot);
		if (s.trigger() == null) {
			roll(mc);
			return;
		}
		LOGGER.info("PromoFilm: {} waits for a train", s.name());
		distances.clear();
		arrived = false;
		trigger = s.trigger();
		phase = Phase.TRAIN;
		waited = 0;
	}

	private void visit(Minecraft mc, Vec3 eye) {
		waited = 0;
		quiet = 0;
		double feet = eye.y - mc.player.getEyeHeight();
		UUID id = mc.player.getUUID();
		IntegratedServer server = mc.getSingleplayerServer();
		server.execute(() -> {
			ServerPlayer player = server.getPlayerList().getPlayer(id);
			if (player != null)
				player.teleportTo(server.overworld(), eye.x, feet, eye.z, player.getYRot(), player.getXRot());
		});
	}

	private static boolean drawn(Minecraft mc, Vec3 eye) {
		if (mc.player.getEyePosition().distanceTo(eye) > 1 || !mc.levelRenderer.hasRenderedAllSections())
			return false;
		ChunkPos at = mc.player.chunkPosition();
		for (int dx = -NEAR; dx <= NEAR; dx++)
			for (int dz = -NEAR; dz <= NEAR; dz++)
				if (mc.level.getChunkSource().getChunk(at.x + dx, at.z + dz, ChunkStatus.FULL, false) == null)
					return false;
		return true;
	}

	/** On the server: whether a running train is as few seconds from the point the waiting shot names as it asks. */
	private void watch(ServerLevel level) {
		double[] at = trigger;
		if (at == null || arrived)
			return;
		Vec3 point = new Vec3(at[0], at[1], at[2]);
		for (Train train : Create.RAILWAYS.trains.values()) {
			if (train.graph == null || train.derailed || train.carriages.isEmpty())
				continue;
			// a train running backwards leads with the tail of its last carriage
			Vec3 head = train.speed >= 0 ? train.carriages.getFirst().getLeadingPoint().getPosition(train.graph)
				: train.carriages.getLast().getTrailingPoint().getPosition(train.graph);
			double d = head.distanceTo(point);
			Double before = distances.put(train.id, d);
			double speed = Math.abs(train.speed) * 20;
			if (speed > RUNNING * 20 && before != null && d < before && d / speed < at[3]) {
				LOGGER.info("PromoFilm: train {} is {} blocks from {} at {} blocks a second, its head at {}", train.name
					.getString(), Math.round(d), shots.get(shot).name(), Math.round(speed), head);
				trigger = null;
				arrived = true;
				return;
			}
		}
	}

	private void roll(Minecraft mc) {
		Shot s = shots.get(shot);
		LOGGER.info("PromoFilm: rolling {}", s.name());
		mc.getSingleplayerServer().tickRateManager().setTickRate(rate);
		phase = Phase.ROLL;
		ticks = 0;
		next = 0;
		now = 0;
		frames = 0;
		repeats = 0;
		rolled = System.nanoTime();
	}

	private void cut(Minecraft mc) {
		Shot s = shots.get(shot);
		mc.getSingleplayerServer().tickRateManager().setTickRate(20);
		if (s.map())
			mc.setScreen(null);
		finish();
		LOGGER.info("PromoFilm: {} has {} frames, {} of them repeated, in {} s", s.name(), frames, repeats,
			(System.nanoTime() - rolled) / 1_000_000_000);
		start(mc, shot + 1);
	}

	/** Puts the camera where the shot has it at this frame's game time. */
	private void place(Minecraft mc, float partialTick) {
		if (mc.player == null || phase != Phase.ROLL && phase != Phase.TRAIN)
			return;
		Shot s = shots.get(shot);
		now = phase == Phase.ROLL ? ticks + partialTick : 0;
		double[] p = pose(s, Math.min(1, now / (s.seconds() * 20)));
		if (s.map()) {
			if (mc.screen instanceof RailwayMapScreen map) {
				map.jumpTo(p[0], p[1], null);
				map.devZoom(p[2]);
			}
			return;
		}
		double dx = p[3] - p[0];
		double dy = p[4] - p[1];
		double dz = p[5] - p[2];
		float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
		float pitch = (float) Math.toDegrees(-Math.atan2(dy, Math.hypot(dx, dz)));
		double feet = p[1] - mc.player.getEyeHeight();
		mc.player.setPos(p[0], feet, p[2]);
		mc.player.xo = mc.player.xOld = p[0];
		mc.player.yo = mc.player.yOld = feet;
		mc.player.zo = mc.player.zOld = p[2];
		mc.player.setDeltaMovement(Vec3.ZERO);
		mc.player.setYRot(yaw);
		mc.player.setXRot(pitch);
		mc.player.yRotO = yaw;
		mc.player.xRotO = pitch;
		mc.player.setYHeadRot(yaw);
		mc.player.yHeadRotO = yaw;
	}

	/** Takes the frame just drawn as often as the game time since the last frame asks for. */
	private void take(Minecraft mc) {
		if (phase != Phase.ROLL || now < next)
			return;
		int copies = 0;
		while (next <= now) {
			next += 20.0 / FPS;
			copies++;
		}
		try (NativeImage image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
			if (ffmpeg == null)
				open(mc, image.getWidth(), image.getHeight());
			int[] pixels = image.getPixelsRGBA();
			ByteBuffer bytes = ByteBuffer.allocate(pixels.length * 4).order(ByteOrder.LITTLE_ENDIAN);
			bytes.asIntBuffer().put(pixels);
			for (int i = 0; i < copies; i++)
				queue.put(bytes.array());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(e);
		}
		frames += copies;
		repeats += copies - 1;
	}

	private static File film(Minecraft mc) {
		return new File(mc.gameDirectory, "film");
	}

	private void open(Minecraft mc, int width, int height) {
		File dir = film(mc);
		String name = String.format(Locale.ROOT, "%02d-%s", shot, shots.get(shot).name());
		try {
			Files.createDirectories(dir.toPath());
			ffmpeg = new ProcessBuilder("ffmpeg", "-y", "-loglevel", "error", "-f", "rawvideo", "-pix_fmt", "rgba",
				"-s", width + "x" + height, "-framerate", String.valueOf(FPS), "-i", "-", "-c:v", "libx264", "-preset",
				"fast", "-crf", "12", "-pix_fmt", "yuv420p", new File(dir, name + ".mp4").getPath())
				.redirectOutput(new File(dir, name + ".log")).redirectErrorStream(true).start();
		} catch (IOException e) {
			throw new IllegalStateException("PromoFilm: cannot start ffmpeg", e);
		}
		queue = new ArrayBlockingQueue<>(8);
		OutputStream out = ffmpeg.getOutputStream();
		writer = new Thread(() -> {
			try (out) {
				for (byte[] frame = queue.take(); frame.length > 0; frame = queue.take())
					out.write(frame);
			} catch (IOException | InterruptedException e) {
				throw new IllegalStateException("PromoFilm: ffmpeg took no more frames", e);
			}
		}, "PromoFilm writer");
		writer.start();
	}

	private void finish() {
		if (ffmpeg == null)
			return;
		try {
			queue.put(new byte[0]);
			writer.join();
			int exit = ffmpeg.waitFor();
			if (exit != 0)
				throw new IllegalStateException("PromoFilm: ffmpeg ended with " + exit);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(e);
		}
		ffmpeg = null;
	}

	private static Vec3 eye(double[] pose) {
		return new Vec3(pose[0], pose[1], pose[2]);
	}

	/** Where the shot's spline is at {@code t} from 0 to 1. */
	private static double[] pose(Shot s, double t) {
		List<double[]> k = s.keys();
		int n = k.size();
		if (n == 1)
			return k.getFirst();
		double u = t * (n - 1);
		int i = Math.min((int) u, n - 2);
		double f = u - i;
		double[] p0 = k.get(Math.max(i - 1, 0));
		double[] p1 = k.get(i);
		double[] p2 = k.get(i + 1);
		double[] p3 = k.get(Math.min(i + 2, n - 1));
		double[] out = new double[p1.length];
		for (int c = 0; c < out.length; c++)
			out[c] = 0.5 * (2 * p1[c] + (p2[c] - p0[c]) * f + (2 * p0[c] - 5 * p1[c] + 4 * p2[c] - p3[c]) * f * f
				+ (3 * p1[c] - p0[c] - 3 * p2[c] + p3[c]) * f * f * f);
		if (s.map())
			out[2] = p1[2] * Math.pow(p2[2] / p1[2], f);
		return out;
	}
}
