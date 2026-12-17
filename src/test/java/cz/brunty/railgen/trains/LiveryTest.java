package cz.brunty.railgen.trains;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
			looks.add(livery.upper() + " over " + livery.pillar() + " behind " + livery.face() + " under " + livery
				.roof());
		}
		assertEquals(12, Livery.COUNT, "as many as trains.regional allows");
		assertEquals(Livery.COUNT, mains.size());
		assertEquals(Livery.COUNT, mapColors.size());
		assertEquals(Livery.COUNT, looks.size(), "no two trains differ in their main colour only: " + looks);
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
	void theWindowsOfATrainStandInABandThatIsNotAllOfItsMainColour() {
		for (int number = 1; number <= Livery.COUNT; number++) {
			Livery livery = Livery.of(number);
			String main = livery.main().getName() + "_concrete";
			assertFalse(main.equals(livery.pillar()), "train " + number + " has pillars of its main colour");
		}
	}
}
