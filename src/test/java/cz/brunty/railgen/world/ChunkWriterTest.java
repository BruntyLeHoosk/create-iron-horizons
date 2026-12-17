package cz.brunty.railgen.world;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

class ChunkWriterTest {

	/** A nest high in a crown over a cutting must not pass for ground that stands too high to be opened. */
	@Test
	void aNestOfBeesIsPartOfItsTreeAndNoGround() {
		assertTrue(ChunkWriter.isTree(Blocks.BEE_NEST.defaultBlockState()));
		assertFalse(ChunkWriter.isGround(Blocks.BEE_NEST.defaultBlockState()));
		assertFalse(LineMaterials.ground(Blocks.BEE_NEST.defaultBlockState()));
	}

	@Test
	void flowersAndBushesAreClearedAsPlantsAndWhatStandsInWaterIsNot() {
		for (Block plant : new Block[] { Blocks.SHORT_GRASS, Blocks.FERN, Blocks.DANDELION, Blocks.CORNFLOWER,
			Blocks.ROSE_BUSH, Blocks.SWEET_BERRY_BUSH, Blocks.OAK_SAPLING })
			assertTrue(TrackBuilder.plant(plant.defaultBlockState()), plant.toString());
		for (Block other : new Block[] { Blocks.AIR, Blocks.SEAGRASS, Blocks.WATER, Blocks.GRASS_BLOCK, Blocks.STONE_BRICKS,
			Blocks.VINE })
			assertFalse(TrackBuilder.plant(other.defaultBlockState()), other.toString());
	}
}
