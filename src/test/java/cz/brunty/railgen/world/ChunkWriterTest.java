package cz.brunty.railgen.world;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

class ChunkWriterTest {

	/** A nest high in a crown over a cutting must not pass for ground that stands too high to be opened. */
	@Test
	void aNestOfBeesIsPartOfItsTreeAndNoGround() {
		assertTrue(ChunkWriter.isTree(Blocks.BEE_NEST.defaultBlockState()));
		assertFalse(ChunkWriter.isGround(Blocks.BEE_NEST.defaultBlockState()));
		assertFalse(LineMaterials.ground(Blocks.BEE_NEST.defaultBlockState()));
	}

	/** Ballast the generator laid over a cave hangs there in a vanilla world too, and must not be mended later. */
	@Test
	void onlyGravelAndSandOverAHollowDoNotRest() {
		for (Block block : new Block[] { Blocks.AIR, Blocks.CAVE_AIR, Blocks.WATER, Blocks.SHORT_GRASS }) {
			BlockState hollow = block.defaultBlockState();
			assertFalse(ChunkWriter.rests(Blocks.GRAVEL.defaultBlockState(), hollow), block.toString());
			assertFalse(ChunkWriter.rests(Blocks.SAND.defaultBlockState(), hollow), block.toString());
			assertTrue(ChunkWriter.rests(Blocks.TUFF.defaultBlockState(), hollow), block.toString());
		}
		assertTrue(ChunkWriter.rests(Blocks.GRAVEL.defaultBlockState(), Blocks.STONE.defaultBlockState()));
		assertTrue(ChunkWriter.rests(Blocks.SAND.defaultBlockState(), Blocks.GRAVEL.defaultBlockState()));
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
