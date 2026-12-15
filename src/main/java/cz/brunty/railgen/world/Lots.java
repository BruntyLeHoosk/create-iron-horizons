package cz.brunty.railgen.world;

import java.util.Arrays;
import java.util.List;

import com.simibubi.create.content.trains.track.TrackBlock;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowyDirtBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.common.Tags;

/**
 * Earthworks of station lots, and snow on what was built. A lot is levelled with everything above it cut away to the
 * sky and hollows below it filled; around it, terrain higher than a one-in-one slope up from the lot is cut back and
 * hollows down to a few blocks are filled with a berm. Where a lot is built up higher than that, its rim is a wall of
 * the station's masonry with buttresses. Everything is decided per column from the lot's geometry, the planned track
 * and this chunk's own blocks, so neighbouring chunks agree without reading each other.
 */
final class Lots {

	/** Deepest fill under a lot. */
	private static final int MAX_FILL = 48;
	/** Hollows beside a lot are filled to a berm when they are at most this deep below it. */
	static final int BERM_MAX = 6;
	private static final int BUTTRESS_SPACING = 6;
	private static final BlockState AIR = Blocks.AIR.defaultBlockState();
	private static final BlockState BALLAST = Blocks.GRAVEL.defaultBlockState();

	private final ChunkWriter out;
	private final long seed;
	/** For every column of the chunk: distance to the nearest track centre line, and that track's height. */
	private final double[] track = new double[256];
	private final int[] trackY = new int[256];

	Lots(ChunkWriter out, List<PathModel> paths, long seed) {
		this.out = out;
		this.seed = seed;
		Arrays.fill(track, Double.MAX_VALUE);
		int baseX = out.chunk.getMinBlockX();
		int baseZ = out.chunk.getMinBlockZ();
		for (PathModel path : paths)
			for (int index : path.samplesNear(out.chunk)) {
				double[] s = path.sample(index);
				for (int x = Math.max(baseX, (int) Math.floor(s[0] - TrackBuilder.SIDE)); x <= Math.min(baseX + 15,
					(int) Math.floor(s[0] + TrackBuilder.SIDE)); x++)
					for (int z = Math.max(baseZ, (int) Math.floor(s[2] - TrackBuilder.SIDE)); z <= Math.min(baseZ + 15,
						(int) Math.floor(s[2] + TrackBuilder.SIDE)); z++) {
						double d = Math.hypot(x + 0.5 - s[0], z + 0.5 - s[2]);
						int i = index(x, z);
						if (d < track[i]) {
							track[i] = d;
							trackY[i] = (int) Math.floor(s[1] + 1e-4);
						}
					}
			}
	}

	private static int index(int x, int z) {
		return (x & 15) | (z & 15) << 4;
	}

	/** Whether the column is in the loading gauge of a track. */
	boolean inGauge(int x, int z) {
		return out.contains(x, z) && track[index(x, z)] <= TrackBuilder.GAUGE;
	}

	/** Levels the lot and blends it into the terrain; an overgrown lot gets grass and bare patches. */
	void level(LotShape lot, StationStyle st, boolean overgrown) {
		int reach = lot.band() + 1;
		for (int x = Math.max(lot.x0() - reach, out.chunk.getMinBlockX()); x <= Math.min(lot.x1() + reach,
			out.chunk.getMaxBlockX()); x++)
			for (int z = Math.max(lot.z0() - reach, out.chunk.getMinBlockZ()); z <= Math.min(lot.z1() + reach,
				out.chunk.getMaxBlockZ()); z++) {
				double d = lot.distance(x, z);
				if (d == 0)
					flatten(lot, x, z, st, overgrown);
				else if (d <= lot.band())
					blend(lot, x, z, st);
				if (d > 0 && d <= reach)
					seal(lot, x, z, st);
			}
	}

	/** Cuts the column down to the lot and fills it up to it; track beds are left as the track builder made them. */
	private void flatten(LotShape lot, int x, int z, StationStyle st, boolean overgrown) {
		int y = lot.y();
		int i = index(x, z);
		boolean gauge = track[i] <= TrackBuilder.GAUGE;
		BlockState ground = out.get(x, y - 1, z);
		boolean natural = isSurface(ground, st);
		int top = out.level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
		for (int yy = gauge ? trackY[i] + 1 : y; yy < top; yy++) {
			BlockState state = out.get(x, yy, z);
			if (state.isAir() || state.getBlock() instanceof TrackBlock || yy == y && natural && isCover(state))
				continue;
			out.set(x, yy, z, AIR);
		}
		if (gauge) {
			fill(x, trackY[i] - 2, z, st.ground().fill());
			return;
		}
		boolean rim = lot.rim(x, z);
		boolean raised = fill(x, y - 2, z, rim ? st.walls().base() : st.ground().fill()) > 0;
		BlockState surface = rim && raised ? st.walls().base() : track[i] <= TrackBuilder.SIDE ? BALLAST
			: natural ? ground : st.ground().surface();
		if (surface != ground)
			out.set(x, y - 1, z, surface);
		if (overgrown && surface.is(Blocks.GRASS_BLOCK) && out.get(x, y, z).isAir())
			overgrow(x, y, z);
	}

	/** Grass and ferns on an abandoned lot, and patches where the ground shows through. */
	private void overgrow(int x, int y, int z) {
		if (Structures.hash(seed, x >> 1, y, z >> 1, 62) < 0.12)
			out.set(x, y - 1, z, Blocks.COARSE_DIRT.defaultBlockState());
		else if (Structures.hash(seed, x, y, z, 61) < 0.3)
			out.set(x, y, z, Blocks.SHORT_GRASS.defaultBlockState());
		else if (Structures.hash(seed, x, y, z, 61) < 0.36)
			out.set(x, y, z, Blocks.FERN.defaultBlockState());
	}

