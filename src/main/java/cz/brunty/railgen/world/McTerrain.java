package cz.brunty.railgen.world;

import java.util.List;
import java.util.OptionalInt;
import java.util.function.Predicate;

import cz.brunty.railgen.mixin.NoiseColumnInvoker;
import cz.brunty.railgen.plan.Terrain;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * Terrain heights straight from the chunk generator's noise, and the villages from where the generator will start
 * them; usable before any chunk exists.
 */
public record McTerrain(ChunkGenerator generator, RandomState randomState, LevelHeightAccessor heights,
	VillageSites villageSites, boolean terraFirmaCraft) implements Terrain {

	/** What TerraFirmaCraft registers its chunk generator as. */
	private static final ResourceLocation TERRAFIRMACRAFT = ResourceLocation.fromNamespaceAndPath("tfc", "overworld");

	/** The terrain of {@code level}'s generator for {@code seed}: the level's own, or what another seed would give. */
	public static McTerrain of(ServerLevel level, long seed) {
		ChunkGenerator generator = level.getChunkSource().getGenerator();
		RandomState randomState = level.getChunkSource().randomState();
		boolean terraFirmaCraft = generator.getTypeNameForDataFixer().filter(type -> type.location().equals(
			TERRAFIRMACRAFT)).isPresent();
		if (seed != level.getSeed()) {
			// its generator is set up with the seed of its world and makes no other terrain
			if (terraFirmaCraft)
				throw new IllegalArgumentException("TerraFirmaCraft's generator knows only the seed of its own world");
			// as the level makes its own
			NoiseGeneratorSettings settings = generator instanceof NoiseBasedChunkGenerator noise
				? noise.generatorSettings().value() : NoiseGeneratorSettings.dummy();
			randomState = RandomState.create(settings, level.registryAccess().lookupOrThrow(Registries.NOISE), seed);
		}
		return new McTerrain(generator, randomState, level, new VillageSites(generator, randomState, level, seed),
			terraFirmaCraft);
	}

	/** Where the game starts looking for the spawn point of a world with this terrain. */
	public BlockPos spawnTarget() {
		return randomState.sampler().findSpawnPosition();
	}

	/**
	 * Both heights from one walk down the column where the generator is the game's own: every walk first sets up the
	 * noise of the column's cell, which costs far more than the walk. TerraFirmaCraft's generator has one height for
	 * a column; any other generator is asked twice.
	 */
	@Override
	public int[] column(int x, int z) {
		if (terraFirmaCraft)
			return terraFirmaCraftColumn(generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, heights,
				randomState), seaLevel());
		if (generator.getClass() != NoiseBasedChunkGenerator.class)
			return Terrain.super.column(x, z);
		Walk walk = new Walk();
		OptionalInt floor = ((NoiseColumnInvoker) generator).create_railgen$iterateNoiseColumn(heights, randomState, x, z, null,
			walk);
		if (floor.isEmpty())
			return Terrain.super.column(x, z);
		int surface = floor.getAsInt() + walk.tested - 1 - walk.firstNotAir;
		return new int[] { surface, surface > seaLevel() ? surface : floor.getAsInt() };
	}

	/**
	 * Stops a walk down a column at the block that {@link #floor} stops at and notes on the way which block
	 * {@link #surface} would have stopped at.
	 */
	private static final class Walk implements Predicate<BlockState> {

		private static final Predicate<BlockState> SURFACE = Heightmap.Types.WORLD_SURFACE_WG.isOpaque();
		private static final Predicate<BlockState> FLOOR = Heightmap.Types.OCEAN_FLOOR_WG.isOpaque();

		private int tested;
		private int firstNotAir = -1;

		@Override
		public boolean test(BlockState state) {
			if (firstNotAir < 0 && SURFACE.test(state))
				firstNotAir = tested;
			tested++;
			return FLOOR.test(state);
		}
	}

	/**
	 * {surface, floor} of a column for which TerraFirmaCraft's generator answers {@code sampled}, whichever height it
	 * is asked for: the height its terrain is shaped around. From sea level up its ground ends with the block at that
	 * height, below sea level a block higher, and water fills what lies lower up to sea level: its seas, lakes and
	 * rivers all stand there. What it hollows out under that height cannot be told from the answer: the mouth of a
	 * cave, a sinkhole, and the water that its aquifers leave in one above sea level.
	 */
	static int[] terraFirmaCraftColumn(int sampled, int seaLevel) {
		int floor = sampled < seaLevel ? sampled + 2 : sampled + 1;
		return new int[] { Math.max(floor, seaLevel), floor };
	}

	@Override
	public int surface(int x, int z) {
		return terraFirmaCraft ? column(x, z)[0]
			: generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, heights, randomState);
	}

	@Override
	public int floor(int x, int z) {
		return terraFirmaCraft ? column(x, z)[1]
			: generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, heights, randomState);
	}

	@Override
	public List<int[]> villages(int minX, int minZ, int maxX, int maxZ) {
		return villageSites.within(minX, minZ, maxX, maxZ);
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
