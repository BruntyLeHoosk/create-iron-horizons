package cz.brunty.railgen.command;

import java.util.Locale;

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
 * their kind with details on hover, and small bracketed buttons that open the map, teleport or copy coordinates.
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

	private Chat() {}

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
			.append(Component.translatable(key, args).withStyle(s -> s.withColor(TEXT).withBold(true)));
	}

	public static MutableComponent muted(String key, Object... args) {
		return Component.translatable(key, args).withColor(MUTED);
	}

	public static MutableComponent text(String key, Object... args) {
		return Component.translatable(key, args).withColor(TEXT);
	}

	public static MutableComponent bad(String key, Object... args) {
		return Component.translatable(key, args).withColor(BAD);
	}

	public static MutableComponent kind(Hub.Kind kind) {
		return Component.translatable("railgen.kind." + kind.name().toLowerCase(Locale.ROOT));
	}

	/** A station's name in its kind's colour; hover shows what it is and where, click shows it on the map. */
	public static MutableComponent station(Hub hub) {
		Component hover = Component.literal(hub.name()).withColor(color(hub.kind()))
			.append(Component.literal("\n")).append(kind(hub.kind()).withColor(MUTED))
			.append(Component.literal("\n")).append(Component.translatable("railgen.chat.position", hub.x(), hub.y(),
				hub.z()).withColor(TEXT))
			.append(Component.literal("\n")).append(Component.translatable("railgen.chat.tracks", hub.kind().tracks())
				.withColor(TEXT))
			.append(Component.literal("\n")).append(muted("railgen.chat.click_map"));
		return Component.literal(hub.name()).withStyle(s -> s.withColor(color(hub.kind()))
			.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, hover))
			.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/railgen map " + hub.name())));
	}

	/** "640 m" or "1.2 km". */
	public static MutableComponent distance(double blocks) {
		if (blocks >= 1000)
			return Component.translatable("railgen.unit.km", String.format(Locale.ROOT, "%.1f", blocks / 1000));
		return Component.translatable("railgen.unit.m", Math.round(blocks));
	}

	/** The compass point towards (dx, dz), north being -z: "NE". */
	public static MutableComponent direction(double dx, double dz) {
		int i = Math.floorMod((int) Math.round(Math.toDegrees(Math.atan2(dx, -dz)) / 45), 8);
		return Component.translatable("railgen.direction." + COMPASS[i]);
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
		return Component.literal(ARROWS[i] + " ").append(Component.translatable("railgen.direction." + COMPASS[i]));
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
			"/railgen map " + hub.name()));
		if (source.hasPermission(2))
			buttons.append(button("railgen.button.tp", "railgen.hover.tp", ClickEvent.Action.RUN_COMMAND,
				"/railgen tp " + hub.name()));
		double[] p = NetworkQueries.platform(hub);
		buttons.append(button("railgen.button.copy", "railgen.hover.copy", ClickEvent.Action.COPY_TO_CLIPBOARD,
			(int) Math.floor(p[0]) + " " + (int) p[1] + " " + (int) Math.floor(p[2])));
		return buttons;
	}

	public static MutableComponent button(String label, String hover, ClickEvent.Action action, String value) {
		return Component.literal(" ").append(Component.literal("[").append(Component.translatable(label))
			.append(Component.literal("]")).withStyle(s -> s.withColor(LINK)
				.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.translatable(hover)))
				.withClickEvent(new ClickEvent(action, value))));
	}

	/** Indents a line under a heading. */
	public static MutableComponent indent(Component line) {
		return Component.literal("  ").append(line);
	}
}
