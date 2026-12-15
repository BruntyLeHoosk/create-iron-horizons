package cz.brunty.railgen.command;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import cz.brunty.railgen.debug.SelfTest;
import cz.brunty.railgen.network.MapService;
import cz.brunty.railgen.network.OpenMap;
import cz.brunty.railgen.plan.Dir;
import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.plan.Journeys;
import cz.brunty.railgen.plan.Layout;
import cz.brunty.railgen.plan.NetworkPlan;
import cz.brunty.railgen.plan.Route;
import cz.brunty.railgen.plan.RouteSummary;
import cz.brunty.railgen.query.NetworkQueries;
import cz.brunty.railgen.runtime.GraphedChunks;
import cz.brunty.railgen.runtime.PlanAhead;
import cz.brunty.railgen.runtime.RailRuntime;
import cz.brunty.railgen.trains.TrainService;
import cz.brunty.railgen.world.Plans;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * {@code /railgen}: the railway map, finding stations and journeys, teleporting to stations, the planner's state and
 * the self test. Anything that plans runs on the planning threads and answers when it is done.
 */
public final class RailgenCommands {

	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");
	/** Cells around the asker whose stations are offered when completing a name. */
	private static final int SUGGEST_RADIUS = 2;
	private static final int MAX_LISTED = 30;
	/** Stops a journey lists in full; a longer one lists this many at each end and the rest on hover. */
	static final int MAX_STOPS = 8;
	static final int STOPS_AROUND_GAP = 3;

	private static final SuggestionProvider<CommandSourceStack> STATIONS = (ctx, b) -> suggest(ctx.getSource(), b, false);
	private static final SuggestionProvider<CommandSourceStack> QUOTED = (ctx, b) -> suggest(ctx.getSource(), b, true);

	private RailgenCommands() {}

	public static void register(RegisterCommandsEvent event) {
		CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
		dispatcher.register(Commands.literal("railgen")
			.executes(RailgenCommands::help)
			.then(Commands.literal("help").executes(RailgenCommands::help))
			.then(Commands.literal("map")
				.executes(ctx -> map(ctx, null, null))
				.then(Commands.argument("station", StringArgumentType.greedyString()).suggests(STATIONS)
					.executes(ctx -> map(ctx, StringArgumentType.getString(ctx, "station"), overworld(ctx.getSource())))))
			.then(Commands.literal("nearest").executes(RailgenCommands::nearest))
			.then(Commands.literal("stations")
				.executes(ctx -> stations(ctx, 2))
				.then(Commands.argument("radius", IntegerArgumentType.integer(1, 4))
					.executes(ctx -> stations(ctx, IntegerArgumentType.getInteger(ctx, "radius")))))
			.then(Commands.literal("info").executes(RailgenCommands::info))
			.then(Commands.literal("locate")
				.then(Commands.argument("station", StringArgumentType.greedyString()).suggests(STATIONS)
					.executes(ctx -> locate(ctx, StringArgumentType.getString(ctx, "station")))))
			.then(Commands.literal("route")
				.then(Commands.argument("from", StringArgumentType.string()).suggests(QUOTED)
					.then(Commands.argument("to", StringArgumentType.string()).suggests(QUOTED)
						.executes(ctx -> route(ctx, StringArgumentType.getString(ctx, "from"),
							StringArgumentType.getString(ctx, "to"))))))
			.then(Commands.literal("tp").requires(s -> s.hasPermission(2))
				.then(Commands.argument("station", StringArgumentType.greedyString()).suggests(STATIONS)
					.executes(ctx -> teleport(ctx, StringArgumentType.getString(ctx, "station"),
						overworld(ctx.getSource())))))
			.then(Commands.literal("trains").executes(RailgenCommands::trains))
			.then(Commands.literal("stats").requires(s -> s.hasPermission(2)).executes(RailgenCommands::stats))
			.then(Commands.literal("regraph").requires(s -> s.hasPermission(2)).executes(RailgenCommands::regraph))
			.then(Commands.literal("selftest").requires(s -> s.hasPermission(2))
				.executes(ctx -> selftest(ctx, false))
				.then(Commands.literal("repair").executes(ctx -> selftest(ctx, true)))));
		// what the links in chat and on the map run: the station of that name nearest to x, z, not to the player
		dispatcher.register(Commands.literal("railgen").then(Commands.literal("at")
			.then(Commands.argument("x", IntegerArgumentType.integer())
				.then(Commands.argument("z", IntegerArgumentType.integer())
					.then(Commands.literal("map").then(Commands.argument("station", StringArgumentType.greedyString())
						.executes(ctx -> map(ctx, StringArgumentType.getString(ctx, "station"), at(ctx)))))
					.then(Commands.literal("tp").requires(s -> s.hasPermission(2))
						.then(Commands.argument("station", StringArgumentType.greedyString())
							.executes(ctx -> teleport(ctx, StringArgumentType.getString(ctx, "station"), at(ctx)))))))));
	}

