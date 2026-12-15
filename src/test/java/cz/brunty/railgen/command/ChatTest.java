package cz.brunty.railgen.command;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import cz.brunty.railgen.plan.Dir;
import cz.brunty.railgen.plan.Hub;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.contents.TranslatableContents;

class ChatTest {

	private static final Hub HUB = new Hub(1, -1, 1200, 70, -340, "Kingsdale Central", Hub.Kind.GRAND);

	@Test
	void directionsAreTheEightCompassPointsWithNorthTowardsNegativeZ() {
		assertEquals("railgen.direction.n", contents(Chat.direction(0, -10)).getKey());
		assertEquals("railgen.direction.ne", contents(Chat.direction(10, -10)).getKey());
		assertEquals("railgen.direction.e", contents(Chat.direction(10, 0)).getKey());
		assertEquals("railgen.direction.se", contents(Chat.direction(10, 10)).getKey());
		assertEquals("railgen.direction.s", contents(Chat.direction(0, 10)).getKey());
		assertEquals("railgen.direction.sw", contents(Chat.direction(-10, 10)).getKey());
		assertEquals("railgen.direction.w", contents(Chat.direction(-10, 0)).getKey());
		assertEquals("railgen.direction.nw", contents(Chat.direction(-10, -10)).getKey());
		assertEquals("railgen.direction.n", contents(Chat.direction(3, -100)).getKey(), "a little east of north");
	}

	@Test
	void distancesBelowAKilometreAreInMetresAndTheRestInKilometresAndTenths() {
		TranslatableContents metres = contents(Chat.distance(640.4));
		assertEquals("railgen.unit.m", metres.getKey());
		assertArrayEquals(new Object[] { 640L }, metres.getArgs());
		assertArrayEquals(new Object[] { 999L }, contents(Chat.distance(999.4)).getArgs());
		assertArrayEquals(new Object[] { 0L }, contents(Chat.distance(0.3)).getArgs());
		TranslatableContents kilometres = contents(Chat.distance(1234));
		assertEquals("railgen.unit.km", kilometres.getKey());
		assertArrayEquals(new Object[] { 1L, 2L }, kilometres.getArgs(), "the language puts its decimal point between");
		assertArrayEquals(new Object[] { 1L, 3L }, contents(Chat.distance(1250)).getArgs());
		assertArrayEquals(new Object[] { 12L, 0L }, contents(Chat.distance(11_960)).getArgs());
		assertArrayEquals(new Object[] { 1L, 0L }, contents(Chat.distance(1000)).getArgs());
	}

	@Test
	void aLengthThatRoundsToAThousandMetresIsAKilometre() {
		TranslatableContents almost = contents(Chat.distance(999.6));
		assertEquals("railgen.unit.km", almost.getKey(), "not 1000 m");
		assertArrayEquals(new Object[] { 1L, 0L }, almost.getArgs());
	}

	@Test
	void linksNameTheStationWhereItStands() {
		assertEquals("railgen at 1200 -340 map Kingsdale Central", Chat.command("map", HUB));
		assertEquals("railgen at -5 7 tp Ashford Halt", Chat.command("tp", -5, 7, "Ashford Halt"));
		ClickEvent click = Chat.station(HUB).getStyle().getClickEvent();
		assertNotNull(click);
		assertEquals(ClickEvent.Action.RUN_COMMAND, click.getAction());
		assertEquals("/railgen at 1200 -340 map Kingsdale Central", click.getValue());
	}

	@Test
	void everyTextCarriesItsEnglishForAGameWithoutTheMod() {
		List<TranslatableContents> texts = new ArrayList<>();
		Component station = Chat.station(HUB);
		collect(station, texts);
		collect(Chat.title("railgen.chat.route.title", station, station), texts);
		collect(Chat.text("railgen.chat.info.track", Chat.distance(1234), station, station), texts);
		collect(Chat.side(Dir.W), texts);
		assertTrue(texts.size() >= 8, texts.toString());
		for (TranslatableContents t : texts)
			assertNotNull(t.getFallback(), t.getKey() + " has no fallback");
		TranslatableContents km = contents(Chat.distance(1234));
		assertEquals("%s.%s km", km.getFallback());
		assertEquals("1.2 km", Chat.distance(1234).getString());
	}

	/** The translations of a text, its arguments, its siblings and its hover text. */
	private static void collect(Component component, List<TranslatableContents> into) {
		if (component.getContents() instanceof TranslatableContents t) {
			into.add(t);
			for (Object arg : t.getArgs())
				if (arg instanceof Component c)
					collect(c, into);
		}
		HoverEvent hover = component.getStyle().getHoverEvent();
		if (hover != null && hover.getValue(HoverEvent.Action.SHOW_TEXT) != null)
			collect(hover.getValue(HoverEvent.Action.SHOW_TEXT), into);
		for (Component sibling : component.getSiblings())
			collect(sibling, into);
	}

	private static TranslatableContents contents(Component component) {
		return (TranslatableContents) component.getContents();
	}
}
