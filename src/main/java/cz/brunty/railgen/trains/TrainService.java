package cz.brunty.railgen.trains;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.RemoveTrainPacket;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleEntry;
import com.simibubi.create.content.trains.schedule.condition.ScheduleWaitCondition;
import com.simibubi.create.content.trains.schedule.condition.ScheduledDelay;
import com.simibubi.create.content.trains.schedule.condition.TimedWaitCondition;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import com.simibubi.create.content.trains.station.GlobalStation;
import com.simibubi.create.content.trains.station.StationBlockEntity;

import cz.brunty.railgen.RailgenConfig;
import cz.brunty.railgen.command.Chat;
import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.plan.NetworkPlan;
import cz.brunty.railgen.runtime.PlanAhead;
import cz.brunty.railgen.runtime.RailRuntime;
import cz.brunty.railgen.world.Plans;
import net.createmod.catnip.platform.CatnipServices;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Runs the trains of the mod's config: picks a line for each, has its track generated, builds the train at one of
 * its stations and gives it a schedule; takes trains away when the config asks for fewer, and replaces those that
 * cannot go on. One train is prepared at a time, and only while the level ticks its block entities: a line's stations
 * join the track graph from their ticks.
 */
public final class TrainService {

	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");
	private static final int INTERVAL = 20;
	/**
	 * How long a line may go without a new ticket, or stay unready once it has them all, before it is given up and
	 * another is picked. A line that keeps getting tickets is on its way, however slowly the server generates it.
	 */
	private static final int PREPARE_TIMEOUT_TICKS = 20 * 60 * 10;
	/** After running the trains failed, how long before trying again. */
	private static final int RETRY_TICKS = 20 * 60 * 5;
	/** Ticks the line must have been idle before the train is built, so the last stations have their names. */
	private static final int SETTLE_TICKS = 60;
	/**
	 * Create only sees a train's drivers once its carriages have been entities, which needs chunks that tick
	 * entities; a train whose drivers were never seen does not leave. This long the chunks under a new train are kept
	 * ticking at most.
	 */
	private static final int DEPART_TIMEOUT_TICKS = 20 * 60;

	private static final TicketType<ChunkPos> LINE = TicketType.create("create_railgen_line",
		Comparator.comparingLong(ChunkPos::toLong));
	/** Track only needs to be generated; a station must tick to join the graph and to build the train beside it. */
	private static final int TRACK_TICKET = 0;
	private static final int STATION_TICKET = 2;
	/**
	 * Tickets of a line that is no longer needed are let go this many at a time. Letting go of a whole line at once
	 * has the server unload thousands of chunks in one tick, each half-generated one beside the line after reading
	 * the disk: a tick of ten seconds.
	 */
	private static final int RELEASED_PER_INTERVAL = 8;

	/**
	 * How many chunks of a line are on their way at a time, see {@link TicketFeed}: about as many as the server
	 * generates in a second, and while a player waits for chunks of their own, as many as the game has on their way
	 * for that player.
	 */
	private static final int ON_THE_WAY = 32;
	private static final int ON_THE_WAY_BESIDE_PLAYERS = 4;

	private record LineTicket(long chunk, int radius) {}

	/** What a search for a line depends on besides the plan: the trains wanted and the cells no line may use. */
	private record Wanted(int regional, boolean colossus, Set<Long> used) {}

	private static Job job;
	/** The last search for a line; the next begins only once it has ended, even if its train is no longer wanted. */
	private static CompletableFuture<Lines.Line> searching;
	/** The search running or waiting to run is no longer wanted; one that has not begun finds nothing. */
	private static volatile boolean abandoned;
	private static long retryAt;
	private static final Set<LineTicket> releasing = new LinkedHashSet<>();
	private static final LineSearches<Wanted> searches = new LineSearches<>();
	private static final Map<UUID, TrainHealth> health = new HashMap<>();
	/** How often a train had to be replaced on a line, by {@link Lines#key}; the second time the line is skipped. */
	private static final Map<Long, Integer> lineFailures = new HashMap<>();
	/** Whether trains wait to be prepared because the level does not tick block entities, to say so once. */
	private static boolean heldBack;
	private static final Set<Long> skippedLines = new HashSet<>();
	/** Cells whose hub no train can run through, such as one generated before stations stopped trains both ways. */
	private static final Set<Long> skippedCells = new HashSet<>();
	private static String lastProblem;
	/** Why Create's config keeps a kind of train off the network; checked before a line is generated for it. */
	private static String limitProblem;
	/** The train whose preparation failed last, so the other kind is tried next; -1 if none failed. */
	private static int lastFailed = -1;

