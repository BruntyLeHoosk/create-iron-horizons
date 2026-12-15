package cz.brunty.railgen.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class BuilderTest {

	@Test
	void piersStandBetweenBaysCentredOnTheMiddle() {
		for (int a = -11; a <= 11; a++)
			assertEquals(Math.abs(a) % 4 == 2, Builder.isPier(a, 0, 4), "at " + a);
		assertTrue(Builder.isPier(103, 100, 6));
		assertFalse(Builder.isPier(100, 100, 6));
	}

	@Test
	void longNamesWrapAtSpacesIntoTwoLines() {
		assertEquals(List.of("Kladno"), Builder.wrap("Kladno"));
		assertEquals(List.of("Upper Brook", "Junction"), Builder.wrap("Upper Brook Junction"));
		assertEquals(List.of("Saint Mary", "Magdalene Upper Halt"), Builder.wrap("Saint Mary Magdalene Upper Halt"));
	}

	@Test
	void aCollapsedBuildingLosesItsWallsFromTheTopAndKeepsItsFloor() {
		Collapse collapse = Collapse.of(42, 0, 0, 20, 10, 64, 70, 0.6);
		for (int x = 0; x <= 20; x++)
			for (int z = 0; z <= 10; z++) {
				assertFalse(collapse.gone(x, 64, z), "floor at " + x + ", " + z);
				boolean below = false;
				for (int y = 70; y > 64; y--) {
					boolean gone = collapse.gone(x, y, z);
					assertFalse(below && gone, "a block falls above one that stands at " + x + ", " + y + ", " + z);
					below |= !gone;
				}
			}
	}

	@Test
	void aBuildingFallsInMostAtItsCorner() {
		Collapse collapse = Collapse.of(7, 0, 0, 20, 10, 64, 70, 0.6);
		int cx = collapse.cornerX(), cz = collapse.cornerZ();
		assertTrue(collapse.gone(cx, 65, cz), "the corner is down to the floor");
		int far = 20 - cx, farZ = 10 - cz;
		assertFalse(collapse.gone(far, 69, farZ), "the opposite corner stands");
	}

	@Test
	void anEaveStandsOnlyOnAWallThatStandsAndARoofOnlyOverARoomThatDoes() {
		Collapse collapse = Collapse.of(42, 0, 0, 20, 10, 64, 70, 0.6);
		for (int x = -1; x <= 21; x++)
			for (int z = -1; z <= 11; z++) {
				if (collapse.gone(x, 71, z))
					continue;
				int wx = Math.clamp(x, 0, 20), wz = Math.clamp(z, 0, 10);
				int reach = wx > 0 && wx < 20 && wz > 0 && wz < 10 ? 1 : 0;
				for (int dx = -reach; dx <= reach; dx++)
					for (int dz = -reach; dz <= reach; dz++)
						assertFalse(collapse.gone(wx + dx, 69, wz + dz), "roof at " + x + ", " + z
							+ " over a fallen wall at " + (wx + dx) + ", " + (wz + dz));
			}
	}

	/** A verge or an eave outside the walls stands or falls with the gable or the roof edge over the wall. */
	@Test
	void whatHangsOutsideTheWallsGoesWithWhatIsOverThem() {
		for (long seed = 0; seed < 50; seed++) {
			Collapse collapse = Collapse.of(seed, 0, 0, 20, 10, 64, 70, 0.6);
			for (int x = -1; x <= 21; x++)
				for (int z = -1; z <= 11; z++)
					if (x < 0 || x > 20 || z < 0 || z > 10)
						for (int y = 71; y <= 76; y++)
							assertEquals(collapse.gone(Math.clamp(x, 0, 20), y, Math.clamp(z, 0, 10)),
								collapse.gone(x, y, z), "seed " + seed + " at " + x + ", " + y + ", " + z);
		}
	}

	@Test
	void theSameSeedAndPlaceGiveTheSameCollapse() {
		assertEquals(Collapse.of(5, 10, 20, 30, 40, 64, 72, 0.5), Collapse.of(5, 10, 20, 30, 40, 64, 72, 0.5));
	}
}
