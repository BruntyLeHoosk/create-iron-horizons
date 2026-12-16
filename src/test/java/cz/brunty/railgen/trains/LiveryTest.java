package cz.brunty.railgen.trains;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import net.minecraft.world.item.DyeColor;

class LiveryTest {

	@Test
	void everyRegionalTrainTheConfigAllowsHasALiveryOfItsOwn() {
		Set<DyeColor> mains = new HashSet<>();
		Set<Integer> mapColors = new HashSet<>();
		Set<String> looks = new HashSet<>();
		for (int number = 1; number <= Livery.COUNT; number++) {
			Livery livery = Livery.of(number);
			mains.add(livery.main());
			mapColors.add(livery.mapColor());
			looks.add(livery.band() + " under " + livery.roof());
		}
		assertEquals(12, Livery.COUNT, "as many as trains.regional allows");
		assertEquals(Livery.COUNT, mains.size());
		assertEquals(Livery.COUNT, mapColors.size());
		assertEquals(true, looks.size() >= 8, "bands and roofs vary: " + looks);
	}

	@Test
	void theMapKeepsTheColoursOfTheTrainsAlreadyRunning() {
		assertEquals(0xFF5A4F, TrainDesign.regionalColor(1));
		assertEquals(0x5B8CFF, TrainDesign.regionalColor(2));
		assertEquals(0xC08A5B, TrainDesign.regionalColor(12));
		assertEquals(DyeColor.RED, Livery.of(1).main());
		assertEquals(DyeColor.BROWN, Livery.of(12).main());
	}

	@Test
	void liveriesBeginAgainBeyondTheLast() {
		assertSame(Livery.of(1), Livery.of(Livery.COUNT + 1));
		assertSame(Livery.of(Livery.COUNT), Livery.of(0));
	}

	@Test
	void seatsStandOutFromTheBenchesTheyStandBetween() {
		for (int number = 1; number <= Livery.COUNT; number++) {
			Livery livery = Livery.of(number);
			boolean dark = livery.band().contains("blackstone") || livery.band().contains("deepslate");
			assertEquals(dark ? DyeColor.LIGHT_GRAY : DyeColor.GRAY, livery.seats(), livery.band());
			assertNotEquals(livery.band(), livery.roof(), "the band and the roof of train " + number);
		}
	}
}