	/** A train being prepared: its line is planned, then its track generated, then it is built. */
	private static final class Job {
		final int number;
		final Wanted wanted;
		final CompletableFuture<Lines.Line> planning;
		Lines.Line line;
		TicketFeed<LineTicket> tickets;
		/** Ticks since the line last got a ticket. */
		int ticks;
		int settled;
		/** Once built: the train, and the chunks under it kept ticking until Create has seen its drivers. */
		UUID train;
		Set<Long> trainChunks = Set.of();
		/** Chunks beyond the line's own that were asked for, because Create reads them when it assembles the train. */
		final Set<Long> ahead = new HashSet<>();
		/** The entry of its schedule the train starts from: a call at the stop it is built at. */
		int firstEntry;
		int departing;
		private TrainDesign smallest;

		Job(int number, Wanted wanted, CompletableFuture<Lines.Line> planning) {
			this.number = number;
			this.wanted = wanted;
			this.planning = planning;
		}

		boolean colossus() {
			return number == 0;
		}

		/** The smallest train the job can build, to hold against Create's limits. */
		TrainDesign smallest() {
			if (smallest == null)
				smallest = colossus() ? TrainDesign.colossus(Consist.MIN_COACHES) : TrainDesign.regional(number);
			return smallest;
		}
	}

	private TrainService() {}

