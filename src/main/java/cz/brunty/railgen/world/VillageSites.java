package cz.brunty.railgen.world;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;

/**
 * Where the game will build its villages, told before any chunk exists the way the generator itself decides it: a
 * village starts in the one chunk its placement picks in every square of its grid, if the biome on the ground there
 * is one of a village's. The generator looks at the biome in the middle of the village's first piece, which is known
 * only once the piece is chosen; this looks at the corner of the chunk the piece is put at, a few blocks from it.
 * A placement that keeps away from other structures is taken as if it did not. A world made without structures has
 * no villages.
 */
final class VillageSites {

	private static final int[] NONE = {};

	/** One set of villages: where they may start and what starts there. */
	private record Kind(RandomSpreadStructurePlacement placement, List<Structure> villages) {}

	private final ChunkGenerator generator;
	private final RandomState randomState;
	private final ServerLevel level;
	private final long seed;
	private final List<Kind> kinds = new ArrayList<>();
	/** The village {x, z} of every square of a kind's grid that was asked for, or {@link #NONE}. */
	private final List<Map<Long, int[]>> known = new ArrayList<>();

	VillageSites(ChunkGenerator generator, RandomState randomState, ServerLevel level, long seed) {
		this.generator = generator;
		this.randomState = randomState;
		this.level = level;
		this.seed = seed;
		if (!level.getServer().getWorldData().worldGenOptions().generateStructures())
			return;
		for (Holder<StructureSet> set : level.getChunkSource().getGeneratorState().possibleStructureSets()) {
			List<Structure> villages = set.value().structures().stream().filter(entry -> entry.structure().is(
				StructureTags.VILLAGE)).map(entry -> entry.structure().value()).toList();
			if (!villages.isEmpty() && set.value().placement() instanceof RandomSpreadStructurePlacement placement) {
				kinds.add(new Kind(placement, villages));
				known.add(new ConcurrentHashMap<>());
			}
		}
	}

	/** The villages that start between (minX, minZ) and (maxX, maxZ). */
	List<int[]> within(int minX, int minZ, int maxX, int maxZ) {
		List<int[]> found = new ArrayList<>();
		for (int k = 0; k < kinds.size(); k++) {
			Kind kind = kinds.get(k);
			int spacing = kind.placement.spacing();
			for (int i = Math.floorDiv(minX >> 4, spacing); i <= Math.floorDiv(maxX >> 4, spacing); i++)
				for (int j = Math.floorDiv(minZ >> 4, spacing); j <= Math.floorDiv(maxZ >> 4, spacing); j++) {
					int squareX = i * spacing;
					int squareZ = j * spacing;
					int[] village = known.get(k).computeIfAbsent(ChunkPos.asLong(i, j), key -> village(kind, squareX,
						squareZ));
					if (village != NONE && village[0] >= minX && village[0] <= maxX && village[1] >= minZ && village[1]
						<= maxZ)
						found.add(village);
				}
		}
		return found;
	}

	private int[] village(Kind kind, int squareX, int squareZ) {
		ChunkPos chunk = kind.placement.getPotentialStructureChunk(seed, squareX, squareZ);
		if (!kind.placement.applyAdditionalChunkRestrictions(chunk.x, chunk.z, seed))
			return NONE;
		int x = chunk.getMinBlockX();
		int z = chunk.getMinBlockZ();
		int y = generator.getFirstFreeHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level, randomState);
		Holder<Biome> biome = generator.getBiomeSource().getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y),
			QuartPos.fromBlock(z), randomState.sampler());
		for (Structure village : kind.villages)
			if (village.biomes().contains(biome))
				return new int[] { x, z };
		return NONE;
	}
}
