package cz.brunty.railgen.command;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import com.google.gson.JsonParser;

import cz.brunty.railgen.plan.Dir;
import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.query.NetworkQueries;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

/**
 * The look of the network's chat messages: one palette shared with the map screen, station names in the colour of
 * their kind with details on hover, and small bracketed buttons that open the map, teleport or copy coordinates. Every
 * text carries its English as a fallback, which a game without the mod shows instead of the key.
 */
public final class Chat {

	public static final int ACCENT = 0xF2CC60;
	public static final int TEXT = 0xE6EDF3;
	public static final int MUTED = 0x8B949E;
	public static final int GOOD = 0x3FB950;
	public static final int BAD = 0xF85149;
	public static final int LINK = 0x79C0FF;

	private static final String[] ARROWS = { "↑", "", "→", "", "↓", "", "←", "" };
	private static final String[] COMPASS = { "n", "ne", "e", "se", "s", "sw", "w", "nw" };
	private static final String ENGLISH_FILE = "/assets/create_railgen/lang/en_us.json";
	private static final Map<String, String> ENGLISH = english();

	private Chat() {}

	private static Map<String, String> english() {
		try (InputStream in = Chat.class.getResourceAsStream(ENGLISH_FILE)) {
			if (in == null)
				throw new IllegalStateException(ENGLISH_FILE + " is missing");
			Map<String, String> texts = new HashMap<>();
			JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject().entrySet()
				.forEach(e -> texts.put(e.getKey(), e.getValue().getAsString()));
			return Map.copyOf(texts);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** The text of {@code key} in the reader's language, or in English where their game lacks the mod. */
	public static MutableComponent tr(String key, Object... args) {
		String english = ENGLISH.get(key);
		if (english == null)
			throw new IllegalArgumentException("No English text for " + key);
		return Component.translatableWithFallback(key, english, args);
	}

	public static int color(Hub.Kind kind) {
		return switch (kind) {
		case HALT -> 0x3FB950;
		case GRAND -> 0x58A6FF;
		case FREIGHT -> 0xD29922;
		case ABANDONED -> 0x8B949E;
		case MEGA -> 0xBC8CFF;
		};
	}

	/** A heading: a gold diamond and the title in bold. */
	public static MutableComponent title(String key, Object... args) {
		return Component.literal("◆ ").withColor(ACCENT)
			.append(tr(key, args).withStyle(s -> s.withColor(TEXT).withBold(true)));
	}

	public static MutableComponent muted(String key, Object... args) {
		return tr(key, args).withColor(MUTED);
	}

	public static MutableComponent text(String key, Object... args) {
		return tr(key, args).withColor(TEXT);
	}

	public static MutableComponent bad(String key, Object... args) {
		return tr(key, args).withColor(BAD);
	}

	public static MutableComponent kind(Hub.Kind kind) {
		return tr("railgen.kind." + kind.name().toLowerCase(Locale.ROOT));
	}

	/**
	 * The command a link runs on the station {@code hub}, such as {@code railgen at 1200 -340 map Kingsdale}: names
	 * repeat across the world, so it names the station where it stands, not the one nearest to whoever clicks.
	 */
	public static String command(String action, Hub hub) {
		return command(action, hub.x(), hub.z(), hub.name());
	}

	/** {@link #command(String, Hub)} for a station known by its centre and name, as the map knows it. */
	public static String command(String action, int x, int z, String name) {
		return "railgen at " + x + " " + z + " " + action + " " + name;
	}

	/** A station's name in its kind's colour; hover shows what it is and where, click shows it on the map. */
	public static MutableComponent station(Hub hub) {
		Component hover = Component.literal(hub.name()).withColor(color(hub.kind()))
			.append(Component.literal("\n")).append(kind(hub.kind()).withColor(MUTED))
			.append(Component.literal("\n")).append(text("railgen.chat.position", hub.x(), hub.y(), hub.z()))
			.append(Component.literal("\n")).append(text("railgen.chat.tracks", hub.kind().tracks()))
			.append(Component.literal("\n")).append(muted("railgen.chat.click_map"));
		return Component.literal(hub.name()).withStyle(s -> s.withColor(color(hub.kind()))
			.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, hover))
			.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/" + command("map", hub))));
	}

	/**
	 * "640 m" or "1.2 km", whichever the length rounds to. The kilometres and their tenth are separate arguments, as
	 * languages write the decimal point differently.
	 */
	public static MutableComponent distance(double blocks) {
		long metres = Math.round(blocks);
		if (metres < 1000)
			return tr("railgen.unit.m", metres);
		long tenths = Math.round(blocks / 100);
		return tr("railgen.unit.km", tenths / 10, tenths % 10);
	}

	/** The compass point towards (dx, dz), north being -z: "NE". */
	public static MutableComponent direction(double dx, double dz) {
		int i = Math.floorMod((int) Math.round(Math.toDegrees(Math.atan2(dx, -dz)) / 45), 8);
		return tr("railgen.direction." + COMPASS[i]);
	}

	/**
	 * A side of a hub with its arrow: "↑ N". Only the four straight arrows are used, as the game's font draws the
	 * diagonal ones too small to read.
	 */
	public static MutableComponent side(Dir side) {
		int i = switch (side) {
		case N -> 0;
		case E -> 2;
		case S -> 4;
		case W -> 6;
		default -> throw new IllegalArgumentException(String.valueOf(side));
		};
		return Component.literal(ARROWS[i] + " ").append(tr("railgen.direction." + COMPASS[i]));
	}

	/** How far a station is from (x, z) and which way: "1.2 km NE". */
	public static MutableComponent away(Hub hub, double x, double z) {
		return distance(NetworkQueries.distance(hub, x, z)).append(Component.literal(" "))
			.append(direction(hub.x() + 0.5 - x, hub.z() + 0.5 - z)).withColor(MUTED);
	}

	/** [Map] for everyone, [TP] for operators, [Copy] for the platform's coordinates. */
	public static MutableComponent buttons(Hub hub, CommandSourceStack source) {
		MutableComponent buttons = Component.empty();
		buttons.append(button("railgen.button.map", "railgen.hover.map", ClickEvent.Action.RUN_COMMAND,
			"/" + command("map", hub)));
		if (source.hasPermission(2))
			buttons.append(button("railgen.button.tp", "railgen.hover.tp", ClickEvent.Action.RUN_COMMAND,
				"/" + command("tp", hub)));
		double[] p = NetworkQueries.platform(hub);
		buttons.append(button("railgen.button.copy", "railgen.hover.copy", ClickEvent.Action.COPY_TO_CLIPBOARD,
			(int) Math.floor(p[0]) + " " + (int) p[1] + " " + (int) Math.floor(p[2])));
		return buttons;
	}

	public static MutableComponent button(String label, String hover, ClickEvent.Action action, String value) {
		return Component.literal(" ").append(Component.literal("[").append(tr(label))
			.append(Component.literal("]")).withStyle(s -> s.withColor(LINK)
				.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, tr(hover)))
				.withClickEvent(new ClickEvent(action, value))));
	}

	/** Indents a line under a heading. */
	public static MutableComponent indent(Component line) {
		return Component.literal("  ").append(line);
	}
}
