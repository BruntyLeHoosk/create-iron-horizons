package cz.brunty.railgen.debug;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.Create;
import com.simibubi.create.content.decoration.copycat.CopycatBlock;
import com.simibubi.create.content.trains.entity.Train;

import cz.brunty.railgen.RailgenConfig;
import cz.brunty.railgen.runtime.RailRuntime;
import cz.brunty.railgen.trains.Consist;
import cz.brunty.railgen.trains.Livery;
import cz.brunty.railgen.trains.TrainAssembler;
import cz.brunty.railgen.trains.TrainDesign;
import cz.brunty.railgen.trains.TrainRecords;
import cz.brunty.railgen.trains.TrainService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * A development check of the trains, for a server started with {@code -Drailgen.traintest}: it draws the train
 * designs into {@code railgen-traintest/} and sees that Create would gather every block of them, sees that no train is
 * prepared while nobody is online, then keeps the level awake and waits until the trains of the config run, each
 * carries every block of its design and has gone round its whole schedule back to where it was built, then crashes
 * one and waits until the train that takes its place has called at a second stop, writes the camera stops of
 * {@link TrainShots} into {@code railgen-traintest/tour.txt} and stops the server with PASS or FAIL in the log.
 */
public final class TrainTest {

	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");
	private static final int TIMEOUT_TICKS = 20 * 60 * 40;
	/** This long the test first leaves the server as it starts: with nobody online, no train may be prepared. */
	private static final int ASLEEP_TICKS = 20 * 40;
	private static final int REPORT_TICKS = 20 * 30;

	private static TrainTest active;

	private final ServerLevel level;
	/** The stations each train has called at, in order; the first is the one it was built at. */
	private final Map<UUID, List<String>> calls = new HashMap<>();
	/** The trains that have been round their line once; they need not be back at the start at the same time. */
	private final Set<UUID> roundTrips = new HashSet<>();
	/** The tick each train was first seen at a station, and the trains whose blocks have been counted. */
	private final Map<UUID, Integer> built = new HashMap<>();
	private final Set<UUID> counted = new HashSet<>();
	/** The trains the world had before the test began, built perhaps by another version from another design. */
	private final Set<UUID> older = new HashSet<>();
	/** What is wrong with the designs or the trains built from them. */
	private final List<String> problems = new ArrayList<>();
	/** The train the test crashed once every train had gone round its line, and its number. */
	private UUID crashed;
	private int crashedNumber;
	private ChunkPos keptAwake;
	private TickWatchdog watchdog;
	private int ticks;

	private TrainTest(ServerLevel level) {
		this.level = level;
	}

	public static void onServerStarted(ServerStartedEvent event) {
		if (System.getProperty("railgen.traintest") == null)
			return;
		active = new TrainTest(event.getServer().overworld());
		active.start();
	}

	public static void onServerTick(ServerTickEvent.Post event) {
		if (active != null)
			active.tick();
	}

	public static void onServerStopping(ServerStoppingEvent event) {
		TrainTest test = active;
		active = null;
		if (test != null)
			test.release();
	}

	private void start() {
		TrainRecords.of(level).entries().forEach(e -> older.add(e.train()));
		try {
			Path dir = level.getServer().getServerDirectory().resolve("railgen-traintest");
			Files.createDirectories(dir);
			draw(TrainDesign.regional(1), dir.resolve("regional.png"));
			draw(TrainDesign.colossus(Consist.MIN_COACHES), dir.resolve("colossus.png"));
			draw(TrainDesign.colossus(Consist.MAX_COACHES), dir.resolve("colossus-longest.png"));
		} catch (Exception e) {
			LOGGER.error("Train test: could not draw the trains", e);
		}
		for (int number = 1; number <= Livery.COUNT; number++)
			checkJoined("regional train " + number, TrainDesign.regional(number));
		for (int coaches = Consist.MIN_COACHES; coaches <= Consist.MAX_COACHES; coaches++)
			checkJoined("the Colossus with " + coaches + " coaches", TrainDesign.colossus(coaches));
		watchdog = new TickWatchdog(level.getServer());
	}

	private void checkJoined(String name, TrainDesign design) {
		List<TrainDesign.Part> loose = design.loose();
		if (!loose.isEmpty())
			problems.add(loose.size() + " blocks of " + name + " are not joined to a bogey of their carriage, the "
				+ "first " + loose.getFirst());
	}