	/**
	 * Cuts back terrain above the slope from the lot, or fills a shallow hollow below it. Only natural ground is cut,
	 * so the track builder's tunnels and walls stay; its track beds are never filled over.
	 */
	private void blend(LotShape lot, int x, int z, StationStyle st) {
		int y = lot.y();
		int high = lot.highest(x, z);
		int top = out.level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
		int ground = top - 1;
		while (ground > out.minY && !ChunkWriter.isGround(out.get(x, ground, z)))
			ground--;
		if (!isNatural(out.get(x, ground, z)))
			return;
		if (ground > high) {
			int yy = top - 1;
			for (; yy > high; yy--) {
				BlockState state = out.get(x, yy, z);
				if (!state.isAir() && !isNatural(state))
					break;
				out.set(x, yy, z, AIR);
			}
			BlockState face = out.get(x, high, z);
			if (yy == high && face.is(BlockTags.DIRT) && !isSurface(face, st))
				out.set(x, high, z, st.ground().surface());
			return;
		}
		if (inGauge(x, z) || ground >= y - 2)
			return;
		if (y - 1 - ground > BERM_MAX) {
			if (lot.buttress(x, z, BUTTRESS_SPACING))
				for (int yy = ground + 1; yy <= y - 1; yy++)
					out.set(x, yy, z, st.walls().trim());
			return;
		}
		int low = lot.lowest(x, z);
		for (int yy = ground + 1; yy < low; yy++)
			out.set(x, yy, z, st.ground().fill());
		if (ground < low)
			out.set(x, low, z, out.get(x, low + 1, z).getFluidState().isEmpty() ? st.ground().surface()
				: st.ground().fill());
	}

	/** Turns fluid that a cut next to it would let pour out into the lot's fill. */
	private void seal(LotShape lot, int x, int z, StationStyle st) {
		int lowestCut = Integer.MAX_VALUE;
		for (Direction side : Direction.Plane.HORIZONTAL) {
			int nx = x + side.getStepX();
			int nz = z + side.getStepZ();
			if (lot.distance(nx, nz) <= lot.band())
				lowestCut = Math.min(lowestCut, lot.highest(nx, nz));
		}
		int top = out.level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
		for (int yy = lowestCut + 1; yy < top; yy++)
			if (!out.get(x, yy, z).getFluidState().isEmpty())
				out.set(x, yy, z, st.ground().fill());
	}

	/** Fills air, fluid and plants from {@code top} down to the ground, and says how many blocks it filled. */
	private int fill(int x, int top, int z, BlockState state) {
		int filled = 0;
		for (int yy = top; yy >= Math.max(out.minY, top - MAX_FILL); yy--) {
			if (ChunkWriter.isGround(out.get(x, yy, z)))
				break;
			out.set(x, yy, z, state);
			filled++;
		}
		return filled;
	}

	/**
	 * Snow where the biome lets it lie, on everything built in the box, the way the generator's own freeze pass puts
	 * it, so it lies on roofs and paving but not on stairs, slabs or lamps; never in the loading gauge.
	 */
	void snow(int x0, int z0, int x1, int z1) {
		for (int x = Math.max(x0, out.chunk.getMinBlockX()); x <= Math.min(x1, out.chunk.getMaxBlockX()); x++)
			for (int z = Math.max(z0, out.chunk.getMinBlockZ()); z <= Math.min(z1, out.chunk.getMaxBlockZ()); z++) {
				if (inGauge(x, z))
					continue;
				BlockPos pos = new BlockPos(x, out.level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z), z);
				if (!out.level.getBiome(pos).value().shouldSnow(out.level, pos))
					continue;
				out.set(x, pos.getY(), z, Blocks.SNOW.defaultBlockState());
				BlockState below = out.get(x, pos.getY() - 1, z);
				if (below.hasProperty(SnowyDirtBlock.SNOWY))
					out.set(x, pos.getY() - 1, z, below.setValue(SnowyDirtBlock.SNOWY, true));
			}
	}

	/** Ground a lot can keep as its surface where it already lies level with the lot. */
	private static boolean isSurface(BlockState state, StationStyle st) {
		return state.is(st.ground().surface().getBlock()) || state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.PODZOL)
			|| state.is(Blocks.MYCELIUM) || state.is(Blocks.COARSE_DIRT) || state.is(Blocks.MOSS_BLOCK)
			|| state.is(Blocks.SNOW_BLOCK) || state.is(Blocks.DIRT_PATH) || state.is(BlockTags.SAND);
	}

	/** Low plants and snow, kept on ground that the lot leaves as it was. */
	private static boolean isCover(BlockState state) {
		return state.is(Blocks.SNOW) || state.is(Blocks.SHORT_GRASS) || state.is(Blocks.FERN)
			|| state.is(BlockTags.SMALL_FLOWERS) || state.is(Blocks.DEAD_BUSH);
	}

	/** Terrain, plants, snow and water as the generator made them, which earthworks may cut away. */
	private static boolean isNatural(BlockState state) {
		return state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(BlockTags.DIRT) || state.is(BlockTags.SAND)
			|| state.is(BlockTags.TERRACOTTA) || state.is(Tags.Blocks.ORES) || state.is(BlockTags.SNOW)
			|| state.is(BlockTags.ICE) || state.is(Blocks.GRAVEL) || state.is(Blocks.CLAY) || state.is(Blocks.SANDSTONE)
			|| state.is(Blocks.RED_SANDSTONE) || state.is(Blocks.CALCITE) || state.is(Blocks.PACKED_MUD)
			|| state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS) || ChunkWriter.isVegetation(state)
			|| !state.getFluidState().isEmpty();
	}
}
