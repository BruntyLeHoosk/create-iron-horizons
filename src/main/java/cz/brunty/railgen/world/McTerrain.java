package cz.brunty.railgen.world;

import cz.brunty.railgen.plan.Terrain;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;

/** Terrain heights straight from the chunk generator's noise; usable before any chunk exists. */
record McTerrain(ChunkGenerator generator, RandomState randomState, LevelHeightAccessor heights) implements Terrain {

	@Override
	public int surface(int x, int z) {
		return generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, heights, randomState);
	}

	@Override
	public int floor(int x, int z) {
		return generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, heights, randomState);
	}

	@Override
	public int seaLevel() {
		return generator.getSeaLevel();
	}

	@Override
	public int minY() {
		return heights.getMinBuildHeight();
	}

	@Override
	public int maxY() {
		return heights.getMaxBuildHeight();
	}
}
