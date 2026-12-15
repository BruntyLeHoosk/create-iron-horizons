package cz.brunty.railgen.debug;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.plan.HubPlan;
import cz.brunty.railgen.plan.Layout;
import cz.brunty.railgen.plan.NetworkPlan;
import cz.brunty.railgen.runtime.RailRuntime;
import cz.brunty.railgen.world.Plans;
import cz.brunty.railgen.world.StationStyles;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/**
 * Builds a station of every kind in every style, to judge the styles by: for each kind it takes the hubs nearest to
 * spawn, one for each style, preferring a hub whose biome gives it that style anyway and putting the style onto
 * another where there is none. The stations are generated a few at a time without the routes between them and checked
 * like the self test's: the track, the loading gauge, the stations on Create's graph, the boards and clocks. Each gets
 * an isometric image and four camera stops for {@code ./gradlew runTour}, named {@code <style>-<kind>-}, with
 * {@code -natural} where the biome chose the style. Started with {@code -Drailgen.selftest=styles};
 * {@code railgen.show.styles} and {@code railgen.show.kinds} name the styles and kinds to show instead of all, and
 * {@code railgen.show.natural} shows only hubs whose biome chose their style, looking further out for them.
 */
public final class StyleShow {

	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");
	/** How far from spawn, in cells, the show looks for hubs; terminals are rare. */
	private static final int RINGS = 14;
	/** Finding a hub's site samples the terrain generator a lot, so cells are planned on several threads. */
	private static final int PLANNING_THREADS = 6;
	/** Stations generated and loaded at a time. */
	private static final int BATCH = 4;
	private static final int LOAD_TIMEOUT_TICKS = 20 * 60 * 10;
	/** Idle ticks before checking; display links refresh their boards every 100 ticks. */
	private static final int SETTLE_TICKS = 160;
	private static final int MAX_LISTED_PROBLEMS = 20;

	private static StyleShow active;

	/** A station of the show: its plan, the style it is built in, and whether its biome chose that style. */
	private record Exhibit(HubPlan plan, String style, boolean natural) {

		String name() {
			return style + "-" + plan.hub().kind().name().toLowerCase(Locale.ROOT) + (natural ? "-natural" : "");
		}
	}

	private final ServerLevel level;
	private final CompletableFuture<List<Exhibit>> planning;
	private final Tour tour;
	private final Path dir;
	private final List<String> problems = new ArrayList<>();
	private final int[] gauge = new int[2];
	private ArrayDeque<Exhibit> waiting;
	private int total;
	private List<Exhibit> batch = List.of();
	private Set<Long> chunks = Set.of();
	private ChunkPos keptAwake;
	private int ticks;
	private int settled;

	private StyleShow(ServerLevel level, CompletableFuture<List<Exhibit>> planning) {
		this.level = level;
		this.planning = planning;
		this.tour = new Tour(level);
		this.dir = level.getServer().getServerDirectory().resolve("railgen-selftest");
	}

	static void start(ServerLevel level) {
		List<String> styles = list(System.getProperty("railgen.show.styles"), StationStyles.names());
		List<Hub.Kind> kinds = list(System.getProperty("railgen.show.kinds"), Arrays.stream(Hub.Kind.values()).map(
			k -> k.name().toLowerCase(Locale.ROOT)).toList()).stream().map(k -> Hub.Kind.valueOf(k.toUpperCase(
				Locale.ROOT))).toList();
		NetworkPlan plan = Plans.get(level);
		BlockPos spawn = level.getSharedSpawnPos();
		LOGGER.info("Style show: looking for stations of {} in the styles {}", kinds, styles);
		active = new StyleShow(level, CompletableFuture.supplyAsync(() -> plan(level, plan, spawn, styles, kinds),
			Util.backgroundExecutor()));
	}

	/** Whether the hubs found give every style a hub of each kind, or with {@code onlyNatural} one of its own biome. */
	private static boolean enough(Map<Hub.Kind, List<Hub>> found, Map<Hub, String> natural, List<String> styles,
		boolean onlyNatural) {
		for (List<Hub> hubs : found.values())
			if (onlyNatural ? !hubs.stream().map(natural::get).toList().containsAll(styles) : hubs.size() < styles.size())
				return false;
		return true;
	}

