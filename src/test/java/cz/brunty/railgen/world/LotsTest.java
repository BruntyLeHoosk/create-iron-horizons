package cz.brunty.railgen.world;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
}
