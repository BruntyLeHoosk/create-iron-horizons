package cz.brunty.railgen.command;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

class ChatTest {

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
	void distancesBelowAKilometreAreInMetresAndTheRestInKilometres() {
		TranslatableContents metres = contents(Chat.distance(640.4));
		assertEquals("railgen.unit.m", metres.getKey());
		assertArrayEquals(new Object[] { 640L }, metres.getArgs());
		TranslatableContents kilometres = contents(Chat.distance(1234));
		assertEquals("railgen.unit.km", kilometres.getKey());
		assertArrayEquals(new Object[] { "1.2" }, kilometres.getArgs());
		assertEquals("railgen.unit.km", contents(Chat.distance(1000)).getKey());
	}

	private static TranslatableContents contents(Component component) {
		return (TranslatableContents) component.getContents();
	}
}