	public static void onLevelTick(LevelTickEvent.Post event) {
		if (!(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD)
			return;
		boolean feeding = job != null && job.tickets != null && !job.tickets.done();
		boolean due = level.getGameTime() % INTERVAL == 0;
		if (!due && !feeding || !RailgenConfig.SPEC.isLoaded())
			return;
		NetworkPlan plan = Plans.get(level);
		if (plan == null)
			return;
		try {
			// when due, the line is fed once the job has been looked at
			if (due)
				tick(level, plan);
			else if (wanted(level, job))
				feed(level, job);
		} catch (RuntimeException e) {
			LOGGER.error("Running the network's trains failed", e);
			cancel(level);
			searches.forget();
			retryAt = level.getGameTime() + RETRY_TICKS;
		}
	}

	public static void onServerStopped(ServerStoppedEvent event) {
		job = null;
		searching = null;
		retryAt = 0;
		releasing.clear();
		searches.forget();
		health.clear();
		lineFailures.clear();
		heldBack = false;
		skippedLines.clear();
		skippedCells.clear();
		lastProblem = null;
		limitProblem = null;
		lastFailed = -1;
	}

	private static void tick(ServerLevel level, NetworkPlan plan) {
		letGo(level);
		TrainRecords records = TrainRecords.of(level);
		for (TrainRecords.Entry e : records.entries())
			if (Create.RAILWAYS.trains.get(e.train()) == null) {
				LOGGER.info("Train {} of the network is gone; another takes its place", label(e.number()));
				records.remove(e);
			}

		boolean enabled = RailgenConfig.TRAINS.get();
		int regional = enabled ? RailgenConfig.REGIONAL_TRAINS.get() : 0;
		boolean colossus = enabled && RailgenConfig.COLOSSUS.get();
		List<TrainRecords.Entry> sorted = new ArrayList<>(records.entries());
		sorted.sort(Comparator.comparingInt(TrainRecords.Entry::number).reversed());
		int running = (int) sorted.stream().filter(e -> !e.colossus()).count();
		for (TrainRecords.Entry e : sorted)
			if (e.colossus() ? !colossus : running-- > regional)
				takeAway(records, e);

		int dwell = RailgenConfig.DWELL_SECONDS.get();
		for (TrainRecords.Entry e : records.entries())
			if (e.dwell() != dwell) {
				Train train = Create.RAILWAYS.trains.get(e.train());
				if (train != null)
					setDwell(train, e.stops(), e.dwell(), dwell);
				records.replace(e, e.withDwell(dwell));
			}

		boolean awake = RailRuntime.ticksBlockEntities(level);
		if (awake) {
			heldBack = false;
			mend(level, records);
		} else
			// nothing off the graph comes back while the level sleeps, and no train could be built in its place
			health.clear();

		if (job != null && (job.colossus() ? !colossus : job.number > regional)) {
			cancel(level);
			return;
		}
		if (job != null && job.train == null && TrainAssembler.beyondLimits(job.smallest()) != null) {
			// Create's config changed while the line was prepared; the next tick says why
			cancel(level);
			return;
		}
		if (job != null && job.train == null && !awake) {
			// the line would be generated, yet never be ready: its stations do not join the graph
			holdBack();
			cancel(level);
			return;
		}
		if (job == null) {
			if (!awake) {
				if (needed(records, regional, colossus) >= 0)
					holdBack();
				return;
			}
			Wanted wanted = new Wanted(regional, colossus, used(records));
			// a train gone or another config may have opened a line
			if (searches.changed(wanted))
				retryAt = 0;
			if (level.getGameTime() < retryAt)
				return;
			int number = needed(records, regional, colossus);
			String colossusLimit = number == 0
				? TrainAssembler.beyondLimits(TrainDesign.colossus(Consist.MIN_COACHES)) : null;
			if (colossusLimit != null)
				number = needed(records, regional, false);
			String regionalLimit = number > 0 ? TrainAssembler.beyondLimits(TrainDesign.regional(number)) : null;
			limits(colossusLimit, regionalLimit);
			if (number < 0 || regionalLimit != null)
				return;
			// a search that was given up still runs; two would only compete for the planning threads
			if (searching != null && !searching.isDone())
				return;
			start(level, plan, wanted, number);
			return;
		}
		advance(level, records);
	}

	private static void holdBack() {
		if (!heldBack)
			LOGGER.info("Nobody is online, so stations do not tick and cannot join the track graph; the network's "
				+ "trains are prepared once somebody is");
		heldBack = true;
	}

	/**
	 * Takes away the trains that cannot go on by themselves, for {@link #needed} to have them built again: on the same
	 * line first, on another once that happened twice. A train whose schedule a player replaced, removed or paused
	 * is theirs to look after.
	 */
	private static void mend(ServerLevel level, TrainRecords records) {
		List<TrainRecords.Entry> entries = records.entries();
		health.keySet().removeIf(id -> entries.stream().noneMatch(e -> e.train().equals(id)));
		for (TrainRecords.Entry e : entries) {
			Train train = Create.RAILWAYS.trains.get(e.train());
			Schedule schedule = train == null ? null : train.runtime.getSchedule();
			if (schedule == null || !train.runtime.isAutoSchedule || train.runtime.paused
				|| !ours(schedule, e.stops(), e.dwell())) {
				health.remove(e.train());
				continue;
			}
			boolean offTrack = train.derailed || train.graph == null;
			String ailment = health.computeIfAbsent(e.train(), id -> new TrainHealth()).ailment(level.getGameTime(),
				offTrack, offTrack ? null : missingStop(train.graph, e.stops()), train.runtime.currentEntry,
				e.dwell() * 20);
			if (ailment == null)
				continue;
			LOGGER.warn("{} {}; another takes its place", label(e.number()), ailment);
			long line = Lines.key(e.cells()[0], e.cells()[e.cells().length - 1]);
			if (lineFailures.merge(line, 1, Integer::sum) >= 2)
				skippedLines.add(line);
			takeAway(records, e);
			health.remove(e.train());
		}
	}

	/** A stop that no station on the graph is called, or null. */
	private static String missingStop(TrackGraph graph, List<String> stops) {
		Set<String> names = new HashSet<>();
		for (GlobalStation station : graph.getPoints(EdgePointType.STATION))
			names.add(station.name);
		for (String stop : stops)
			if (!names.contains(stop))
				return stop;
		return null;
	}

	/** The cells no new line may use: those of the running trains' lines and those no train can run through. */
	private static Set<Long> used(TrainRecords records) {
		Set<Long> used = new HashSet<>(skippedCells);
		for (TrainRecords.Entry e : records.entries())
			for (long cell : e.cells())
				used.add(cell);
		return used;
	}

	private static void limits(String colossus, String regional) {
		List<String> why = new ArrayList<>();
		if (colossus != null)
			why.add(label(0) + " cannot be built: " + colossus);
		if (regional != null)
			why.add("Regional trains cannot be built: " + regional);
		String problem = why.isEmpty() ? null : String.join("; ", why);
		if (problem != null && !problem.equals(limitProblem))
			LOGGER.warn(problem);
		limitProblem = problem;
	}

	/**
	 * 0 for the Colossus, the lowest free number for a regional train, or -1 if none is missing. The Colossus comes
	 * first, unless it failed last: then a missing regional train has its turn, so neither kind holds the other up.
	 */
	private static int needed(TrainRecords records, int regional, boolean colossus) {
		List<TrainRecords.Entry> entries = records.entries();
		boolean colossusMissing = colossus && entries.stream().noneMatch(TrainRecords.Entry::colossus);
		if (colossusMissing && lastFailed != 0)
			return 0;
		for (int n = 1; n <= regional; n++) {
			int number = n;
			if (entries.stream().noneMatch(e -> e.number() == number))
				return number;
		}
		return colossusMissing ? 0 : -1;
	}

	private static void start(ServerLevel level, NetworkPlan plan, Wanted wanted, int number) {
		Set<Long> used = wanted.used();
		Set<Long> skipped = Set.copyOf(skippedLines);
		BlockPos spawn = level.getSharedSpawnPos();
		int scx = NetworkPlan.cellOf(spawn.getX());
		int scz = NetworkPlan.cellOf(spawn.getZ());
		boolean colossus = number == 0;
		abandoned = false;
		searching = CompletableFuture.supplyAsync(() -> abandoned ? null : Lines.find(plan, scx, scz, colossus, used,
			skipped), PlanAhead.executor());
		job = new Job(number, wanted, searching);
	}

	private static void advance(ServerLevel level, TrainRecords records) {
		Job j = job;
		if (j.line == null) {
			if (!j.planning.isDone())
				return;
			Lines.Line line;
			try {
				line = j.planning.join();
			} catch (RuntimeException e) {
				LOGGER.error("Planning a line for {} failed", label(j.number), e);
				line = null;
			}
			if (line == null) {
				problem("No line was found for " + label(j.number) + " within " + Lines.MAX_RING
					+ " cells of the spawn; looking again from time to time");
				lastFailed = j.number;
				job = null;
				retryAt = level.getGameTime() + searches.foundNone(j.wanted);
				// what made those lines fail, a player on the track or a busy server, may be gone by then
				skippedLines.clear();
				lineFailures.clear();
				return;
			}
			j.line = line;
			LOGGER.info("{} will run between {}", label(j.number), names(line));
		}
		if (j.train != null) {
			depart(level, j);
			return;
		}

		if (j.tickets == null) {
			List<Long> chunks = new ArrayList<>(j.line.trackChunks());
			chunks.addAll(j.line.stationChunks());
			PlanAhead.along(level, chunks);
			j.tickets = new TicketFeed<>(lineTickets(j.line));
		}
		if (!j.tickets.done())
			feed(level, j);
		j.ticks += INTERVAL;

		Lines.Stop oneWay = oneWayStop(level, j.line);
		if (oneWay != null) {
			// no other line through that hub would do better
			skippedCells.add(oneWay.cell());
			giveUp(level, oneWay.name() + " only stops trains bound one way; its hub was generated by an older Iron "
				+ "Horizons");
			return;
		}
		List<StationBlockEntity> stations = loaded(level, j.line) ? ready(level, j.line) : null;
		if (stations != null && !aheadLoaded(level, j, stations))
			stations = null;
		j.settled = stations != null && RailRuntime.idle(level) ? j.settled + INTERVAL : 0;
		if (j.settled < SETTLE_TICKS) {
			if (j.ticks > PREPARE_TIMEOUT_TICKS)
				giveUp(level, "the track of " + names(j.line) + " was not ready " + PREPARE_TIMEOUT_TICKS / 20 / 60
					+ " minutes after its last chunks were asked for");
			return;
		}
		try {
			Train train = build(level, j, stations);
			int dwell = RailgenConfig.DWELL_SECONDS.get();
			List<String> stops = j.line.names();
			train.runtime.setSchedule(schedule(stops, dwell, j.firstEntry), true);
			records.add(new TrainRecords.Entry(train.id, j.number, stops, j.line.cells(), dwell));
			LOGGER.info("{} runs between {}", label(j.number), names(j.line));
			lastProblem = null;
			lastFailed = -1;
			j.train = train.id;
			trainTickets(level, j.trainChunks, true);
		} catch (TrainAssembler.Failure e) {
			giveUp(level, e.getMessage());
		}
	}

	/** Keeps the new train's chunks ticking until Create has seen the drivers at both of its ends. */
	private static void depart(ServerLevel level, Job j) {
		Train train = Create.RAILWAYS.trains.get(j.train);
		j.departing += INTERVAL;
		boolean seen = train != null && train.hasForwardConductor() && train.hasBackwardConductor();
		if (!seen && train != null && j.departing < DEPART_TIMEOUT_TICKS)
			return;
		if (!seen && train != null)
			problem(label(j.number) + " was built, but Create has not seen its drivers; it may wait until a player "
				+ "comes near");
		cancel(level);
	}

	/** Every chunk of the line is there to read; some may still be on their way while the stations are done. */
	private static boolean loaded(ServerLevel level, Lines.Line line) {
		for (Set<Long> chunks : List.of(line.trackChunks(), line.stationChunks()))
			for (long c : chunks)
				if (!here(level, c))
					return false;
		return true;
	}

	/**
	 * Whether the chunks Create reads when it assembles a train at one of the stations are loaded; one that is not is
	 * asked for, like the line's own.
	 */
	private static boolean aheadLoaded(ServerLevel level, Job j, List<StationBlockEntity> stations) {
		boolean loaded = true;
		for (StationBlockEntity sbe : j.colossus() ? stations : stations.subList(0, 1)) {
			ChunkPos missing = TrainAssembler.unloadedAhead(level, sbe);
			if (missing == null)
				continue;
			loaded = false;
			if (j.ahead.add(missing.toLong()))
				ticket(level, missing.toLong(), TRACK_TICKET, true);
		}
		return loaded;
	}

	/**
	 * The line's stations once they and their reverse ones all stand on one track graph with their names, in the
	 * order of its stops.
	 */
	private static List<StationBlockEntity> ready(ServerLevel level, Lines.Line line) {
		List<StationBlockEntity> stations = new ArrayList<>();
		TrackGraph graph = null;
		for (Lines.Stop stop : line.stops())
			for (BlockPos pos : List.of(stop.station(), stop.reverse())) {
				StationBlockEntity sbe = TrainAssembler.station(level, pos);
				if (sbe == null)
					return null;
				GlobalStation station = sbe.getStation();
				if (!stop.name().equals(station.name))
					return null;
				TrackGraph g = graphOf(station);
				if (g == null || graph != null && g != graph)
					return null;
				graph = g;
				if (pos.equals(stop.station()))
					stations.add(sbe);
			}
		return stations;
	}

	/** A stop whose station is there but the reverse one is not: no train could come back to it. */
	private static Lines.Stop oneWayStop(ServerLevel level, Lines.Line line) {
		for (Lines.Stop stop : line.stops()) {
			LevelChunk chunk = TrainAssembler.loadedChunk(level, stop.reverse());
			if (chunk != null && TrainAssembler.station(level, stop.station()) != null
				&& !(chunk.getBlockEntity(stop.reverse()) instanceof StationBlockEntity))
				return stop;
		}
		return null;
	}

	private static TrackGraph graphOf(GlobalStation station) {
		for (TrackGraph g : Create.RAILWAYS.trackNetworks.values())
			if (g.getPoint(EdgePointType.STATION, station.id) != null)
				return g;
		return null;
	}

	/**
	 * A regional train at its line's first station; the Colossus at the station it can set off from that has the most
	 * straight track for it.
	 */
	private static Train build(ServerLevel level, Job j, List<StationBlockEntity> stations)
		throws TrainAssembler.Failure {
		if (!j.colossus()) {
			TrainDesign design = TrainDesign.regional(j.number);
			j.trainChunks = TrainAssembler.chunksUnder(stations.getFirst(), design);
			return TrainAssembler.assemble(level, stations.getFirst(), design, name(j.number), (j.number - 1) % 16);
		}
		StationBlockEntity best = null;
		int bestStraight = -1;
		int last = stations.size() - 1;
		for (int at = 0; at <= last; at++) {
			int way = Lines.departure(j.line.stops(), at);
			int straight = way == 0 ? -1 : TrainAssembler.straight(level, stations.get(at));
			if (straight > bestStraight) {
				best = stations.get(at);
				bestStraight = straight;
				// up the line it starts with its call here on the way out, down the line with the one on the way back
				j.firstEntry = way > 0 || at == last ? at : 2 * last - at;
			}
		}
		int coaches = Consist.colossusCoaches(bestStraight, TrainAssembler.maxBogeys());
		if (coaches == 0)
			throw new TrainAssembler.Failure("no station of " + names(j.line) + " that the Colossus can set off from "
				+ "has the " + Consist.colossus(Consist.MIN_COACHES).end() + " blocks of straight track it needs; "
				+ "the most straight track is " + bestStraight);
		TrainDesign design = TrainDesign.colossus(coaches);
		j.trainChunks = TrainAssembler.chunksUnder(best, design);
		return TrainAssembler.assemble(level, best, design, name(0), 15);
	}

	/**
	 * Calls at every stop in turn and waits there, then runs back along the line from the last stop, calling at the
	 * stations between both ways. The trains have a cab at each end, so they set off back the way they came. The
	 * train starts with entry {@code first}.
	 */
	static Schedule schedule(List<String> stops, int dwellSeconds, int first) {
		List<ScheduleEntry> entries = new ArrayList<>();
		for (String stop : order(stops)) {
			DestinationInstruction go = new DestinationInstruction();
			go.getData().putString("Text", stop);
			ScheduledDelay wait = new ScheduledDelay();
			wait.getData().putInt("Value", dwellSeconds);
			wait.getData().putInt("TimeUnit", TimedWaitCondition.TimeUnit.SECONDS.ordinal());
			entries.add(new ScheduleEntry(go, List.of(List.of(wait))));
		}
		return new Schedule(entries, true, first);
	}

	/** The stops there and back: the last is called at once, the first again when the schedule starts over. */
	private static List<String> order(List<String> stops) {
		List<String> order = new ArrayList<>(stops);
		for (int i = stops.size() - 2; i >= 1; i--)
			order.add(stops.get(i));
		return order;
	}

	/** The schedule is the one {@link #schedule} made for these stops with waits of {@code dwellSeconds}. */
	static boolean ours(Schedule schedule, List<String> stops, int dwellSeconds) {
		List<String> order = order(stops);
		if (schedule.entries.size() != order.size())
			return false;
		for (int i = 0; i < order.size(); i++) {
			ScheduleEntry entry = schedule.entries.get(i);
			if (!(entry.instruction instanceof DestinationInstruction go)
				|| !order.get(i).equals(go.getData().getString("Text")) || entry.conditions.size() != 1
				|| entry.conditions.getFirst().size() != 1
				|| !(entry.conditions.getFirst().getFirst() instanceof ScheduledDelay wait)
				|| wait.getData().getInt("Value") != dwellSeconds
				|| wait.getData().getInt("TimeUnit") != TimedWaitCondition.TimeUnit.SECONDS.ordinal())
				return false;
		}
		return true;
	}

	/**
	 * Changes the waits of the schedule the mod gave the train in place, so the train stays on its way and a wait
	 * already begun counts towards the new one. A schedule a player has put on the train instead is theirs.
	 */
	private static void setDwell(Train train, List<String> stops, int was, int dwell) {
		Schedule schedule = train.runtime.getSchedule();
		if (schedule == null || !train.runtime.isAutoSchedule || !ours(schedule, stops, was))
			return;
		for (ScheduleEntry entry : schedule.entries)
			for (List<ScheduleWaitCondition> conditions : entry.conditions)
				for (ScheduleWaitCondition condition : conditions)
					if (condition instanceof ScheduledDelay delay)
						delay.getData().putInt("Value", dwell);
	}

	public static Component name(int number) {
		return number == 0 ? Chat.tr("railgen.train.colossus") : Chat.tr("railgen.train.regional", number);
	}

	private static String label(int number) {
		return name(number).getString();
	}

	private static String names(Lines.Line line) {
		return String.join(", ", line.names());
	}

	/** Takes every train of the network away, for {@link #needed} to have them built again as they are designed now. */
	public static void renew(ServerLevel level) {
		TrainRecords records = TrainRecords.of(level);
		for (TrainRecords.Entry e : records.entries())
			takeAway(records, e);
	}

	private static void takeAway(TrainRecords records, TrainRecords.Entry e) {
		Train train = Create.RAILWAYS.trains.get(e.train());
		if (train != null) {
			// Create only forgets a reservation when the train lets go of it, not when the train goes
			train.runtime.discardSchedule();
			train.leaveStation();
			train.invalid = true;
			// as Create would on its next tick; a save before that would keep the train, and not this record
			Create.RAILWAYS.removeTrain(train.id);
			CatnipServices.NETWORK.sendToAllClients(new RemoveTrainPacket(train));
		}
		records.remove(e);
		LOGGER.info("Took {} off the network", label(e.number()));
	}

	private static void giveUp(ServerLevel level, String why) {
		Job j = job;
		problem(label(j.number) + " could not be put on " + names(j.line) + ": " + why + "; trying another line");
		skippedLines.add(j.line.key());
		lastFailed = j.number;
		cancel(level);
	}

	private static void cancel(ServerLevel level) {
		Job j = job;
		job = null;
		abandoned = true;
		if (j != null && j.tickets != null)
			releasing.addAll(j.tickets.given());
		if (j != null)
			for (long chunk : j.ahead)
				releasing.add(new LineTicket(chunk, TRACK_TICKET));
		if (j != null && j.train != null)
			trainTickets(level, j.trainChunks, false);
	}

	private static void problem(String message) {
		if (!message.equals(lastProblem))
			LOGGER.warn(message);
		lastProblem = message;
	}

	private static List<LineTicket> lineTickets(Lines.Line line) {
		List<LineTicket> tickets = new ArrayList<>();
		for (long c : line.trackChunks())
			tickets.add(new LineTicket(c, TRACK_TICKET));
		for (long c : line.stationChunks())
			tickets.add(new LineTicket(c, STATION_TICKET));
		return tickets;
	}

	/**
	 * Whether the train being prepared is still to be built: what {@link #tick} cancels a job for, asked on the ticks
	 * between so that a line gets no more tickets once the config, Create's limits or the last player leaving have
	 * ended it.
	 */
	private static boolean wanted(ServerLevel level, Job j) {
		boolean configured = RailgenConfig.TRAINS.get()
			&& (j.colossus() ? RailgenConfig.COLOSSUS.get() : j.number <= RailgenConfig.REGIONAL_TRAINS.get());
		return configured && TrainAssembler.beyondLimits(j.smallest()) == null && RailRuntime.ticksBlockEntities(level);
	}

	private static void feed(ServerLevel level, Job j) {
		int most = playersWait(level) ? ON_THE_WAY_BESIDE_PLAYERS : ON_THE_WAY;
		List<LineTicket> given = j.tickets.next(most, t -> missing(level, t), t -> PlanAhead.planned(level, t.chunk));
		for (LineTicket ticket : given)
			ticket(level, ticket.chunk, ticket.radius, true);
		if (!given.isEmpty())
			j.ticks = 0;
	}

	/**
	 * Whether a chunk that a player is to see is not there yet. A spectator's view counts only if spectators generate
	 * chunks: otherwise the game asks for none of the chunks they miss, and the line would wait for nothing.
	 */
	private static boolean playersWait(ServerLevel level) {
		boolean spectators = level.getGameRules().getBoolean(GameRules.RULE_SPECTATORSGENERATECHUNKS);
		boolean[] missing = new boolean[1];
		for (ServerPlayer player : level.players())
			if (spectators || !player.isSpectator())
				player.getChunkTrackingView().forEach(pos -> missing[0] |= !here(level, pos.toLong()));
		return missing[0];
	}

	/** How many of the chunks that a ticket loads are not there yet: its own and those within its radius. */
	private static int missing(ServerLevel level, LineTicket ticket) {
		int x = ChunkPos.getX(ticket.chunk);
		int z = ChunkPos.getZ(ticket.chunk);
		int missing = 0;
		for (int dx = -ticket.radius; dx <= ticket.radius; dx++)
			for (int dz = -ticket.radius; dz <= ticket.radius; dz++)
				if (!here(level, ChunkPos.asLong(x + dx, z + dz)))
					missing++;
		return missing;
	}

	private static boolean here(ServerLevel level, long chunk) {
		return level.getChunkSource().getChunkNow(ChunkPos.getX(chunk), ChunkPos.getZ(chunk)) != null;
	}

	private static void letGo(ServerLevel level) {
		Iterator<LineTicket> it = releasing.iterator();
		for (int n = 0; n < RELEASED_PER_INTERVAL && it.hasNext(); n++) {
			LineTicket ticket = it.next();
			it.remove();
			ticket(level, ticket.chunk, ticket.radius, false);
		}
	}

	private static void trainTickets(ServerLevel level, Set<Long> chunks, boolean add) {
		for (long c : chunks)
			ticket(level, c, STATION_TICKET, add);
	}

	/**
	 * A ticket around a station also makes its chunks tick with no player near. A ticket that was about to be let go
	 * is kept instead.
	 */
	private static void ticket(ServerLevel level, long chunk, int radius, boolean add) {
		ChunkPos pos = new ChunkPos(chunk);
		boolean ticking = radius == STATION_TICKET;
		if (add) {
			releasing.remove(new LineTicket(chunk, radius));
			level.getChunkSource().addRegionTicket(LINE, pos, radius, pos, ticking);
		} else
			level.getChunkSource().removeRegionTicket(LINE, pos, radius, pos, ticking);
	}

	// ---- status ----------------------------------------------------------------------------------------------------

	/** Whether a train is being prepared: a line is looked for or generated for it. */
	public static boolean preparing() {
		return job != null && job.train == null;
	}

	/** The trains of the mod and the one being prepared, for {@code /railgen trains}; stations link to the map. */
	public static List<Component> status(ServerLevel level) {
		NetworkPlan plan = Plans.get(level);
		List<Component> lines = new ArrayList<>();
		for (TrainRecords.Entry e : TrainRecords.of(level).entries()) {
			Train train = Create.RAILWAYS.trains.get(e.train());
			GlobalStation at = train == null ? null : train.getCurrentStation();
			GlobalStation to = train == null ? null : train.navigation.destination;
			Component where = train == null ? Chat.tr("railgen.map.train.gone")
				: train.derailed ? Chat.tr("railgen.map.train.derailed")
				: at != null ? Chat.tr("railgen.map.train.at", stop(plan, e.stops(), e.cells(), at.name))
				: to != null ? Chat.tr("railgen.map.train.to", stop(plan, e.stops(), e.cells(), to.name))
				: Chat.tr("railgen.map.train.idle");
			lines.add(Chat.tr("railgen.chat.trains.train", name(e.number()), stops(plan, e.stops(), e.cells()), where));
		}
		Job j = job;
		if (j != null && j.train == null)
			lines.add(j.line == null ? Chat.tr("railgen.chat.trains.looking", name(j.number))
				: Chat.tr("railgen.chat.trains.preparing", name(j.number), stops(plan, j.line.names(), j.line.cells()),
					j.ticks / 20));
		if (limitProblem != null)
			lines.add(Component.literal(limitProblem));
		if (lastProblem != null)
			lines.add(Component.literal(lastProblem));
		return lines;
	}

	/** The stops of a line in their order, each a link to its station on the map. */
	static Component stops(NetworkPlan plan, List<String> names, long[] cells) {
		MutableComponent line = Component.empty();
		for (String name : names) {
			if (!line.getSiblings().isEmpty())
				line.append(" – ");
			line.append(stop(plan, names, cells, name));
		}
		return line;
	}

	/**
	 * The stop called {@code name} as a link to its station on the map; the bare name where the line has no such stop,
	 * as for a station a player sent the train to, or the plan no station in the stop's cell.
	 */
	static Component stop(NetworkPlan plan, List<String> names, long[] cells, String name) {
		int at = names.indexOf(name);
		Hub hub = plan == null || at < 0 || at >= cells.length ? null
			: plan.hub(ChunkPos.getX(cells[at]), ChunkPos.getZ(cells[at]));
		return hub == null ? Component.literal(name) : Chat.station(hub);
	}
}
