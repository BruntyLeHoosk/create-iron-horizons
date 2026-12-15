package cz.brunty.railgen.world;

import cz.brunty.railgen.plan.Terrain;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;

/** Terrain heights straight from the chunk generator's noise; usable before any chunk exists. */
public record McTerrain(ChunkGenerator generator, RandomState randomState, LevelHeightAccessor heights)
	implements Terrain {

	/** The terrain of {@code level}'s generator for {@code seed}: the level's own, or what another seed would give. */
	public static McTerrain of(ServerLevel level, long seed) {
		ChunkGenerator generator = level.getChunkSource().getGenerator();
		if (seed == level.getSeed())
			return new McTerrain(generator, level.getChunkSource().randomState(), level);
		// as the level makes its own
		NoiseGeneratorSettings settings = generator instanceof NoiseBasedChunkGenerator noise
			? noise.generatorSettings().value() : NoiseGeneratorSettings.dummy();
		return new McTerrain(generator, RandomState.create(settings, level.registryAccess().lookupOrThrow(
			Registries.NOISE), seed), level);
	}

	/** Where the game starts looking for the spawn point of a world with this terrain. */
	public BlockPos spawnTarget() {
		return randomState.sampler().findSpawnPosition();
	}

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
