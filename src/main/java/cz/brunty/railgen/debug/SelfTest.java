package cz.brunty.railgen.debug;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.simibubi.create.Create;
import com.simibubi.create.content.redstone.displayLink.DisplayLinkBlockEntity;
import com.simibubi.create.content.trains.display.FlapDisplayBlockEntity;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.station.GlobalStation;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackBlockEntity;

import cz.brunty.railgen.CreateRailgen;
import cz.brunty.railgen.plan.Dir;
import cz.brunty.railgen.plan.Earthworks;
import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.plan.HubPlan;
import cz.brunty.railgen.plan.Layout;
import cz.brunty.railgen.plan.NetworkPlan;
import cz.brunty.railgen.plan.Route;
import cz.brunty.railgen.runtime.GraphedChunks;
import cz.brunty.railgen.runtime.RailChunkData;
import cz.brunty.railgen.runtime.RailRuntime;
import cz.brunty.railgen.trains.TrainRecords;
import cz.brunty.railgen.world.PathModel;
import cz.brunty.railgen.world.Plans;
import cz.brunty.railgen.world.Structures;
import net.minecraft.Util;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Generates a hub near spawn with its routes, waits until Create's graph is built, then checks every planned track
 * block, the block entity curves, that both stations of each route sit on one connected graph and carry their
 * names, and writes top-down maps and height profiles of the routes as images.
 */
public final class SelfTest {

	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");
	private static final int LOAD_TIMEOUT_TICKS = 20 * 60 * 15;
	/** Idle ticks before checking; display links refresh their boards every 100 ticks. */
	private static final int SETTLE_TICKS = 160;
	private static final int MAX_LISTED_PROBLEMS = 20;
	/** How far from spawn, in cells, the test looks for a station of every kind. */
	private static final int EXTRA_HUB_RINGS = 8;
	/** The loading gauge: this far either side of a track's centre line, this high above the track. */
	private static final double GAUGE_HALF_WIDTH = 2.5;
	private static final int GAUGE_HEIGHT = 5;
	private static final int TUNNEL_GAUGE_HEIGHT = 6;

	private static final TicketType<ChunkPos> ISOLATED = TicketType.create("create_railgen_selftest",
		Comparator.comparingLong(ChunkPos::toLong));

	static final TicketType<ChunkPos> ACTIVE = TicketType.create("create_railgen_selftest_active",
		Comparator.comparingLong(ChunkPos::toLong));

	private static SelfTest active;
	/** What a server started only to run a test exits with: 0 once the test has passed. */
	private static volatile int exitCode = 1;

	/** Hubs joined by the tested routes, and further hubs nearby so that every kind of station gets built. */
	private record Setup(List<HubPlan> hubs, List<Route> routes, List<Hub[]> routeEnds, Set<Long> chunks, Hub hub,
		List<HubPlan> extraHubs) {}

	private final ServerLevel level;
	private final CommandSourceStack source;
	private final CompletableFuture<Setup> planning;
	private Setup setup;
	private final boolean repair;
	private List<List<Long>> passes;
	private int pass;
	private boolean unloading;
	private int passTicks;
	private boolean loading = true;
	private int ticks;
	private int settled;
	/** The chunk this test forces so the level keeps ticking block entities without players, if it forced one. */
	private ChunkPos keptAwake;
	private final TickWatchdog watchdog;

	private SelfTest(ServerLevel level, CommandSourceStack source, CompletableFuture<Setup> planning,
		boolean repair) {
		this.watchdog = new TickWatchdog(level.getServer());
		this.level = level;
		this.source = source;
		this.planning = planning;
		this.repair = repair;
	}

	/**
	 * In repair mode the chunks are first generated in two checkerboard passes, each chunk loaded on its own and
	 * unloaded again, so no two neighbours are ever loaded together. Every border is then broken until the final
	 * pass loads everything at once, which must repair them all.
	 */
	public static void start(ServerLevel level, CommandSourceStack source, boolean repair) {
		if (active != null) {
			say(source, "A self test is already running.");
			return;
		}
		NetworkPlan plan = Plans.get(level);
		BlockPos spawn = around(level);
		say(source, "Self test: planning the network near " + spawn.getX() + ", " + spawn.getZ());
		active = new SelfTest(level, source, CompletableFuture.supplyAsync(() -> plan(plan, spawn),
			Util.backgroundExecutor()), repair);
	}

	/** The spawn, or the point given as {@code -Drailgen.selftest.at=x,z}: the test takes the station nearest to it. */
	private static BlockPos around(ServerLevel level) {
		String at = System.getProperty("railgen.selftest.at");
		if (at == null)
			return level.getSharedSpawnPos();
		String[] xz = at.split(",");
		if (xz.length != 2)
			throw new IllegalArgumentException("railgen.selftest.at is not x,z: " + at);
		return new BlockPos(Integer.parseInt(xz[0].trim()), 0, Integer.parseInt(xz[1].trim()));
	}