	/** The overworld x and z of {@code /railgen at}. */
	private static Vec3 at(CommandContext<CommandSourceStack> ctx) {
		return new Vec3(IntegerArgumentType.getInteger(ctx, "x") + 0.5, 0,
			IntegerArgumentType.getInteger(ctx, "z") + 0.5);
	}

	// ---- help ------------------------------------------------------------------------------------------------------

	private static final String[][] HELP = { { "map [station]", "map" }, { "nearest", "nearest" },
		{ "stations [radius]", "stations" }, { "info", "info" }, { "locate <station>", "locate" },
		{ "route \"<from>\" \"<to>\"", "route" }, { "tp <station>", "tp" }, { "trains", "trains" }, { "stats", "stats" },
		{ "regraph", "regraph" }, { "selftest [repair]", "selftest" } };

	private static int help(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		MutableComponent text = Chat.title("railgen.help.title");
		for (String[] entry : HELP) {
			boolean op = entry[1].equals("tp") || entry[1].equals("stats") || entry[1].equals("regraph")
				|| entry[1].equals("selftest");
			if (op && !source.hasPermission(2))
				continue;
			String usage = "/railgen " + entry[0];
			String typed = "/railgen " + entry[0].split(" ")[0] + " ";
			text.append(Component.literal("\n  ")).append(Component.literal(usage).withStyle(s -> s.withColor(Chat.LINK)
				.withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, typed))
				.withHoverEvent(new net.minecraft.network.chat.HoverEvent(
					net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT, Chat.tr("railgen.hover.suggest")))))
				.append(Component.literal("  ")).append(Chat.muted("railgen.help." + entry[1]));
		}
		// a game without the mod has neither the map nor its key, which it would show as the key's name
		ServerPlayer player = source.getPlayer();
		if (player != null)
			text.append(Component.literal("\n  ")).append(hasMap(player)
				? Chat.muted("railgen.help.key", Component.keybind("key.create_railgen.map"))
				: Chat.muted("railgen.chat.map_needs_mod"));
		source.sendSuccess(() -> text, false);
		return 1;
	}

	// ---- map -------------------------------------------------------------------------------------------------------

	/** Opens the map where the player is, or at the station called {@code station} nearest to {@code near}. */
	private static int map(CommandContext<CommandSourceStack> ctx, String station, Vec3 near)
		throws CommandSyntaxException {
		CommandSourceStack source = ctx.getSource();
		ServerPlayer player = source.getPlayerOrException();
		Vec3 at = overworld(source);
		if (station == null) {
			if (!MapService.open(player, new OpenMap((int) Math.floor(at.x), (int) Math.floor(at.z), "")))
				source.sendFailure(Chat.bad("railgen.chat.map_needs_mod"));
			return 1;
		}
		later(source, NetworkQueries.locate(plan(source), station, near.x, near.z), hub -> {
			if (hub == null) {
				source.sendFailure(Chat.bad("railgen.chat.unknown_station", station));
				return;
			}
			// the map loads nothing beyond its reach, and a game without the mod has no map: both are told where the
			// station is instead
			boolean inReach = Math.max(Math.abs(hub.cellX() - NetworkPlan.cellOf((int) Math.floor(at.x))),
				Math.abs(hub.cellZ() - NetworkPlan.cellOf((int) Math.floor(at.z)))) <= MapService.MAX_CELLS_AWAY;
			if (inReach && MapService.open(player, new OpenMap(hub.x(), hub.z(), hub.name())))
				return;
			if (!inReach && hasMap(player))
				source.sendFailure(Chat.bad("railgen.chat.map_too_far",
					Chat.distance(MapService.MAX_CELLS_AWAY * NetworkPlan.CELL)));
			source.sendSuccess(() -> located(hub, at, source), false);
		});
		return 1;
	}

	// ---- nearest and stations ------------------------------------------------------------------------------------

	private static int nearest(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		Vec3 at = overworld(source);
		later(source, NetworkQueries.stationsAround(plan(source), at.x, at.z, 1), hubs -> {
			if (hubs.isEmpty()) {
				source.sendFailure(Chat.bad("railgen.chat.no_station_nearby"));
				return;
			}
			Hub hub = hubs.getFirst();
			source.sendSuccess(() -> Chat.title("railgen.chat.nearest.title").append(Component.literal("\n"))
				.append(Chat.indent(stationLine(hub, at, source))), false);
		});
		return 1;
	}

	private static int stations(CommandContext<CommandSourceStack> ctx, int radius) {
		CommandSourceStack source = ctx.getSource();
		Vec3 at = overworld(source);
		double reach = (radius + 0.5) * NetworkPlan.CELL;
		later(source, NetworkQueries.stationsWithin(plan(source), at.x, at.z, reach), hubs -> {
			if (hubs.isEmpty()) {
				source.sendFailure(Chat.bad("railgen.chat.no_station_nearby"));
				return;
			}
			MutableComponent text = Chat.title("railgen.chat.stations.title", hubs.size(), Chat.distance(reach));
			int shown = 0;
			for (Hub hub : hubs) {
				if (shown++ == MAX_LISTED) {
					text.append(Component.literal("\n  ")).append(Chat.muted("railgen.chat.more", hubs.size() - MAX_LISTED));
					break;
				}
				// one line each: the kind shows in the name's colour and on hover
				text.append(Component.literal("\n  ")).append(Component.literal(shown + ". ").withColor(Chat.MUTED))
					.append(Chat.station(hub)).append(Component.literal(" · ").withColor(Chat.MUTED))
					.append(Chat.away(hub, at.x, at.z)).append(Chat.buttons(hub, source));
			}
			source.sendSuccess(() -> text, false);
		});
		return 1;
	}

	/** "Kingsdale Central · Central station · 1.2 km NE [Map] [TP] [XYZ]". */
	private static MutableComponent stationLine(Hub hub, Vec3 at, CommandSourceStack source) {
		return Chat.station(hub).append(Component.literal(" · ").withColor(Chat.MUTED))
			.append(Chat.kind(hub.kind()).withColor(Chat.MUTED)).append(Component.literal(" · ").withColor(Chat.MUTED))
			.append(Chat.away(hub, at.x, at.z)).append(Chat.buttons(hub, source));
	}

	// ---- info --------------------------------------------------------------------------------------------------------

	private record Track(double distance, Hub a, Hub b, boolean station) {}

	private record Info(int cellX, int cellZ, Hub hub, Map<Dir, Optional<RouteSummary>> lines, Map<Dir, Hub> neighbours,
		Track track) {}

	private static int info(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		if (!inOverworld(source))
			return 0;
		NetworkPlan plan = plan(source);
		Vec3 at = source.getPosition();
		int cx = NetworkPlan.cellOf((int) Math.floor(at.x));
		int cz = NetworkPlan.cellOf((int) Math.floor(at.z));
		CompletableFuture<Track> track = CompletableFuture.supplyAsync(() -> nearestTrack(plan, at),
			PlanAhead.executor());
		CompletableFuture<Info> info = CompletableFuture.supplyAsync(() -> plan.hub(cx, cz), PlanAhead.executor())
			.thenCompose(hub -> {
				if (hub == null)
					return track.thenApply(t -> new Info(cx, cz, null, Map.of(), Map.of(), t));
				return NetworkQueries.lines(plan, hub).thenCombine(track, (lines, t) -> {
					Map<Dir, Hub> neighbours = new java.util.EnumMap<>(Dir.class);
					for (Dir side : NetworkQueries.SIDES) {
						Hub n = NetworkQueries.neighbour(plan, hub, side);
						if (n != null)
							neighbours.put(side, n);
					}
					return new Info(cx, cz, hub, lines, neighbours, t);
				});
			});
		source.sendSuccess(() -> Chat.muted("railgen.chat.planning"), false);
		later(source, info, i -> source.sendSuccess(() -> describe(i, at, source), false));
		return 1;
	}

	private static MutableComponent describe(Info info, Vec3 at, CommandSourceStack source) {
		MutableComponent text = Chat.title("railgen.chat.info.title");
		text.append(Component.literal("\n  ")).append(Chat.muted("railgen.chat.info.cell", info.cellX(), info.cellZ(),
			(int) Math.floor(at.x), (int) Math.floor(at.z)));
		if (info.hub() == null) {
			text.append(Component.literal("\n  ")).append(Chat.text("railgen.chat.info.no_hub"));
		} else {
			text.append(Component.literal("\n  ")).append(Chat.text("railgen.chat.info.hub"))
				.append(Component.literal(" ")).append(stationLine(info.hub(), at, source));
			text.append(Component.literal("\n  ")).append(Chat.text("railgen.chat.info.lines"));
			for (Dir side : NetworkQueries.SIDES) {
				text.append(Component.literal("\n    ")).append(Chat.side(side).withColor(Chat.MUTED))
					.append(Component.literal("  "));
				Optional<RouteSummary> line = info.lines().getOrDefault(side, Optional.empty());
				Hub other = info.neighbours().get(side);
				if (line.isEmpty() || other == null) {
					text.append(Chat.muted("railgen.chat.info.no_line"));
					continue;
				}
				// the works along the line on hover, so each line fits on one row of chat
				RouteSummary s = line.get();
				Component works = Chat.text("railgen.chat.info.works", Chat.distance(s.bridged()),
					Chat.distance(s.tunnelled()), s.minY(), s.maxY());
				text.append(Chat.station(other)).append(Component.literal(" — ").withColor(Chat.MUTED))
					.append(Chat.distance(s.length()).withStyle(st -> st.withColor(Chat.TEXT).withUnderlined(true)
						.withHoverEvent(new net.minecraft.network.chat.HoverEvent(
							net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT, works))));
			}
		}
		Track t = info.track();
		text.append(Component.literal("\n  "));
		if (t == null)
			text.append(Chat.muted("railgen.chat.info.no_track", 64));
		else if (t.station())
			text.append(Chat.text("railgen.chat.info.at_station", Chat.distance(t.distance()), Chat.station(t.a())));
		else
			text.append(Chat.text("railgen.chat.info.track", Chat.distance(t.distance()), Chat.station(t.a()),
				Chat.station(t.b())));
		return text;
	}

	/** The planned track nearest to {@code at} within 64 blocks, with the stations it joins, or null. */
	private static Track nearestTrack(NetworkPlan plan, Vec3 at) {
		int x = (int) Math.floor(at.x);
		int z = (int) Math.floor(at.z);
		NetworkPlan.Nearby nearby = plan.nearby(x - 64, z - 64, x + 64, z + 64);
		Track best = null;
		for (Route route : nearby.routes()) {
			double d = distance(route.layout(), at);
			if (d <= 64 && (best == null || d < best.distance())) {
				Layout.Block first = route.layout().blocks().getFirst();
				Layout.Block last = route.layout().blocks().getLast();
				Hub a = plan.hub(NetworkPlan.cellOf(first.x()), NetworkPlan.cellOf(first.z()));
				Hub b = plan.hub(NetworkPlan.cellOf(last.x()), NetworkPlan.cellOf(last.z()));
				if (a != null && b != null)
					best = new Track(d, a, b, false);
			}
		}
		for (var hubPlan : nearby.hubs())
			for (Layout layout : hubPlan.paths()) {
				double d = distance(layout, at);
				if (d <= 64 && (best == null || d < best.distance()))
					best = new Track(d, hubPlan.hub(), hubPlan.hub(), true);
			}
		return best;
	}

	private static double distance(Layout layout, Vec3 at) {
		double best = Double.MAX_VALUE;
		for (Layout.Block b : layout.blocks())
			best = Math.min(best, Math.hypot(b.x() + 0.5 - at.x, b.z() + 0.5 - at.z));
		return best;
	}

	// ---- locate, route, tp ----------------------------------------------------------------------------------------

	private static int locate(CommandContext<CommandSourceStack> ctx, String name) {
		CommandSourceStack source = ctx.getSource();
		Vec3 at = overworld(source);
		later(source, NetworkQueries.locate(plan(source), name, at.x, at.z), hub -> {
			if (hub == null) {
				source.sendFailure(Chat.bad("railgen.chat.unknown_station", name));
				return;
			}
			source.sendSuccess(() -> located(hub, at, source), false);
		});
		return 1;
	}

	private static MutableComponent located(Hub hub, Vec3 at, CommandSourceStack source) {
		return Chat.title("railgen.chat.locate.title").append(Component.literal("\n"))
			.append(Chat.indent(stationLine(hub, at, source))).append(Component.literal("\n  "))
			.append(Chat.muted("railgen.chat.position", hub.x(), hub.y(), hub.z()));
	}

	private static int route(CommandContext<CommandSourceStack> ctx, String fromName, String toName) {
		CommandSourceStack source = ctx.getSource();
		NetworkPlan plan = plan(source);
		Vec3 at = overworld(source);
		CompletableFuture<Hub> from = NetworkQueries.locate(plan, fromName, at.x, at.z);
		CompletableFuture<Hub> to = NetworkQueries.locate(plan, toName, at.x, at.z);
		later(source, from.thenCombine(to, (a, b) -> new Hub[] { a, b }), ends -> {
			if (ends[0] == null || ends[1] == null) {
				source.sendFailure(Chat.bad("railgen.chat.unknown_station", ends[0] == null ? fromName : toName));
				return;
			}
			source.sendSuccess(() -> Chat.muted("railgen.chat.route.planning", Chat.station(ends[0]),
				Chat.station(ends[1])), false);
			CompletableFuture<Journeys.Journey> journey = NetworkQueries.journey(plan, ends[0], ends[1]);
			journey.whenComplete((j, error) -> source.getServer().execute(() -> {
				Throwable cause = error instanceof CompletionException ? error.getCause() : error;
				if (cause instanceof NetworkQueries.TooFar) {
					source.sendFailure(Chat.bad("railgen.chat.route.too_far", Journeys.MAX_CELLS));
					return;
				}
				if (cause != null) {
					fail(source, cause);
					return;
				}
				if (j == null) {
					source.sendFailure(Chat.bad("railgen.chat.route.none", Chat.station(ends[0]), Chat.station(ends[1])));
					return;
				}
				source.sendSuccess(() -> describe(j, source), false);
			}));
		});
		return 1;
	}

	/**
	 * A journey one stop a line, each with the length of the leg that reaches it. A long one shows its first and last
	 * stops and the rest on hover, so the listing fits the chat as it shows while closed.
	 */
	static MutableComponent describe(Journeys.Journey journey, CommandSourceStack source) {
		List<Hub> stops = journey.stops();
		MutableComponent text = Chat.title("railgen.chat.route.title", Chat.station(stops.getFirst()),
			Chat.station(stops.getLast()));
		text.append(Component.literal("\n  ")).append(Chat.text("railgen.chat.route.total",
			Chat.distance(journey.length()), stops.size() - 1));
		boolean gap = stops.size() > MAX_STOPS;
		int gapEnd = stops.size() - STOPS_AROUND_GAP;
		for (int i = 0; i < stops.size(); i++) {
			if (gap && i == STOPS_AROUND_GAP) {
				MutableComponent hidden = Component.empty();
				for (int j = i; j < gapEnd; j++)
					hidden.append(Component.literal(j == i ? "" : "\n")).append(Chat.station(stops.get(j)))
						.append(leg(journey, j));
				text.append(Component.literal("\n  ")).append(Component.literal("┆ ").withColor(Chat.MUTED))
					.append(Chat.muted("railgen.chat.more", gapEnd - i).withStyle(s -> s.withHoverEvent(
						new net.minecraft.network.chat.HoverEvent(net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT,
							hidden))));
				i = gapEnd - 1;
				continue;
			}
			Hub hub = stops.get(i);
			text.append(Component.literal("\n  ")).append(Component.literal("● ").withColor(Chat.color(hub.kind())))
				.append(Chat.station(hub)).append(leg(journey, i)).append(Chat.buttons(hub, source));
		}
		return text;
	}

	/** "  +1.2 km": the length of the leg that reaches stop {@code i} of a journey; nothing for its first stop. */
	private static Component leg(Journeys.Journey journey, int i) {
		return i == 0 ? Component.empty()
			: Component.literal("  +").append(Chat.distance(journey.legs().get(i - 1))).withColor(Chat.MUTED);
	}

	private static int teleport(CommandContext<CommandSourceStack> ctx, String name, Vec3 near)
		throws CommandSyntaxException {
		CommandSourceStack source = ctx.getSource();
		ServerPlayer player = source.getPlayerOrException();
		later(source, NetworkQueries.locate(plan(source), name, near.x, near.z), hub -> {
			if (hub == null) {
				source.sendFailure(Chat.bad("railgen.chat.unknown_station", name));
				return;
			}
			double[] p = NetworkQueries.platform(hub);
			player.teleportTo(source.getServer().overworld(), p[0], p[1], p[2], player.getYRot(), player.getXRot());
			source.sendSuccess(() -> Chat.text("railgen.chat.tp.done", Chat.station(hub)), true);
		});
		return 1;
	}

	// ---- stats, regraph and selftest -------------------------------------------------------------------------------

	private static int stats(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		ServerLevel overworld = source.getServer().overworld();
		NetworkPlan.Stats s = plan(source).stats();
		int[] planner = PlanAhead.load();
		int[] runtime = RailRuntime.load();
		MutableComponent text = Chat.title("railgen.chat.stats.title");
		text.append(Component.literal("\n  ")).append(Chat.text("railgen.chat.stats.plan", s.hubs(), s.emptyCells(),
			s.routes(), s.missingRoutes()));
		text.append(Component.literal("\n  ")).append(Chat.text("railgen.chat.stats.threads", planner[0], planner[2],
			planner[1]));
		text.append(Component.literal("\n  ")).append(Chat.text("railgen.chat.stats.graph",
			GraphedChunks.describe(overworld), runtime[0], runtime[1], runtime[2]));
		text.append(Component.literal("\n  ")).append(Chat.muted("railgen.chat.stats.terrain", s.terrainColumns()));
		source.sendSuccess(() -> text, false);
		return 1;
	}

	private static int regraph(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		int[] forgotten = RailRuntime.regraph(source.getServer().overworld());
		source.sendSuccess(() -> Chat.text("railgen.chat.regraph", forgotten[0], forgotten[1]), true);
		return 1;
	}

	private static int trains(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		List<Component> lines = TrainService.status(source.getServer().overworld());
		MutableComponent text = Chat.title("railgen.chat.trains.title");
		if (lines.isEmpty())
			text.append(Component.literal("\n  ")).append(Chat.muted("railgen.chat.trains.none"));
		for (Component line : lines)
			text.append(Component.literal("\n  ")).append(line);
		source.sendSuccess(() -> text, false);
		return lines.size();
	}

	private static int selftest(CommandContext<CommandSourceStack> ctx, boolean repair) {
		SelfTest.start(ctx.getSource().getServer().overworld(), ctx.getSource(), repair);
		return 1;
	}

	// ---- helpers ---------------------------------------------------------------------------------------------------

	private static NetworkPlan plan(CommandSourceStack source) {
		return Plans.get(source.getServer().overworld());
	}

	/**
	 * Where the source is in the overworld, where the network is: from the Nether, where it would come out, as the map
	 * looks at it too.
	 */
	private static Vec3 overworld(CommandSourceStack source) {
		double scale = source.getLevel().dimensionType().coordinateScale();
		Vec3 at = source.getPosition();
		return new Vec3(at.x * scale, at.y, at.z * scale);
	}

	/** Whether the player's game has the mod, and with it the map. */
	private static boolean hasMap(ServerPlayer player) {
		return player.connection.hasChannel(OpenMap.TYPE);
	}

	private static boolean inOverworld(CommandSourceStack source) {
		if (source.getLevel().dimension() == net.minecraft.world.level.Level.OVERWORLD)
			return true;
		source.sendFailure(Chat.bad("railgen.chat.only_overworld"));
		return false;
	}

	/** Runs {@code then} on the server thread once {@code future} is done, reporting a failure instead if it failed. */
	private static <T> void later(CommandSourceStack source, CompletableFuture<T> future, Consumer<T> then) {
		future.whenComplete((value, error) -> source.getServer().execute(() -> {
			if (error != null)
				fail(source, error instanceof CompletionException ? error.getCause() : error);
			else
				then.accept(value);
		}));
	}

	private static void fail(CommandSourceStack source, Throwable error) {
		LOGGER.error("A railgen command failed", error);
		source.sendFailure(Chat.bad("railgen.chat.failed", String.valueOf(error.getMessage())));
	}

	private static CompletableFuture<Suggestions> suggest(CommandSourceStack source, SuggestionsBuilder builder,
		boolean quoted) {
		Vec3 at = overworld(source);
		String typed = builder.getRemaining().replace("\"", "").toLowerCase(Locale.ROOT);
		return NetworkQueries.namesAround(plan(source), at.x, at.z, SUGGEST_RADIUS).thenApply(names -> {
			for (String name : names)
				if (name.toLowerCase(Locale.ROOT).contains(typed))
					builder.suggest(quoted && name.contains(" ") ? "\"" + name + "\"" : name);
			return builder.build();
		});
	}
}
