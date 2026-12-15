package cz.brunty.railgen.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

class LotsTest {

	@Test
	void plantsNothingCanBePlacedIntoCountAsGrown() {
		for (Block plant : new Block[] { Blocks.POPPY, Blocks.SUNFLOWER, Blocks.ROSE_BUSH, Blocks.RED_MUSHROOM,
			Blocks.OAK_SAPLING, Blocks.SUGAR_CANE, Blocks.CACTUS, Blocks.BAMBOO, Blocks.BAMBOO_SAPLING,
			Blocks.SWEET_BERRY_BUSH, Blocks.PUMPKIN, Blocks.MELON, Blocks.LILY_PAD, Blocks.AZALEA,
			Blocks.MANGROVE_PROPAGULE, Blocks.MANGROVE_ROOTS, Blocks.MOSS_CARPET, Blocks.PINK_PETALS })
			assertTrue(Lots.isGrown(plant.defaultBlockState()), plant.toString());
	}

	/** Logs and leaves are told by their tags, which only a running game fills in. */
	@Test
	void hugeMushroomsAndReplaceablePlantsCountAsGrown() {
		for (Block plant : new Block[] { Blocks.VINE, Blocks.SHORT_GRASS, Blocks.TALL_GRASS, Blocks.FERN,
			Blocks.DEAD_BUSH, Blocks.RED_MUSHROOM_BLOCK, Blocks.BROWN_MUSHROOM_BLOCK, Blocks.MUSHROOM_STEM })
			assertTrue(Lots.isGrown(plant.defaultBlockState()), plant.toString());
	}

	@Test
	void whatIsBuiltOrGroundIsNotGrown() {
		for (Block built : new Block[] { Blocks.AIR, Blocks.WATER, Blocks.STONE, Blocks.GRASS_BLOCK, Blocks.GRAVEL,
			Blocks.STONE_BRICKS, Blocks.STONE_BRICK_WALL, Blocks.OAK_PLANKS, Blocks.OAK_FENCE, Blocks.LANTERN,
			Blocks.RAIL, Blocks.CARVED_PUMPKIN, Blocks.HAY_BLOCK })
			assertFalse(Lots.isGrown(built.defaultBlockState()), built.toString());
	}

	/** Where a track bridges another, a column beside both knows the lower one's gauge though the higher is nearer. */
	@Test
	void aColumnKnowsTheGaugeOfALowerTrackWhereAHigherOneIsNearer() {
		List<double[]> low = new ArrayList<>();
		List<double[]> high = new ArrayList<>();
		for (double t = 0; t <= 16; t += 0.5) {
			low.add(new double[] { t, 64, 8.5 });
			high.add(new double[] { 8.5, 72, t });
		}
		double[] track = new double[256];
		int[] trackY = new int[256];
		int[] gaugeLow = new int[256];
		int[] gaugeHigh = new int[256];
		Lots.measure(List.of(low, high), 0, 0, track, trackY, gaugeLow, gaugeHigh);

		int beside = 8 | 10 << 4;
		assertEquals(0, track[beside]);
		assertEquals(72, trackY[beside]);
		assertEquals(64, gaugeLow[beside]);
		assertEquals(72, gaugeHigh[beside]);

		int lowOnly = 2 | 9 << 4;
		assertEquals(64, trackY[lowOnly]);
		assertEquals(64, gaugeLow[lowOnly]);
		assertEquals(64, gaugeHigh[lowOnly]);

		int neither = 2 | 2 << 4;
		assertEquals(Integer.MAX_VALUE, gaugeLow[neither]);
		assertEquals(Integer.MIN_VALUE, gaugeHigh[neither]);
	}
}
