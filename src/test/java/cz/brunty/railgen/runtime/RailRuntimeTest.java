package cz.brunty.railgen.runtime;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

class RailRuntimeTest {

	/** Leaves and logs are told by their tags, which the unit tests do not load. */
	@Test
	void whatNeighbouringChunksGrowIntoTheGaugeIsSweptAway() {
		for (Block block : new Block[] { Blocks.VINE, Blocks.COCOA, Blocks.MANGROVE_ROOTS, Blocks.MUDDY_MANGROVE_ROOTS,
			Blocks.MOSS_CARPET, Blocks.RED_MUSHROOM_BLOCK, Blocks.BROWN_MUSHROOM_BLOCK, Blocks.MUSHROOM_STEM,
			Blocks.MOSSY_COBBLESTONE, Blocks.PACKED_ICE, Blocks.BLUE_ICE,
			Blocks.DRIPSTONE_BLOCK, Blocks.POINTED_DRIPSTONE, Blocks.SHORT_GRASS, Blocks.BIG_DRIPLEAF,
			Blocks.BIG_DRIPLEAF_STEM, Blocks.AZALEA, Blocks.FLOWERING_AZALEA, Blocks.BAMBOO })
			assertTrue(RailRuntime.overgrowth(block.defaultBlockState()), block.toString());
		assertTrue(RailRuntime.overgrowth(Blocks.MANGROVE_ROOTS.defaultBlockState().setValue(
			BlockStateProperties.WATERLOGGED, true)));
	}

	@Test
	void groundWaterAndAirStay() {
		for (Block block : new Block[] { Blocks.AIR, Blocks.WATER, Blocks.STONE, Blocks.COBBLESTONE, Blocks.ICE,
			Blocks.SNOW_BLOCK, Blocks.MUD, Blocks.GRAVEL, Blocks.SEAGRASS, Blocks.RAIL })
			assertFalse(RailRuntime.overgrowth(block.defaultBlockState()), block.toString());
	}
}