	/** Runs off the server thread: planning a route samples the terrain generator a lot. */
	private static Setup plan(NetworkPlan plan, BlockPos spawn) {
		int scx = NetworkPlan.cellOf(spawn.getX());
		int scz = NetworkPlan.cellOf(spawn.getZ());
		for (int r = 0; r <= 1; r++)
			for (int dx = -r; dx <= r; dx++)
				for (int dz = -r; dz <= r; dz++) {
					if (Math.max(Math.abs(dx), Math.abs(dz)) != r)
						continue;
					int cx = scx + dx;
					int cz = scz + dz;
					Hub hub = plan.hub(cx, cz);
					if (hub == null)
						continue;
					List<HubPlan> hubs = new ArrayList<>();
					List<Route> routes = new ArrayList<>();
					List<Hub[]> ends = new ArrayList<>();
					hubs.add(plan.hubPlan(cx, cz));
					for (Dir dir : new Dir[] { Dir.E, Dir.S }) {
						Route route = plan.route(cx, cz, dir);
						if (route == null)
							continue;
						int ox = dir == Dir.E ? cx + 1 : cx;
						int oz = dir == Dir.S ? cz + 1 : cz;
						routes.add(route);
						hubs.add(plan.hubPlan(ox, oz));
						ends.add(new Hub[] { hub, plan.hub(ox, oz) });
					}
					if (routes.isEmpty())
						continue;
					Set<Long> chunks = new LinkedHashSet<>();
					for (HubPlan h : hubs)
						for (Layout l : h.paths())
							addChunks(chunks, l);
					for (Route route : routes) {
						addChunks(chunks, route.layout());
						for (Route.Hut hut : route.huts())
							chunks.add(ChunkPos.asLong(hut.x() >> 4, hut.z() >> 4));
					}
					List<HubPlan> extra = new ArrayList<>();
					Set<Hub.Kind> kinds = new java.util.HashSet<>();
					hubs.forEach(h -> kinds.add(h.hub().kind()));
					// rings outwards until every kind is found: terminals are rare
					for (int ring = 0; ring <= EXTRA_HUB_RINGS && kinds.size() < Hub.Kind.values().length; ring++)
						for (int ex = -ring; ex <= ring; ex++)
							for (int ez = -ring; ez <= ring; ez++) {
								if (Math.max(Math.abs(ex), Math.abs(ez)) != ring)
									continue;
								Hub other = plan.hub(scx + ex, scz + ez);
								if (other == null || kinds.contains(other.kind()))
									continue;
								kinds.add(other.kind());
								HubPlan otherPlan = plan.hubPlan(scx + ex, scz + ez);
								extra.add(otherPlan);
								for (Layout l : otherPlan.paths())
									addChunks(chunks, l);
								addFootprint(chunks, other);
							}
					for (HubPlan h : hubs)
						addFootprint(chunks, h.hub());
					return new Setup(hubs, routes, ends, chunks, hub, extra);
				}
		return null;
	}

	/** Every chunk the hub's footprint touches, as {@link #checkBoards} walks them. */
	static void addFootprint(Set<Long> chunks, Hub hub) {
		for (int cx = (hub.x() - hub.halfX()) >> 4; cx <= (hub.x() + hub.halfX()) >> 4; cx++)
			for (int cz = (hub.z() - hub.halfZ()) >> 4; cz <= (hub.z() + hub.halfZ()) >> 4; cz++)
				chunks.add(ChunkPos.asLong(cx, cz));
	}

	static void addChunks(Set<Long> chunks, Layout layout) {
		for (Layout.Block b : layout.blocks())
			for (int dx = -1; dx <= 1; dx++)
				for (int dz = -1; dz <= 1; dz++)
					chunks.add(ChunkPos.asLong((b.x() >> 4) + dx, (b.z() >> 4) + dz));
	}

	public static void onServerTick(ServerTickEvent.Post event) {
		if (active != null)
			active.tick();
		StyleShow.tick();
	}

	/**
	 * Runs the test as soon as the server is up when started with {@code -Drailgen.selftest=normal|repair|crash}, the
	 * {@link Survey} with {@code survey}, or the {@link StyleShow} with {@code styles}.
	 */
	public static void onServerStarted(ServerStartedEvent event) {
		String mode = System.getProperty("railgen.selftest");
		if ("survey".equals(mode))
			Survey.start(event.getServer().overworld());
		else if ("styles".equals(mode))
			StyleShow.start(event.getServer().overworld());
		else if (mode != null)
			start(event.getServer().overworld(), null, "repair".equals(mode));
	}

