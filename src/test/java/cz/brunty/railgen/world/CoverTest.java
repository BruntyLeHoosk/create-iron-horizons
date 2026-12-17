package cz.brunty.railgen.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

class CoverTest {

	@Test
	void aCutIntoSoilIsCoveredAgainAndRockStaysBare() {
		assertEquals(Cover.Surface.OWN, Cover.onCut(Cover.Kind.TURF, true));
		assertEquals(Cover.Surface.OWN, Cover.onCut(Cover.Kind.SAND, true));
		assertEquals(Cover.Surface.BARE, Cover.onCut(Cover.Kind.TURF, false), "turf does not grow on a rock face");
		assertEquals(Cover.Surface.BARE, Cover.onCut(Cover.Kind.ROCK, true));
	}

	@Test
	void aFillKeepsTheGroundItStandsOn() {
		for (Cover.Kind kind : Cover.Kind.values())
			assertEquals(kind == Cover.Kind.ROCK ? Cover.Surface.EARTH : Cover.Surface.OWN, Cover.onFill(kind));
		assertEquals(Cover.Core.DIRT, Cover.core(Cover.Kind.TURF));
		assertEquals(Cover.Core.DIRT, Cover.core(Cover.Kind.SNOW));
		assertEquals(Cover.Core.SANDSTONE, Cover.core(Cover.Kind.SAND));
		assertEquals(Cover.Core.RED_SANDSTONE, Cover.core(Cover.Kind.RED_SAND));
		assertEquals(Cover.Core.OWN, Cover.core(Cover.Kind.TERRACOTTA));
		assertEquals(Cover.Core.RUBBLE, Cover.core(Cover.Kind.ROCK));
	}

	@Test
	void nothingThatFallsIsFilledIn() {
		for (Cover.Kind kind : Cover.Kind.values()) {
			if (Cover.loose(kind))
				assertNotEquals(Cover.Core.OWN, Cover.core(kind), kind + " would be filled in loose");
		}
		assertTrue(Cover.loose(Cover.Kind.SAND));
		assertTrue(Cover.loose(Cover.Kind.GRAVEL));
		assertFalse(Cover.loose(Cover.Kind.TURF));
	}

	@Test
	void theCessIsAMixThatStaysPutAndCarriesSnow() {
		Map<Cover.Cess, Integer> seen = new EnumMap<>(Cover.Cess.class);
		for (int x = -150; x < 150; x++)
			for (int z = -150; z < 150; z++) {
				Cover.Cess cess = Cover.cess(Cover.Kind.TURF, x, z, false);
				assertEquals(cess, Cover.cess(Cover.Kind.TURF, x, z, false));
				seen.merge(cess, 1, Integer::sum);
				assertNotEquals(Cover.Cess.PATH, Cover.cess(Cover.Kind.TURF, x, z, true), "a path cannot carry snow");
				assertNotEquals(Cover.Cess.PATH, Cover.cess(Cover.Kind.SAND, x, z, false), "no path is trodden in sand");
			}
		int columns = 300 * 300;
		assertEquals(0.6, seen.get(Cover.Cess.OWN) / (double) columns, 0.03);
		assertEquals(0.25, seen.get(Cover.Cess.GRAVEL) / (double) columns, 0.03);
		assertEquals(0.15, seen.get(Cover.Cess.PATH) / (double) columns, 0.03);
		assertEquals(Cover.cess(Cover.Kind.TURF, 0, 0, false), Cover.cess(Cover.Kind.TURF, 2, 2, false),
			"a patch is three blocks across");
	}

	@Test
	void theShoulderTakesTheTopOfTheLand() {
		assertEquals(Cover.Cess.OWN, Cover.shoulder(Cover.Kind.TURF), "grass where grass grows");
		assertEquals(Cover.Cess.OWN, Cover.shoulder(Cover.Kind.SAND), "sand in the desert");
		assertEquals(Cover.Cess.OWN, Cover.shoulder(Cover.Kind.SNOW), "snow where it lies");
		assertEquals(Cover.Cess.EARTH, Cover.shoulder(Cover.Kind.ROCK), "trodden earth on rock");
		assertEquals(Cover.Cess.EARTH, Cover.shoulder(Cover.Kind.EARTH));
	}
}
