package cz.brunty.railgen.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.plan.Journeys;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

class RailgenCommandsTest {

	/** Lines of chat a closed chat shows. */
	private static final int CLOSED_CHAT_LINES = 10;

	@Test
	void aJourneyListsOneStopALineWithTheLegThatReachesIt() {
		String[] lines = RailgenCommands.describe(journey(4), player()).getString().split("\n");
		assertEquals(2 + 4, lines.length, String.join("\n", lines));
		assertEquals("  ● Station 0 [Map] [XYZ]", lines[2]);
		assertEquals("  ● Station 1  +1.1 km [Map] [XYZ]", lines[3]);
		assertEquals("  ● Station 3  +1.3 km [Map] [XYZ]", lines[5]);
	}

	@Test
	void aJourneyFitsTheClosedChatWithTheMiddleOfALongOneOnHover() {
		assertEquals(2 + RailgenCommands.MAX_STOPS, lines(RailgenCommands.MAX_STOPS));
		for (int stops : new int[] { 2, RailgenCommands.MAX_STOPS, RailgenCommands.MAX_STOPS + 1, 30 })
			assertTrue(lines(stops) <= CLOSED_CHAT_LINES, stops + " stops");
		Component listing = RailgenCommands.describe(journey(30), player());
		String[] lines = listing.getString().split("\n");
		assertEquals("  ● Station 2  +1.2 km [Map] [XYZ]", lines[4]);
		assertEquals("  ┆ …and 24 more", lines[5]);
		assertEquals("  ● Station 27  +3.7 km [Map] [XYZ]", lines[6]);
		assertEquals("  ● Station 29  +3.9 km [Map] [XYZ]", lines[8]);
		String hidden = hover(listing, "…and 24 more");
		assertNotNull(hidden, "the stops left out are on hover");
		assertTrue(hidden.startsWith("Station 3  +1.3 km\nStation 4"), hidden);
		assertTrue(hidden.endsWith("Station 26  +3.6 km"), hidden);
	}

	@Test
	void operatorsGetATeleportButton() {
		CommandSourceStack operator = new CommandSourceStack(CommandSource.NULL, Vec3.ZERO, Vec2.ZERO, null, 2, "op",
			Component.literal("op"), null, null);
		String listing = RailgenCommands.describe(journey(2), operator).getString();
		assertTrue(listing.contains("● Station 1  +1.1 km [Map] [TP] [XYZ]"), listing);
		assertFalse(RailgenCommands.describe(journey(2), player()).getString().contains("[TP]"));
	}

	private static int lines(int stops) {
		return RailgenCommands.describe(journey(stops), player()).getString().split("\n").length;
	}

	/** Stops a kilometre apart and more, each leg 100 blocks longer than the one before. */
	private static Journeys.Journey journey(int stops) {
		List<Hub> hubs = new ArrayList<>();
		List<Integer> legs = new ArrayList<>();
		int x = 0;
		for (int i = 0; i < stops; i++) {
			hubs.add(new Hub(i, 0, x, 70, 512, "Station " + i, Hub.Kind.HALT));
			if (i + 1 < stops) {
				legs.add(1000 + 100 * (i + 1));
				x += 1000 + 100 * (i + 1);
			}
		}
		return new Journeys.Journey(hubs, legs);
	}

	private static CommandSourceStack player() {
		return new CommandSourceStack(CommandSource.NULL, Vec3.ZERO, Vec2.ZERO, null, 0, "player",
			Component.literal("player"), null, null);
	}

	/** The hover text of the part of {@code component} that reads {@code text}, or null. */
	private static String hover(Component component, String text) {
		HoverEvent hover = component.getStyle().getHoverEvent();
		if (component.getString().equals(text) && hover != null)
			return hover.getValue(HoverEvent.Action.SHOW_TEXT).getString();
		for (Component sibling : component.getSiblings()) {
			String found = hover(sibling, text);
			if (found != null)
				return found;
		}
		return null;
	}
}