	private void tick() {
		watchdog.tickEnded();
		if (setup == null) {
			if (!planning.isDone())
				return;
			try {
				setup = planning.join();
			} catch (RuntimeException e) {
				LOGGER.error("Self test planning crashed", e);
				say(source, "RAILGEN SELFTEST FAIL: planning crashed");
				watchdog.stop();
				active = null;
				finish(level, false);
				return;
			}
			if (setup == null) {
				say(source, "RAILGEN SELFTEST FAIL: no hub with a route near spawn");
				watchdog.stop();
				active = null;
				finish(level, false);
				return;
			}
			Hub hub = setup.hub();
			say(source, "Self test" + (repair ? " (repair)" : "") + ": generating " + setup.chunks().size()
				+ " chunks around " + hub.name() + " at " + hub.x() + " " + hub.y() + " " + hub.z() + " with "
				+ setup.routes().size() + " routes");
			keepAwake();
			if (repair) {
				passes = List.of(new ArrayList<>(), new ArrayList<>());
				for (long c : setup.chunks())
					passes.get((ChunkPos.getX(c) + ChunkPos.getZ(c)) & 1).add(c);
				setIsolated(passes.get(0), true);
			} else
				forceAll();
			return;
		}
		if (passes != null && pass < passes.size()) {
			isolatedPass();
			return;
		}
		ticks++;
		if (loading) {
			// a chunk is post-processed, its railings joined and the leaves beside felled trees woken, as it starts
			// ticking; before that it could not take the updates
			int missing = 0;
			for (long c : setup.chunks())
				if (!level.getChunkSource().isPositionTicking(c))
					missing++;
			if (ticks % 200 == 0)
				say(source, "Self test: " + (setup.chunks().size() - missing) + "/" + setup.chunks().size()
					+ " chunks loaded");
			if (missing == 0)
				loading = false;
			else if (ticks > LOAD_TIMEOUT_TICKS) {
				say(source, "RAILGEN SELFTEST FAIL: " + missing + " chunks never loaded");
				stop(false);
			}
			return;
		}
		settled = RailRuntime.idle(level) ? settled + 1 : 0;
		if (settled < SETTLE_TICKS)
			return;
		boolean passed;
		try {
			passed = check();
		} catch (RuntimeException e) {
			LOGGER.error("Self test crashed", e);
			passed = false;
		}
		writeTour();
		stop(passed);
	}

	/** Camera stops over the generated hubs and routes for {@code ./gradlew runTour}, in the order of a journey. */
	private void writeTour() {
		Path file = level.getServer().getServerDirectory().resolve("railgen-selftest").resolve("tour.txt");
		try {
			Tour tour = new Tour(level);
			tour.hub(setup.hubs().getFirst());
			for (int i = 0; i < setup.routes().size(); i++) {
				tour.route(setup.routes().get(i), i);
				// plan() adds the far end of each route after the first hub
				tour.hub(setup.hubs().get(i + 1));
			}
			setup.extraHubs().forEach(tour::hub);
			tour.write(file);
			say(source, "Self test: " + tour.size() + " camera stops for the tour in " + file);
		} catch (Exception e) {
			LOGGER.error("Self test: cannot write the tour", e);
		}
	}

	/**
	 * Keeps every tested chunk loaded and ticking even without players nearby; unlike forcing chunks, this does not
	 * load them synchronously.
	 */
	private void forceAll() {
		for (long c : setup.chunks()) {
			ChunkPos pos = new ChunkPos(c);
			level.getChunkSource().addRegionTicket(ACTIVE, pos, 2, pos, true);
		}
	}

	private void isolatedPass() {
		List<Long> chunks = passes.get(pass);
		passTicks++;
		if (!unloading) {
			boolean ready = chunks.stream().allMatch(c -> level.getChunkSource().getChunkNow(ChunkPos.getX(c),
				ChunkPos.getZ(c)) != null);
			settled = ready && RailRuntime.idle(level) ? settled + 1 : 0;
			if (settled < 40 && passTicks < LOAD_TIMEOUT_TICKS)
				return;
			if (settled < 40)
				say(source, "Self test (repair): pass " + pass + " did not finish loading");
			setIsolated(chunks, false);
			unloading = true;
			passTicks = 0;
			settled = 0;
			return;
		}
		long stillLoaded = chunks.stream().filter(c -> level.getChunkSource().getChunkNow(ChunkPos.getX(c),
			ChunkPos.getZ(c)) != null).count();
		if (stillLoaded > 0 && passTicks < 2400)
			return;
		say(source, "Self test (repair): pass " + pass + " done, " + stillLoaded + " chunks stayed loaded");
		unloading = false;
		passTicks = 0;
		pass++;
		if (pass < passes.size())
			setIsolated(passes.get(pass), true);
		else
			forceAll();
	}

	private void setIsolated(List<Long> chunks, boolean add) {
		for (long c : chunks) {
			ChunkPos pos = new ChunkPos(c);
			if (add)
				level.getChunkSource().addRegionTicket(ISOLATED, pos, 0, pos);
			else
				level.getChunkSource().removeRegionTicket(ISOLATED, pos, 0, pos);
		}
	}

