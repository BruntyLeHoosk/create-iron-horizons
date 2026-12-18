package cz.brunty.railgen.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

class RailRuntimeTest {

	/** Leaves and logs are told by their tags, which the unit tests do not load. */
	@Test
	void whatNeighbouringChunksGrowIntoTheGaugeIsSweptAway() {
		for (Block block : new Block[] { Blocks.VINE, Blocks.COCOA, Blocks.MANGROVE_ROOTS, Blocks.MUDDY_MANGROVE_ROOTS,
			Blocks.MOSS_CARPET, Blocks.RED_MUSHROOM_BLOCK, Blocks.BROWN_MUSHROOM_BLOCK, Blocks.MUSHROOM_STEM,
			Blocks.MOSSY_COBBLESTONE, Blocks.PACKED_ICE, Blocks.BLUE_ICE,
			Blocks.DRIPSTONE_BLOCK, Blocks.POINTED_DRIPSTONE, Blocks.SHORT_GRASS, Blocks.BIG_DRIPLEAF,
			Blocks.BIG_DRIPLEAF_STEM, Blocks.AZALEA, Blocks.FLOWERING_AZALEA, Blocks.BAMBOO, Blocks.DIRT, Blocks.ROOTED_DIRT,
			Blocks.COARSE_DIRT })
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

	private static final BlockState BRICKS = Blocks.STONE_BRICKS.defaultBlockState();
	private static final BlockState GRAVEL = Blocks.GRAVEL.defaultBlockState();
	private static final BlockState TUFF = Blocks.TUFF.defaultBlockState();
	private static final BlockState AIR = Blocks.AIR.defaultBlockState();

	@Test
	void whatWasCarvedAwayIsPutBack() {
		for (Block carved : new Block[] { Blocks.AIR, Blocks.CAVE_AIR, Blocks.LAVA, Blocks.WATER, Blocks.FIRE,
			Blocks.VINE, Blocks.SHORT_GRASS })
			assertEquals(BRICKS, RailRuntime.mend(BRICKS, carved.defaultBlockState(), AIR), carved.toString());
		assertEquals(GRAVEL, RailRuntime.mend(GRAVEL, AIR, BRICKS));
	}

	@Test
	void whatStandsWhereItWasBuiltAndWhateverSolidReplacedItStay() {
		assertNull(RailRuntime.mend(BRICKS, BRICKS, AIR));
		assertNull(RailRuntime.mend(GRAVEL, GRAVEL, BRICKS));
		for (Block other : new Block[] { Blocks.NETHERRACK, Blocks.MAGMA_BLOCK, Blocks.OBSIDIAN, Blocks.COAL_ORE,
			Blocks.STONE, Blocks.CHEST, Blocks.STONE_BRICK_SLAB })
			for (BlockState built : new BlockState[] { BRICKS, GRAVEL })
				for (BlockState below : new BlockState[] { BRICKS, AIR })
					assertNull(RailRuntime.mend(built, other.defaultBlockState(), below), other.toString());
	}

	@Test
	void ballastOverAHollowGivesWayToTuffPutBackOrStillThere() {
		for (Block hollow : new Block[] { Blocks.AIR, Blocks.CAVE_AIR, Blocks.LAVA, Blocks.WATER }) {
			assertEquals(TUFF, RailRuntime.mend(GRAVEL, AIR, hollow.defaultBlockState()), hollow.toString());
			assertEquals(TUFF, RailRuntime.mend(GRAVEL, GRAVEL, hollow.defaultBlockState()), hollow.toString());
			assertEquals(TUFF, RailRuntime.mend(Blocks.SAND.defaultBlockState(), Blocks.LAVA.defaultBlockState(),
				hollow.defaultBlockState()), hollow.toString());
		}
	}
}