	/** Builds the design high above the spawn, draws it and takes it away again. */
	private void draw(TrainDesign design, Path file) throws Exception {
		BlockPos base = new BlockPos(level.getSharedSpawnPos().getX(), level.getMaxBuildHeight() - 10,
			level.getSharedSpawnPos().getZ());
		List<BlockPos> placed = new ArrayList<>();
		try {
			for (TrainDesign.Part p : design.parts()) {
				BlockPos pos = TrainAssembler.at(base, Direction.EAST, p.a(), p.h(), p.s());
				TrainAssembler.place(level, pos, p, Rotation.NONE);
				placed.add(pos);
			}
			Consist consist = design.consist();
			BufferedImage img = Isometric.render(level, base.getX() + consist.front(), base.getY() + 1,
				base.getZ() - 1, base.getX() + consist.end(), base.getY() + TrainDesign.HEIGHT, base.getZ() + 1,
				pos -> true);
			ImageIO.write(img, "png", file.toFile());
			LOGGER.info("Train test: drew {} blocks of {} long on {} bogeys into {}", placed.size(), consist.overall(),
				consist.bogeys(), file);
		} finally {
			for (BlockPos pos : placed)
				TrainAssembler.remove(level, pos);
		}
	}

	/** Without players the level stops ticking block entities, and stations join the graph from their tick. */
	private void wake() {
		keptAwake = SelfTest.forceSpawnChunk(level);
	}

	private void tick() {
		watchdog.tickEnded();
		ticks++;
		if (ticks % 20 != 0 || !RailgenConfig.SPEC.isLoaded())
			return;
		if (ticks <= ASLEEP_TICKS) {
			boolean asleep = !RailRuntime.ticksBlockEntities(level);
			if (asleep && TrainService.preparing()) {
				LOGGER.info("RAILGEN TRAINTEST FAIL: a train was prepared {} s after the start, with nobody online and "
					+ "no chunk forced, longest tick {} ms", ticks / 20, watchdog.stop());
				active = null;
				release();
				SelfTest.finish(level, false);
			} else if (ticks == ASLEEP_TICKS) {
				LOGGER.info(asleep
					? "Train test: no train was prepared in {} s with nobody online; keeping the level awake now"
					: "Train test: this world has a forced chunk, so that no train is prepared while nobody is online "
						+ "was not checked in its first {} s", ASLEEP_TICKS / 20);
				wake();
			}
			return;
		}
		List<TrainRecords.Entry> entries = TrainRecords.of(level).entries();
		for (TrainRecords.Entry e : entries) {
			Train train = Create.RAILWAYS.trains.get(e.train());
			if (train == null)
				continue;
			count(e, train);
			if (train.getCurrentStation() == null)
				continue;
			built.putIfAbsent(e.train(), ticks);
			List<String> list = calls.computeIfAbsent(e.train(), id -> new ArrayList<>());
			String at = train.getCurrentStation().name;
			if (list.isEmpty() || !list.getLast().equals(at))
				list.add(at);
			if (roundTrip(e) && roundTrips.add(e.train()))
				LOGGER.info("Train test: {} went round its line of {} stops in {} s", TrainService.name(e.number())
					.getString(), e.stops().size(), (ticks - built.get(e.train())) / 20);
		}
		if (ticks % REPORT_TICKS == 0) {
			for (Component line : TrainService.status(level))
				LOGGER.info("Train test: {}", line.getString());
			for (TrainRecords.Entry e : entries)
				diagnose(e);
		}
		int expected = !RailgenConfig.TRAINS.get() ? 0
			: RailgenConfig.REGIONAL_TRAINS.get() + (RailgenConfig.COLOSSUS.get() ? 1 : 0);
		boolean allRound = entries.size() == expected && entries.stream().allMatch(e -> roundTrips.contains(e
			.train()));
		if (allRound && crashed == null && expected > 0) {
			TrainRecords.Entry last = entries.stream().max(Comparator.comparingInt(TrainRecords.Entry::number))
				.orElseThrow();
			crashed = last.train();
			crashedNumber = last.number();
			LOGGER.info("Train test: every train has gone round its line; crashing {}, which has to be replaced",
				TrainService.name(last.number()).getString());
			Create.RAILWAYS.trains.get(crashed).crash();
			return;
		}
		boolean done = expected == 0 ? entries.isEmpty() : crashed != null && replaced(entries);
		if (done || ticks > TIMEOUT_TICKS) {
			for (Component line : TrainService.status(level))
				LOGGER.info("Train test: {}", line.getString());
			for (TrainRecords.Entry e : entries)
				LOGGER.info("Train test: {} called at {}", TrainService.name(e.number()).getString(),
					calls.getOrDefault(e.train(), List.of()));
			for (TrainRecords.Entry e : entries)
				if (!counted.contains(e.train()))
					problems.add("the blocks of " + TrainService.name(e.number()).getString() + " were never counted");
			writeTour();
			long longestTick = watchdog.stop();
			boolean stalled = longestTick > TickWatchdog.LIMIT_MILLIS;
			if (!done)
				LOGGER.info("RAILGEN TRAINTEST FAIL: timed out after {} s, longest tick {} ms", ticks / 20,
					longestTick);
			else if (!problems.isEmpty())
				LOGGER.info("RAILGEN TRAINTEST FAIL: {}", String.join("; ", problems));
			else if (stalled)
				LOGGER.info("RAILGEN TRAINTEST FAIL: a server tick took {} ms, more than the {} ms allowed",
					longestTick, TickWatchdog.LIMIT_MILLIS);
			else
				LOGGER.info("RAILGEN TRAINTEST PASS after {} s, longest tick {} ms", ticks / 20, longestTick);
			active = null;
			release();
			SelfTest.finish(level, done && !stalled && problems.isEmpty());
		}
	}