	/**
	 * Without players a level stops ticking block entities 300 ticks after the last one left unless a chunk is
	 * forced, and stations only join the graph from their block entity's tick.
	 */
	private void keepAwake() {
		keptAwake = forceSpawnChunk(level);
	}

	/**
	 * Forces the spawn chunk, which is loaded anyway, so that the level keeps ticking block entities; returns it, or
	 * null if it was forced already or is not loaded. Forcing a chunk that is not loaded loads it on the spot, with
	 * the whole server waiting.
	 */
	static ChunkPos forceSpawnChunk(ServerLevel level) {
		ChunkPos spawn = new ChunkPos(level.getSharedSpawnPos());
		if (level.getForcedChunks().contains(spawn.toLong()))
			return null;
		if (level.getChunkSource().getChunkNow(spawn.x, spawn.z) == null) {
			LOGGER.warn("The spawn chunk is not loaded, so it is not forced; without players the level does not tick "
				+ "block entities, and the test fails");
			return null;
		}
		level.setChunkForced(spawn.x, spawn.z, true);
		return spawn;
	}

	/**
	 * A server stopping mid-test must not leave the spawn chunk forced in the saved world, nor the test running into
	 * the next world of the same game.
	 */
	public static void onServerStopping(ServerStoppingEvent event) {
		StyleShow.stop();
		SelfTest test = active;
		active = null;
		if (test == null)
			return;
		test.watchdog.stop();
		if (test.keptAwake != null)
			test.level.setChunkForced(test.keptAwake.x, test.keptAwake.z, false);
	}

	private void stop(boolean passed) {
		watchdog.stop();
		if (passed && crashing())
			dropNamedStations();
		for (long c : setup.chunks()) {
			ChunkPos pos = new ChunkPos(c);
			level.getChunkSource().removeRegionTicket(ACTIVE, pos, 2, pos, true);
		}
		if (keptAwake != null)
			level.setChunkForced(keptAwake.x, keptAwake.z, false);
		active = null;
		finish(level, passed);
	}

	/**
	 * Ends a test; a server started only to run it stops, and its process exits with 0 only if the test passed. With
	 * {@code -Drailgen.selftest=crash} a test that passed ends as a crash at the worst moment would: the chunks are on
	 * disk, saying their track has joined Create's graph, and neither the graph nor the record of those chunks is.
	 * The self test run again on that world has to pass.
	 */
	static void finish(ServerLevel level, boolean passed) {
		if (System.getProperty("railgen.selftest.exit") == null)
			return;
		if (passed && crashing()) {
			LOGGER.info("Test finished (pass); saving the chunks and killing the server without its other data");
			crash(level);
		}
		exitCode = passed ? 0 : 1;
		LOGGER.info("Test finished ({}), stopping the server", passed ? "pass" : "fail");
		level.getServer().halt(false);
	}

	private static boolean crashing() {
		return "crash".equals(System.getProperty("railgen.selftest"));
	}

