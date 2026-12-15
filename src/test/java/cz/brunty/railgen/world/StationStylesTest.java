package cz.brunty.railgen.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.world.StationStyles.Climate;

class StationStylesTest {

	@Test
	void climatesWithAStyleOfTheirOwnAlwaysGetIt() {
		for (long seed = 0; seed < 50; seed++)
			for (Hub.Kind kind : Hub.Kind.values()) {
				assertEquals("sandstone", StationStyles.choose(Climate.DESERT, kind, seed));
				assertEquals("badlands", StationStyles.choose(Climate.BADLANDS, kind, seed));
				assertEquals("savanna", StationStyles.choose(Climate.SAVANNA, kind, seed));
				assertEquals("jungle", StationStyles.choose(Climate.JUNGLE, kind, seed));
				assertEquals("swamp", StationStyles.choose(Climate.SWAMP, kind, seed));
				assertEquals("cherry", StationStyles.choose(Climate.CHERRY, kind, seed));
				assertEquals("coastal", StationStyles.choose(Climate.BEACH, kind, seed));
				assertEquals("mushroom", StationStyles.choose(Climate.MUSHROOM, kind, seed));
				assertEquals("gothic", StationStyles.choose(Climate.SPOOKY, kind, seed));
			}
	}

	@Test
	void bigStationsInTheSnowAreSlateAndSmallOnesMostlyAlpine() {
		int alpine = 0;
		for (long seed = 0; seed < 300; seed++) {
			assertEquals("slate", StationStyles.choose(Climate.SNOWY, Hub.Kind.GRAND, seed));
			assertEquals("slate", StationStyles.choose(Climate.SNOWY, Hub.Kind.MEGA, seed));
			String halt = StationStyles.choose(Climate.SNOWY, Hub.Kind.HALT, seed);
			assertTrue(halt.equals("alpine") || halt.equals("timber"), halt);
			if (halt.equals("alpine"))
				alpine++;
		}
		assertTrue(alpine > 150 && alpine < 250, alpine + " of 300 alpine");
	}

	@Test
	void theSeedSpreadsTemperateStationsOverEveryStyleOffered() {
		Set<String> halts = new HashSet<>(), grand = new HashSet<>(), freight = new HashSet<>();
		for (long seed = 0; seed < 300; seed++) {
			halts.add(StationStyles.choose(Climate.TEMPERATE, Hub.Kind.HALT, seed));
			grand.add(StationStyles.choose(Climate.TEMPERATE, Hub.Kind.GRAND, seed));
			freight.add(StationStyles.choose(Climate.TEMPERATE, Hub.Kind.FREIGHT, seed));
		}
		assertEquals(Set.of("brick", "slate", "industrial", "timber"), halts);
		assertEquals(Set.of("brick", "slate", "industrial", "gothic", "deco"), grand);
		assertEquals(Set.of("industrial", "brick"), freight);
	}

	@Test
	void everyChosenStyleExistsAndEveryStyleIsChosenSomewhere() {
		Set<String> chosen = new HashSet<>();
		for (Climate climate : Climate.values())
			for (Hub.Kind kind : Hub.Kind.values())
				for (long seed = 0; seed < 100; seed++)
					chosen.add(StationStyles.choose(climate, kind, seed));
		assertEquals(Set.copyOf(StationStyles.names()), chosen);
	}

	@Test
	void everyStyleIsMadeOfBlocksTheGameAndCreateHave() {
		for (String name : StationStyles.names()) {
			StationStyle style = StationStyles.style(name);
			assertEquals(name, style.name());
			style.snowed();
		}
		assertEquals(Set.of(), Materials.missing());
	}
}
