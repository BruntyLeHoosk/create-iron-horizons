package cz.brunty.railgen.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ShedTest {

	/** A central station's shed: tracks at z -6, 0 and 6, platforms between and outside them. */
	private final Shed grand = new Shed(-11, 11, 64, 7, 3);
	/** A terminal's shed over five tracks from z -12 to 12. */
	private final Shed terminal = new Shed(-18, 18, 64, 9, 6);

	@Test
	void roofRisesFromTheEavesToTheMiddle() {
		assertEquals(64 + 7, grand.top(-11));
		assertEquals(64 + 7, grand.top(11));
		assertEquals(64 + 10, grand.top(0));
		for (int z = -11; z < 0; z++)
			assertTrue(grand.top(z) <= grand.top(z + 1));
	}

	@Test
	void trackBoardsOverTheOuterPlatformsOfACentralStationGetOneRow() {
		int bottom = 64 + TrackBuilder.CLEARANCE + 1;
		assertTrue(grand.above(2, 4, bottom + 1), "inner platform");
		assertFalse(grand.above(8, 10, bottom + 1), "outer platform, under the low eaves");
		for (int z = 8; z <= 10; z++)
			assertTrue(grand.top(z) > bottom, "a single row still fits under the eaves at " + z);
	}

	@Test
	void everyTerminalPlatformTakesATwoRowBoard() {
		int bottom = 64 + TrackBuilder.CLEARANCE + 1;
		for (int middle : new int[] { -15, -9, -3, 3, 9, 15 })
			assertTrue(terminal.above(middle - 1, middle + 1, bottom + 1), "platform at " + middle);
	}
}