	/**
	 * Version 0.1.0 dropped a station from its chunk's data once it had named it. Before a crash the test drops every
	 * second station of each chunk the same way, so the run after it also has to find names in the plan.
	 */
	private void dropNamedStations() {
		for (long c : setup.chunks()) {
			LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(c), ChunkPos.getZ(c));
			RailChunkData data = chunk == null ? null : chunk.getExistingDataOrNull(CreateRailgen.RAIL_CHUNK);
			if (data == null)
				continue;
			RailChunkData kept = data;
			for (int i = 1; i < data.stations().size(); i += 2)
				kept = kept.withoutStation(data.stations().get(i).pos());
			if (kept != data) {
				chunk.setData(CreateRailgen.RAIL_CHUNK, kept);
				chunk.setUnsaved(true);
			}
		}
	}

	/**
	 * Saves the level and takes back what a crash loses: Create's track data and the mod's records beside it, which
	 * are written only every few minutes while chunks are written all the time. The level's clock is not saved either.
	 * The tickets go first, as the save waits for every chunk that is still being generated. The process exits with 0
	 * only once all that is done.
	 */
	private static void crash(ServerLevel level) {
		level.getChunkSource().removeTicketsOnClosing();
		level.save(null, true, false);
		Path data = level.getServer().getWorldPath(LevelResource.ROOT).resolve("data");
		try {
			for (String lost : List.of("create_tracks", GraphedChunks.ID, TrainRecords.ID))
				Files.deleteIfExists(data.resolve(lost + ".dat"));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		Runtime.getRuntime().halt(0);
	}

	public static int exitCode() {
		return exitCode;
	}

	private boolean check() {
		List<String> problems = new ArrayList<>();
		long longestTick = watchdog.stop();
		if (longestTick > TickWatchdog.LIMIT_MILLIS)
			problems.add("a server tick took " + longestTick + " ms, more than the " + TickWatchdog.LIMIT_MILLIS
				+ " ms allowed");
		List<HubPlan> hubs = setup.hubs();
		List<Route> routes = setup.routes();
		List<HubPlan> allHubs = new ArrayList<>(hubs);
		allHubs.addAll(setup.extraHubs());
		int[] gauge = new int[2];
		for (HubPlan hub : allHubs)
			for (Layout layout : hub.paths()) {
				checkBlocks(level, layout, "hub " + hub.hub().name(), problems);
				checkGauge(level, layout, "hub " + hub.hub().name(), gauge, problems);
			}
		Path dir = level.getServer().getServerDirectory().resolve("railgen-selftest");
		try {
			Files.createDirectories(dir);
		} catch (Exception e) {
			problems.add("cannot create " + dir + ": " + e);
		}
		for (int i = 0; i < routes.size(); i++) {
			Route route = routes.get(i);
			Hub[] ends = setup.routeEnds().get(i);
			String name = ends[0].name() + " -> " + ends[1].name();
			checkBlocks(level, route.layout(), name, problems);
			checkGauge(level, route.layout(), name, true, gauge, problems);
			checkEarthworks(route, name, problems);
			try {
				MapImages.write(level, route, ends, dir.resolve("route-" + i));
				MapImages.writeSections(level, route, dir.resolve("route-" + i));
				CrossSections.write(level, route, dir.resolve("route-" + i));
			} catch (Exception e) {
				problems.add("cannot write images for " + name + ": " + e);
			}
		}
		say(source, "Self test: loading gauge checked over " + gauge[0] + " track columns; " + gauge[1]
			+ " blocks grown into it from neighbouring chunks, which the track's chunks clear when they load");
		checkStations(level, hubs, problems);
		for (HubPlan extra : setup.extraHubs())
			checkStations(level, List.of(extra), problems);
		checkBoards(level, allHubs, problems);
		for (HubPlan hub : allHubs) {
			try {
				String file = "hub-" + hub.hub().kind().name().toLowerCase() + "-" + hub.hub().cellX() + "_"
					+ hub.hub().cellZ();
				MapImages.writeHub(level, hub.hub(), dir.resolve(file + ".png"));
				MapImages.writeHub3d(level, hub.hub(), dir.resolve(file + "-3d.png"));
			} catch (Exception e) {
				problems.add("cannot write the image of hub " + hub.hub().name() + ": " + e);
			}
		}

		int graphs = Create.RAILWAYS.trackNetworks.size();
		int nodes = Create.RAILWAYS.trackNetworks.values().stream().mapToInt(g -> g.getNodes().size()).sum();
		say(source, "Self test: " + graphs + " track graphs with " + nodes + " nodes; images in " + dir);
		if (problems.isEmpty()) {
			say(source, "RAILGEN SELFTEST PASS, longest tick " + longestTick + " ms");
			return true;
		}
		say(source, "RAILGEN SELFTEST FAIL: " + problems.size() + " problems, longest tick " + longestTick + " ms");
		for (String p : problems.subList(0, Math.min(problems.size(), MAX_LISTED_PROBLEMS)))
			say(source, " - " + p);
		reportDeadEnds();
		return false;
	}

	static void checkBlocks(ServerLevel level, Layout layout, String name, List<String> problems) {
		PathModel model = PathModel.of(layout);
		for (PathModel.TrackBlock expected : model.blocks()) {
			BlockState state = level.getBlockState(expected.pos());
			if (!(state.getBlock() instanceof TrackBlock)) {
				problems.add(name + ": no track at " + expected.pos().toShortString() + " but " + state);
				continue;
			}
			if (state.getValue(TrackBlock.SHAPE) != expected.shape())
				problems.add(name + ": track at " + expected.pos().toShortString() + " is " + state.getValue(
					TrackBlock.SHAPE) + " instead of " + expected.shape());
			Set<BlockPos> wanted = new HashSet<>();
			for (BezierConnection c : expected.connections())
				wanted.add(c.getKey());
			if (wanted.isEmpty())
				continue;
			if (!(level.getBlockEntity(expected.pos()) instanceof TrackBlockEntity be)) {
				problems.add(name + ": curve start at " + expected.pos().toShortString() + " has no block entity");
				continue;
			}
			if (!be.getConnections().keySet().containsAll(wanted))
				problems.add(name + ": curves at " + expected.pos().toShortString() + " lead to " + be.getConnections()
					.keySet() + " instead of " + wanted);
			if (be.isTilted() != (expected.tilt() != null))
				problems.add(name + ": track at " + expected.pos().toShortString() + (be.isTilted() ? " is" : " is not")
					+ " tilted into its slope");
		}
	}

	/**
	 * Nothing a train could hit stands in the loading gauge above the track: no collision box comes nearer to the
	 * centre line than the gauge's half width, so the corner of a post beside a diagonal counts, not only the centre
	 * of its block. The gauge is five rows high, and six in a tunnel of a line between stations; a station builds
	 * over its own tracks by the gauge of the open line. Each column is measured from the stretch of the line around
	 * its nearest point. Adds the gauge columns checked and the blocks found grown into the gauge to {@code tally}:
	 * trees and cave decorations of neighbouring chunks can grow into it after it was cleared, and the runtime clears
	 * them again, so such a block is a problem only where no sweep of the runtime is still to come for it.
	 */
	static void checkGauge(ServerLevel level, Layout layout, String name, int[] tally, List<String> problems) {
		checkGauge(level, layout, name, false, tally, problems);
	}

	private static void checkGauge(ServerLevel level, Layout layout, String name, boolean line, int[] tally,
		List<String> problems) {
		PathModel model = PathModel.of(layout);
		// a block whose centre lies this far from the line can still reach into the gauge with a corner
		double reach = GAUGE_HALF_WIDTH + Math.sqrt(0.5);
		Map<Long, double[]> nearest = new HashMap<>();
		for (int i = 0; i < model.sampleCount(); i++) {
			double[] s = model.sample(i);
			for (int x = (int) Math.floor(s[0] - reach); x <= (int) Math.floor(s[0] + reach); x++)
				for (int z = (int) Math.floor(s[2] - reach); z <= (int) Math.floor(s[2] + reach); z++) {
					double d = Math.hypot(x + 0.5 - s[0], z + 0.5 - s[2]);
					double[] best = nearest.get(ChunkPos.asLong(x, z));
					if (d <= reach && (best == null || d < best[0]))
						nearest.put(ChunkPos.asLong(x, z), new double[] { d, Math.floor(s[1] + 1e-4), i });
				}
		}
		for (Map.Entry<Long, double[]> column : nearest.entrySet()) {
			int x = ChunkPos.getX(column.getKey());
			int z = ChunkPos.getZ(column.getKey());
			int y = (int) column.getValue()[1];
			if (column.getValue()[0] <= GAUGE_HALF_WIDTH)
				tally[0]++;
			int near = (int) column.getValue()[2];
			boolean tunnel = line && model.works(model.sample(near)) == Earthworks.Works.TUNNEL;
			int height = tunnel ? TUNNEL_GAUGE_HEIGHT : GAUGE_HEIGHT;
			// a block in the row of the track can stand up into the gauge, as the post of a wall does
			for (int yy = y; yy <= y + height; yy++) {
				BlockPos pos = new BlockPos(x, yy, z);
				BlockState state = level.getBlockState(pos);
				if (state.getBlock() instanceof TrackBlock
					|| !intrudes(model, near, y, height, pos, state.getCollisionShape(level, pos)))
					continue;
				if (RailRuntime.overgrowth(state) && sweepPending(level, pos))
					tally[1]++;
				else
					problems.add(name + ": " + state + " in the loading gauge at " + pos.toShortString());
			}
		}
	}

	/**
	 * Whether the runtime has yet to sweep the gauge of the chunk of {@code pos} and will sweep {@code pos} with it:
	 * the chunk's data records its column. Once swept, a chunk keeps no record, and nothing should be left there.
	 */
	private static boolean sweepPending(ServerLevel level, BlockPos pos) {
		RailChunkData data = level.getChunkAt(pos).getExistingDataOrNull(CreateRailgen.RAIL_CHUNK);
		if (data == null || data.propagated())
			return false;
		for (int column : data.gauge())
			if (RailChunkData.gaugeX(column) == (pos.getX() & 15) && RailChunkData.gaugeZ(column) == (pos.getZ() & 15)
				&& pos.getY() >= RailChunkData.gaugeY(column)
				&& pos.getY() <= RailChunkData.gaugeY(column) + RailChunkData.gaugeHeight(column))
				return true;
		return false;
	}

	/**
	 * Whether a collision shape at {@code pos} reaches into the gauge over the track at {@code y} near sample
	 * {@code near}. The gauge ends square where the path ends: beyond a buffer stop, or where another path takes over.
	 * The line between samples is a chord of a curve, so a box touching the gauge of the curve itself is let pass.
	 */
	private static boolean intrudes(PathModel model, int near, int y, int height, BlockPos pos, VoxelShape shape) {
		int last = model.sampleCount() - 1;
		for (AABB box : shape.toAabbs()) {
			if (pos.getY() + box.maxY <= y + 1 || pos.getY() + box.minY >= y + 1 + height)
				continue;
			double x0 = pos.getX() + box.minX;
			double z0 = pos.getZ() + box.minZ;
			double x1 = pos.getX() + box.maxX;
			double z1 = pos.getZ() + box.maxZ;
			for (int k = Math.max(0, near - 4); k < Math.min(last, near + 4); k++) {
				double[] a = model.sample(k);
				double[] b = model.sample(k + 1);
				if (k == 0 || k + 1 == last ? Clearance.inStrip(a[0], a[2], b[0], b[2], GAUGE_HALF_WIDTH, x0, z0, x1, z1)
					: Clearance.segmentToBox(a[0], a[2], b[0], b[2], x0, z0, x1, z1) < GAUGE_HALF_WIDTH - 1e-6
						- Clearance.sagitta(a[0], a[2], a[4], a[5], b[0], b[2], b[4], b[5]))
					return true;
			}
		}
		return false;
	}

	/** Every station of every generated hub, both ways, is on the graph, named, and reachable from all the others. */
	static void checkStations(ServerLevel level, List<HubPlan> hubs, List<String> problems) {
		List<GlobalStation> found = new ArrayList<>();
		for (HubPlan hub : hubs)
			for (HubPlan.StationSpot spot : hub.stations().stream().flatMap(s -> s.bothWays().stream()).toList()) {
				BlockPos pos = Structures.pos(spot);
				if (!(level.getBlockEntity(pos) instanceof StationBlockEntity be)) {
					problems.add(spot.name() + ": no station block at " + pos.toShortString());
					continue;
				}
				GlobalStation station = be.getStation();
				if (station == null) {
					BlockPos target = pos.offset(0, 0, spot.targetDz());
					var location = com.simibubi.create.content.trains.graph.TrackGraphHelper.getGraphLocationAt(level,
						target, net.minecraft.core.Direction.AxisDirection.POSITIVE, new net.minecraft.world.phys.Vec3(1, 0, 0));
					int near = 0;
					for (TrackGraph graph : Create.RAILWAYS.trackNetworks.values())
						for (var node : graph.getNodes())
							if (node.getLocation().distanceTo(net.minecraft.world.phys.Vec3.atCenterOf(target)) < 20)
								near++;
					problems.add(spot.name() + ": station at " + pos.toShortString() + " is not on the track graph; target "
						+ level.getBlockState(target) + ", graph location " + location + ", nodes within 20: " + near);
					continue;
				}
				if (!spot.name().equals(station.name))
					problems.add(spot.name() + ": station is called " + station.name);
				found.add(station);
			}
		if (found.isEmpty())
			return;
		GlobalStation first = found.getFirst();
		TrackGraph graph = graphOf(first);
		Set<TrackNode> reachable = reachable(graph, graph.locateNode(first.edgeLocation.getFirst()));
		for (GlobalStation station : found) {
			if (graphOf(station) != graph) {
				problems.add(station.name + " is on a different track graph than " + first.name);
				continue;
			}
			TrackNode node = graph.locateNode(station.edgeLocation.getFirst());
			if (node == null || !reachable.contains(node))
				problems.add("no path along the track from " + first.name + " to " + station.name);
		}
	}

	/**
	 * Every staffed station has its departure boards and clocks: each display link sits on a station and points at a
	 * running, titled board, and the station summary has reached that board.
	 */
	static void checkBoards(ServerLevel level, List<HubPlan> hubs, List<String> problems) {
		for (HubPlan plan : hubs) {
			Hub hub = plan.hub();
			int expectedLinks = switch (hub.kind()) {
			case HALT, FREIGHT -> 1;
			case GRAND, MEGA -> plan.stations().size() + 1;
			case ABANDONED -> 0;
			};
			int expectedClocks = switch (hub.kind()) {
			case HALT, FREIGHT -> 1;
			case GRAND -> 2;
			case MEGA -> 3;
			case ABANDONED -> 0;
			};
			List<DisplayLinkBlockEntity> links = new ArrayList<>();
			for (int cx = (hub.x() - hub.halfX()) >> 4; cx <= (hub.x() + hub.halfX()) >> 4; cx++)
				for (int cz = (hub.z() - hub.halfZ()) >> 4; cz <= (hub.z() + hub.halfZ()) >> 4; cz++) {
					LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
					if (chunk == null) {
						problems.add(hub.name() + ": chunk " + cx + ", " + cz + " is not loaded");
						continue;
					}
					for (BlockEntity be : chunk.getBlockEntities().values())
						if (be instanceof DisplayLinkBlockEntity link)
							links.add(link);
				}
			if (links.size() != expectedLinks)
				problems.add(hub.name() + ": " + links.size() + " display links instead of " + expectedLinks);
			for (DisplayLinkBlockEntity link : links)
				checkBoard(level, hub, link, problems);

			AABB area = new AABB(hub.x() - hub.halfX(), hub.y() - 4, hub.z() - hub.halfZ(), hub.x() + hub.halfX() + 1,
				hub.y() + 40, hub.z() + hub.halfZ() + 1);
			List<ItemFrame> clocks = level.getEntitiesOfClass(ItemFrame.class, area, f -> f.getItem().is(Items.CLOCK));
			if (clocks.size() != expectedClocks)
				problems.add(hub.name() + " at " + hub.x() + " " + hub.y() + " " + hub.z() + ": " + clocks.size()
					+ " clocks instead of " + expectedClocks + ", at " + clocks.stream().map(f -> f.getPos()
						.toShortString() + " " + f.getDirection()).toList());
		}
	}

	private static void checkBoard(ServerLevel level, Hub hub, DisplayLinkBlockEntity link, List<String> problems) {
		String where = hub.name() + ": display link at " + link.getBlockPos().toShortString();
		if (!(level.getBlockEntity(link.getSourcePosition()) instanceof StationBlockEntity))
			problems.add(where + " is not on a station");
		if (link.activeSource == null)
			problems.add(where + " has no source");
		if (!(level.getBlockEntity(link.getTargetPosition()) instanceof FlapDisplayBlockEntity target)) {
			problems.add(where + " does not point at a display board but " + level.getBlockState(link
				.getTargetPosition()));
			return;
		}
		FlapDisplayBlockEntity board = target.getController();
		if (board == null) {
			problems.add(where + ": its board has no controller");
			return;
		}
		if (!board.isSpeedRequirementFulfilled())
			problems.add(where + ": its board does not run");
		Component title = board.getLines().getFirst().getSections().getFirst().getText();
		if (title == null || title.getString().isBlank())
			problems.add(where + ": its board has no title");
		boolean allTracks = link.getSourceConfig().getString("Filter").endsWith("*");
		if (board.getLines().size() < 2 || !board.getLines().get(1).isLayout("StationSummary50" + allTracks + "3"))
			problems.add(where + ": the station summary never reached its board");
	}

	/** Graph nodes with a single connection inside the tested area: where the track graph is broken. */
	private void reportDeadEnds() {
		int listed = 0;
		for (TrackGraph graph : Create.RAILWAYS.trackNetworks.values())
			for (var location : graph.getNodes()) {
				TrackNode node = graph.locateNode(location);
				Map<TrackNode, ?> next = graph.getConnectionsFrom(node);
				int degree = next == null ? 0 : next.size();
				if (degree > 1)
					continue;
				BlockPos at = BlockPos.containing(location.getLocation());
				if (!setup.chunks().contains(ChunkPos.asLong(at.getX() >> 4, at.getZ() >> 4)))
					continue;
				if (listed++ < 40)
					say(source, "   dead end (" + degree + ") at " + location.getLocation() + " chunk " + new ChunkPos(at)
						+ " local " + (at.getX() & 15) + "," + (at.getZ() & 15));
				if (listed <= 4)
					describeTrackAround(at);
			}
		say(source, "   " + listed + " dead ends in the tested area");
	}

	/** Track blocks within four blocks of a dead end, with the curves their block entities hold. */
	private void describeTrackAround(BlockPos at) {
		for (BlockPos p : BlockPos.betweenClosed(at.offset(-4, -2, -4), at.offset(4, 2, 4))) {
			BlockState state = level.getBlockState(p);
			if (!(state.getBlock() instanceof TrackBlock))
				continue;
			String curves = "";
			if (level.getBlockEntity(p) instanceof TrackBlockEntity be)
				curves = " curves to " + be.getConnections().keySet();
			say(source, "      " + p.toShortString() + " " + state.getValue(TrackBlock.SHAPE) + " be="
				+ state.getValue(TrackBlock.HAS_BE) + curves);
		}
	}

	private static Set<TrackNode> reachable(TrackGraph graph, TrackNode from) {
		Set<TrackNode> seen = new HashSet<>();
		if (from == null)
			return seen;
		ArrayDeque<TrackNode> open = new ArrayDeque<>();
		open.add(from);
		seen.add(from);
		while (!open.isEmpty()) {
			Map<TrackNode, ?> next = graph.getConnectionsFrom(open.poll());
			if (next == null)
				continue;
			for (TrackNode n : next.keySet())
				if (seen.add(n))
					open.add(n);
		}
		return seen;
	}

	private static TrackGraph graphOf(GlobalStation station) {
		for (TrackGraph graph : Create.RAILWAYS.trackNetworks.values())
			if (graph.getPoint(EdgePointType.STATION, station.id) != null)
				return graph;
		return null;
	}

	/** Says how the route is built and how it sits in the terrain, and fails what must not occur at all. */
	private void checkEarthworks(Route route, String name, List<String> problems) {
		int turns = 0;
		int ramps = 0;
		for (Layout.Link link : route.layout().links()) {
			if (link == Layout.Link.TURN)
				turns++;
			if (link == Layout.Link.RAMP)
				ramps++;
		}
		say(source, "Self test: " + name + ": " + route.layout().blocks().size() + " track blocks, " + turns
			+ " curves, " + ramps + " ramps, " + route.huts().size() + " huts, height " + route.layout().minY() + ".."
			+ route.layout().maxY());
		say(source, "Self test: WORKS " + name + ": " + PathModel.of(route.layout()).describe());
		EarthworkMetrics metrics = EarthworkMetrics.of(level, route.layout());
		say(source, "Self test: EARTHWORK " + name + ": " + metrics.summary());
		metrics.problems(name, problems);
	}

	static void say(CommandSourceStack source, String message) {
		LOGGER.info(message);
		if (source != null)
			source.sendSystemMessage(Component.literal(message));
	}
}
