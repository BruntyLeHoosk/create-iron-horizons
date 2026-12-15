package cz.brunty.railgen.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LotShapeTest {

	private final LotShape lot = new LotShape(-10, -5, 10, 5, 64, 8);

	@Test
	void groundInsideTheLotIsLevelWithItsSurface() {
		for (int x = -10; x <= 10; x++)
			for (int z = -5; z <= 5; z++) {
				assertEquals(63, lot.highest(x, z));
				assertEquals(63, lot.lowest(x, z));
			}
	}

	@Test
	void slopesRiseAndFallOneBlockPerBlockOutward() {
		for (int d = 1; d <= 8; d++) {
			assertEquals(63 + d, lot.highest(10 + d, 0));
			assertEquals(63 - d, lot.lowest(0, -5 - d));
		}
		// round the corners by distance, so the cut never leaves a step sharper than the slopes beside it
		assertEquals(Math.sqrt(2), lot.distance(11, 6), 1e-9);
		assertEquals(65, lot.highest(11, 6));
		assertEquals(62, lot.lowest(11, 6));
	}

	@Test
	void slopeHeightsNeverJumpMoreThanOneBlockBetweenNeighbours() {
		for (int x = -25; x <= 25; x++)
			for (int z = -20; z <= 20; z++) {
				assertTrue(Math.abs(lot.highest(x, z) - lot.highest(x + 1, z)) <= 1, x + " " + z);
				assertTrue(Math.abs(lot.highest(x, z) - lot.highest(x, z + 1)) <= 1, x + " " + z);
				assertTrue(Math.abs(lot.lowest(x, z) - lot.lowest(x + 1, z)) <= 1, x + " " + z);
			}
	}

	@Test
	void rimIsTheOutermostRingOfTheBox() {
		assertTrue(lot.rim(-10, 0));
		assertTrue(lot.rim(3, 5));
		assertFalse(lot.rim(-9, 4));
		assertFalse(lot.rim(-11, 0));
	}

	@Test
	void buttressesStandAgainstTheSidesAtTheirSpacing() {
		assertTrue(lot.buttress(-10, -6, 4));
		assertTrue(lot.buttress(-6, 6, 4));
		assertFalse(lot.buttress(-8, 6, 4));
		assertTrue(lot.buttress(11, -2, 3));
		assertFalse(lot.buttress(11, -1, 3));
		assertFalse(lot.buttress(11, -6, 3), "not beyond the box's corner");
		assertFalse(lot.buttress(12, -5, 3), "only against the wall");
	}
}