	/** Once Create has made a train's carriages entities: whether they carry every block of the design. */
	private void count(TrainRecords.Entry e, Train train) {
		if (counted.contains(e.train()) || train.carriages.stream().anyMatch(c -> c.anyAvailableEntity() == null))
			return;
		counted.add(e.train());
		String name = TrainService.name(e.number()).getString();
		if (older.contains(e.train())) {
			LOGGER.info("Train test: {} was built before this test began; its blocks are not counted", name);
			return;
		}
		List<StructureBlockInfo> blocks = train.carriages.stream().flatMap(c -> c.anyAvailableEntity().getContraption()
			.getBlocks().values().stream()).toList();
		int carried = blocks.size();
		long copied = blocks.stream().filter(TrainTest::copies).count();
		TrainDesign design = e.colossus() ? TrainDesign.colossus(train.carriages.size() - 2) : TrainDesign.regional(e
			.number());
		int designed = design.parts().size();
		long copycats = design.parts().stream().filter(p -> p.material() != null).count();
		LOGGER.info("Train test: {} carries {} of the {} blocks of its design in {} carriages, {} of its {} copycats "
			+ "with their material", name, carried, designed, train.carriages.size(), copied, copycats);
		if (carried != designed)
			problems.add(name + " carries " + carried + " of the " + designed + " blocks of its design");
		if (copied != copycats)
			problems.add(name + " carries " + copied + " of its " + copycats + " copycats with their material");
		if (!e.colossus() && train.carriages.size() != Consist.regional().cars().size())
			problems.add(name + " has " + train.carriages.size() + " carriages");
	}

	/** Whether the block is a copycat that a contraption carries with the material it looks like. */
	private static boolean copies(StructureBlockInfo info) {
		return info.state().getBlock() instanceof CopycatBlock && info.nbt() != null && !info.nbt().getCompound(
			"Material").getString("Name").equals(AllBlocks.COPYCAT_BASE.getId().toString());
	}

	private void writeTour() {
		Path file = level.getServer().getServerDirectory().resolve("railgen-traintest").resolve("tour.txt");
		try {
			Files.write(file, TrainShots.tour(level, level.getSharedSpawnPos()));
		} catch (IOException | RuntimeException e) {
			LOGGER.error("Train test: cannot write the tour", e);
		}
	}

	/** The train that took the crashed one's place has left the station it was built at and called at another. */
	private boolean replaced(List<TrainRecords.Entry> entries) {
		return entries.stream().anyMatch(e -> e.number() == crashedNumber && !e.train().equals(crashed)
			&& calls.getOrDefault(e.train(), List.of()).size() > 1);
	}

	/** The train has called at every stop of its schedule and come back to the station it was built at. */
	private boolean roundTrip(TrainRecords.Entry e) {
		List<String> list = calls.getOrDefault(e.train(), List.of());
		int legs = 2 * (e.stops().size() - 1);
		return list.size() > legs && Set.copyOf(list).containsAll(e.stops())
			&& list.getLast().equals(list.getFirst());
	}

	private static void diagnose(TrainRecords.Entry e) {
		Train t = Create.RAILWAYS.trains.get(e.train());
		if (t == null)
			return;
		LOGGER.info("Train test: {} speed={} derailed={} graph={} schedule={} paused={} state={} entry={} dest={} "
			+ "drivers={}/{} entities={} status nav={} track={} conductor={}", TrainService.name(e.number()).getString(),
			t.speed, t.derailed, t.graph != null, t.runtime.getSchedule() != null, t.runtime.paused, t.runtime.state,
			t.runtime.currentEntry, t.navigation.destination == null ? null : t.navigation.destination.name,
			t.hasForwardConductor(), t.hasBackwardConductor(),
			t.carriages.stream().filter(c -> c.anyAvailableEntity() != null).count(), t.status.navigation,
			t.status.track, t.status.conductor);
	}

	private void release() {
		watchdog.stop();
		if (keptAwake != null)
			level.setChunkForced(keptAwake.x, keptAwake.z, false);
		keptAwake = null;
	}
}
