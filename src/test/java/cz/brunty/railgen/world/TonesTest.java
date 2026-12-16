package cz.brunty.railgen.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import cz.brunty.railgen.world.StationStyles.Climate;
import cz.brunty.railgen.world.Tones.Masonry;
import cz.brunty.railgen.world.Tones.Wood;

class TonesTest {

	@Test
	void theLandChoosesTheMaterials() {
		assertEquals(Masonry.SANDSTONE, Tones.masonry(Climate.DESERT)[0]);
		assertEquals(Masonry.RED_SANDSTONE, Tones.masonry(Climate.BADLANDS)[0]);
		assertEquals(Masonry.DEEPSLATE, Tones.masonry(Climate.SNOWY)[0]);
		assertEquals(Masonry.MOSSY, Tones.masonry(Climate.SPOOKY)[0]);
		assertEquals(Masonry.MOSSY, Tones.masonry(Climate.SWAMP)[0]);
		assertEquals(List.of(Wood.SPRUCE), List.of(Tones.wood(Climate.SNOWY)));
		assertEquals(List.of(Wood.DARK_OAK), List.of(Tones.wood(Climate.SPOOKY)));
		assertEquals(List.of(Wood.ACACIA), List.of(Tones.wood(Climate.DESERT)));
		assertEquals(Tones.Ballast.TUFF, Tones.ballast(Climate.SNOWY));
		assertEquals(Tones.Ballast.TUFF, Tones.of(Climate.MOUNTAIN, 5).ballast());
		assertEquals(Tones.Ballast.GRAVEL, Tones.ballast(Climate.DESERT));
		assertEquals(Tones.Ballast.GRAVEL, Tones.of(Climate.TEMPERATE, 5).ballast());
		Set<Masonry> warm = EnumSet.of(Masonry.SANDSTONE, Masonry.RED_SANDSTONE, Masonry.LIMESTONE, Masonry.OCHRUM,
			Masonry.CRIMSITE, Masonry.GRANITE);
		for (Climate climate : new Climate[] { Climate.DESERT, Climate.BADLANDS })
			for (Masonry masonry : Tones.masonry(climate))
				assertTrue(warm.contains(masonry), climate + " has " + masonry);
	}

	@Test
	void everyClimateHasMaterialsAndTheSeedChoosesAmongThem() {
		for (Climate climate : Climate.values()) {
			Set<Masonry> seen = EnumSet.noneOf(Masonry.class);
			Set<Wood> woods = EnumSet.noneOf(Wood.class);
			for (int seed = -200; seed < 70000; seed += 7) {
				Tones tones = Tones.of(climate, seed);
				assertEquals(tones, Tones.of(climate, seed));
				seen.add(tones.masonry());
				woods.add(tones.wood());
			}
			assertEquals(EnumSet.copyOf(Arrays.asList(Tones.masonry(climate))), seen, climate.toString());
			assertEquals(EnumSet.copyOf(Arrays.asList(Tones.wood(climate))), woods, climate.toString());
		}
	}
}
