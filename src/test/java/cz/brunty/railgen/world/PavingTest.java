package cz.brunty.railgen.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PavingTest {

	@Test
	void checkerAlternatesAlongBothAxes() {
		for (int x = -5; x <= 5; x++)
			for (int z = -5; z <= 5; z++) {
				assertNotEquals(Paving.CHECKER.second(x, z, 0), Paving.CHECKER.second(x + 1, z, 0));
				assertNotEquals(Paving.CHECKER.second(x, z, 0), Paving.CHECKER.second(x, z + 1, 0));
			}
	}

	@Test
	void stripesCrossThePlatformEveryFourBlocks() {
		int count = 0;
		for (int x = -8; x < 8; x++) {
			assertEquals(Paving.STRIPES.second(x, 0, 0), Paving.STRIPES.second(x, 7, 0));
			if (Paving.STRIPES.second(x, 0, 0))
				count++;
		}
		assertEquals(4, count);
	}

	@Test
	void speckleFollowsTheRandomNumber() {
		assertTrue(Paving.SPECKLE.second(3, 4, 0.1));
		assertFalse(Paving.SPECKLE.second(3, 4, 0.9));
	}

	@Test
	void herringboneLaysPairsOfBlocks() {
		for (int x = -8; x < 8; x += 2)
			for (int z = -3; z <= 3; z++) {
				assertEquals(Paving.HERRINGBONE.second(x, z, 0), Paving.HERRINGBONE.second(x + 1, z, 0));
				assertNotEquals(Paving.HERRINGBONE.second(x, z, 0), Paving.HERRINGBONE.second(x, z + 1, 0));
			}
	}
}