	private static List<String> list(String property, List<String> all) {
		if (property == null || property.isBlank())
			return all;
		return Arrays.stream(property.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
	}

	/**
	 * Runs off the server thread. Hubs are taken in rings outwards from spawn, each ring's cells planned side by side,
	 * until there is one of every kind for every style; of each kind, every style first gets a hub whose biome chose
	 * it, then the nearest hub left over.
	 */
	private static List<Exhibit> plan(ServerLevel level, NetworkPlan plan, BlockPos spawn, List<String> styles,
		List<Hub.Kind> kinds) {
		boolean onlyNatural = Boolean.parseBoolean(System.getProperty("railgen.show.natural"));
		int scx = NetworkPlan.cellOf(spawn.getX());
		int scz = NetworkPlan.cellOf(spawn.getZ());
		Map<Hub.Kind, List<Hub>> found = new EnumMap<>(Hub.Kind.class);
		kinds.forEach(kind -> found.put(kind, new ArrayList<>()));
		Map<Hub, String> natural = new HashMap<>();
		AtomicInteger count = new AtomicInteger();
		ExecutorService pool = Executors.newFixedThreadPool(PLANNING_THREADS, task -> {
			Thread worker = new Thread(task, "railgen-styles-" + count.incrementAndGet());
			worker.setDaemon(true);
			return worker;
		});
		try {
			for (int ring = 0; ring <= RINGS && !enough(found, natural, styles, onlyNatural); ring++) {
				List<CompletableFuture<Hub>> cells = new ArrayList<>();
				for (int dx = -ring; dx <= ring; dx++)
					for (int dz = -ring; dz <= ring; dz++) {
						if (Math.max(Math.abs(dx), Math.abs(dz)) != ring)
							continue;
						int cx = scx + dx;
						int cz = scz + dz;
						cells.add(CompletableFuture.supplyAsync(() -> plan.hub(cx, cz), pool));
					}
				for (CompletableFuture<Hub> cell : cells) {
					Hub hub = cell.join();
					if (hub != null && found.containsKey(hub.kind())) {
						found.get(hub.kind()).add(hub);
						natural.put(hub, StationStyles.natural(level, hub));
					}
				}
			}
			List<CompletableFuture<Exhibit>> exhibits = new ArrayList<>();
			for (Hub.Kind kind : kinds) {
				List<Hub> hubs = found.get(kind);
				Hub[] chosen = new Hub[styles.size()];
				Set<Hub> used = new HashSet<>();
				for (int i = 0; i < chosen.length; i++) {
					String style = styles.get(i);
					chosen[i] = hubs.stream().filter(hub -> !used.contains(hub) && natural.get(hub).equals(style))
						.findFirst().orElse(null);
					if (chosen[i] != null)
						used.add(chosen[i]);
				}
				for (int i = 0; i < chosen.length; i++) {
					String style = styles.get(i);
					boolean isNatural = chosen[i] != null;
					if (!isNatural && onlyNatural) {
						LOGGER.warn("Style show: no {} within {} cells of spawn has the style {} from its biome", kind,
							RINGS, style);
						continue;
					}
					if (!isNatural) {
						chosen[i] = hubs.stream().filter(hub -> !used.contains(hub)).findFirst().orElse(null);
						if (chosen[i] == null) {
							LOGGER.warn("Style show: no {} left within {} cells of spawn for the style {}", kind, RINGS,
								style);
							continue;
						}
						used.add(chosen[i]);
					}
					Hub hub = chosen[i];
					StationStyles.show(hub.cellX(), hub.cellZ(), style);
					exhibits.add(CompletableFuture.supplyAsync(() -> new Exhibit(plan.hubPlan(hub.cellX(), hub.cellZ()),
						style, isNatural), pool));
				}
			}
			return exhibits.stream().map(CompletableFuture::join).toList();
		} finally {
			pool.shutdownNow();
		}
	}

	static void tick() {
		if (active != null)
			active.step();
	}

	/** A server stopping mid-show must not leave the spawn chunk forced in the saved world. */
	static void stop() {
		StyleShow show = active;
		active = null;
		if (show != null && show.keptAwake != null)
			show.level.setChunkForced(show.keptAwake.x, show.keptAwake.z, false);
	}

	private void step() {
		if (waiting == null) {
			if (!planning.isDone())
				return;
			try {
				waiting = new ArrayDeque<>(planning.join());
			} catch (RuntimeException e) {
				LOGGER.error("Style show: planning crashed", e);
				finish(false);
				return;
			}
			total = waiting.size();
			LOGGER.info("Style show: {} stations to build", total);
			// stations join Create's graph from their block entity's tick, which needs a forced chunk without players
			ChunkPos spawn = new ChunkPos(level.getSharedSpawnPos());
			if (!level.getForcedChunks().contains(spawn.toLong())) {
				level.setChunkForced(spawn.x, spawn.z, true);
				keptAwake = spawn;
			}
		}
		if (batch.isEmpty()) {
			if (waiting.isEmpty()) {
				report();
				return;
			}
			load();
			return;
		}
		ticks++;
		long missing = chunks.stream().filter(c -> level.getChunkSource().getChunkNow(ChunkPos.getX(c), ChunkPos.getZ(
			c)) == null).count();
		if (missing > 0) {
			if (ticks > LOAD_TIMEOUT_TICKS) {
				problems.add(missing + " chunks never loaded around " + batch.stream().map(Exhibit::name).toList());
				release();
			}
			return;
		}
		settled = RailRuntime.idle(level) ? settled + 1 : 0;
		if (settled < SETTLE_TICKS)
			return;
		try {
			check();
		} catch (RuntimeException e) {
			LOGGER.error("Style show: checking {} crashed", batch.stream().map(Exhibit::name).toList(), e);
			problems.add("checking " + batch.stream().map(Exhibit::name).toList() + " crashed: " + e);
		}
		release();
	}

	private void load() {
		List<Exhibit> next = new ArrayList<>();
		while (next.size() < BATCH && !waiting.isEmpty())
			next.add(waiting.poll());
		batch = next;
		chunks = new LinkedHashSet<>();
		for (Exhibit exhibit : batch) {
			for (Layout layout : exhibit.plan().paths())
				SelfTest.addChunks(chunks, layout);
			SelfTest.addFootprint(chunks, exhibit.plan().hub());
		}
		for (long c : chunks) {
			ChunkPos pos = new ChunkPos(c);
			level.getChunkSource().addRegionTicket(SelfTest.ACTIVE, pos, 2, pos, true);
		}
		ticks = 0;
		settled = 0;
		LOGGER.info("Style show: generating {} chunks for {} ({} of {} stations done)", chunks.size(), batch.stream()
			.map(Exhibit::name).toList(), total - waiting.size() - batch.size(), total);
	}

	private void release() {
		for (long c : chunks) {
			ChunkPos pos = new ChunkPos(c);
			level.getChunkSource().removeRegionTicket(SelfTest.ACTIVE, pos, 2, pos, true);
		}
		batch = List.of();
		chunks = Set.of();
	}

	private void check() {
		for (Exhibit exhibit : batch) {
			HubPlan plan = exhibit.plan();
			Hub hub = plan.hub();
			String name = exhibit.name() + " (" + hub.name() + " at " + hub.x() + " " + hub.y() + " " + hub.z() + ")";
			List<String> found = new ArrayList<>();
			for (Layout layout : plan.paths()) {
				SelfTest.checkBlocks(level, layout, name, found);
				SelfTest.checkGauge(level, layout, name, gauge, found);
			}
			SelfTest.checkStations(level, List.of(plan), found);
			SelfTest.checkBoards(level, List.of(plan), found);
			found.forEach(problem -> problems.add(exhibit.name() + ": " + problem));
			try {
				Files.createDirectories(dir);
				MapImages.writeHub3d(level, hub, dir.resolve("style-" + exhibit.name() + "-3d.png"));
			} catch (Exception e) {
				problems.add("cannot write the image of " + name + ": " + e);
			}
			tour.hub(plan, exhibit.name() + "-");
			LOGGER.info("Style show: {} built{}", name, found.isEmpty() ? "" : " with " + found.size() + " problems");
		}
	}

	private void report() {
		Path file = dir.resolve("tour.txt");
		try {
			tour.write(file);
			LOGGER.info("Style show: {} camera stops for the tour in {}", tour.size(), file);
		} catch (Exception e) {
			LOGGER.error("Style show: cannot write the tour", e);
			problems.add("cannot write the tour: " + e);
		}
		LOGGER.info("Style show: loading gauge checked over {} track columns; {} blocks of leaves and logs in it, which "
			+ "the track's chunks clear when they load", gauge[0], gauge[1]);
		if (problems.isEmpty())
			LOGGER.info("RAILGEN STYLES PASS: {} stations, images in {}", total, dir);
		else {
			LOGGER.info("RAILGEN STYLES FAIL: {} problems", problems.size());
			for (String problem : problems.subList(0, Math.min(problems.size(), MAX_LISTED_PROBLEMS)))
				LOGGER.info(" - {}", problem);
		}
		finish(problems.isEmpty());
	}

	private void finish(boolean passed) {
		if (keptAwake != null)
			level.setChunkForced(keptAwake.x, keptAwake.z, false);
		keptAwake = null;
		active = null;
		if (System.getProperty("railgen.selftest.exit") != null) {
			LOGGER.info("Style show finished ({}), stopping the server", passed ? "pass" : "fail");
			level.getServer().halt(false);
		}
	}
}
