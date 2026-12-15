package cz.brunty.railgen.world;

import java.util.Arrays;
import java.util.List;

import com.simibubi.create.content.trains.track.TrackBlock;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.BambooSaplingBlock;
import net.minecraft.world.level.block.BambooStalkBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.level.block.GrowingPlantBlock;
import net.minecraft.world.level.block.HugeMushroomBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.MangroveRootsBlock;
import net.minecraft.world.level.block.SnowyDirtBlock;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.common.Tags;

/**
 * Earthworks of station lots, and snow on what was built. A lot is levelled with everything above it cut away to the
 * sky and hollows below it filled; around it, terrain higher than a one-in-one slope up from the lot is cut back and
 * hollows down to a few blocks are filled with a berm. Where a lot is built up higher than that, its rim is a wall of
 * the station's masonry with buttresses, a coping and a railing, on land as on a quay. Everything is decided per
 * column from the lot's geometry, the planned track and this chunk's own blocks, so neighbouring chunks agree without
 * reading each other.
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
	private final List<PathModel> paths;
	/**
	 * For every column of the chunk: distance to the nearest track centre line and that track's height, and the
	 * heights of the lowest and the highest track whose loading gauge covers the column; found when first asked, as
	 * most chunks have no lot.
	 */
	private double[] track;
	private int[] trackY;
	private int[] gaugeLow;
	private int[] gaugeHigh;

	Lots(ChunkWriter out, List<PathModel> paths, long seed) {
		this.out = out;
		this.seed = seed;
		this.paths = paths;
	}

	private void scan() {
		if (track != null)
			return;
		track = new double[256];
		trackY = new int[256];
		gaugeLow = new int[256];
		gaugeHigh = new int[256];
		List<List<double[]>> samples = paths.stream()
			.map(path -> path.samplesNear(out.chunk).stream().map(path::sample).toList()).toList();
		measure(samples, out.chunk.getMinBlockX(), out.chunk.getMinBlockZ(), track, trackY, gaugeLow, gaugeHigh);
	}

	/**
	 * Measures every column of the chunk at {@code baseX, baseZ} against the tracks, each given by its samples near
	 * the chunk: the distance to the nearest centre line and that track's height, and the heights of the lowest and
	 * the highest track whose loading gauge covers the column ({@link Integer#MAX_VALUE} and {@link Integer#MIN_VALUE}
	 * where none does). Every track is measured from its own nearest sample, so a column between two tracks at
	 * different heights knows both gauges, whichever track is nearer.
	 */
	static void measure(List<List<double[]>> tracks, int baseX, int baseZ, double[] track, int[] trackY, int[] gaugeLow,
		int[] gaugeHigh) {
		Arrays.fill(track, Double.MAX_VALUE);
		Arrays.fill(gaugeLow, Integer.MAX_VALUE);
		Arrays.fill(gaugeHigh, Integer.MIN_VALUE);
		double[] nearest = new double[256];
		int[] nearestY = new int[256];
		for (List<double[]> samples : tracks) {
			Arrays.fill(nearest, Double.MAX_VALUE);
			for (double[] s : samples)
				for (int x = Math.max(baseX, (int) Math.floor(s[0] - TrackBuilder.SIDE)); x <= Math.min(baseX + 15,
					(int) Math.floor(s[0] + TrackBuilder.SIDE)); x++)
					for (int z = Math.max(baseZ, (int) Math.floor(s[2] - TrackBuilder.SIDE)); z <= Math.min(baseZ + 15,
						(int) Math.floor(s[2] + TrackBuilder.SIDE)); z++) {
						double d = Math.hypot(x + 0.5 - s[0], z + 0.5 - s[2]);
						int i = index(x, z);
						if (d < nearest[i]) {
							nearest[i] = d;
							nearestY[i] = (int) Math.floor(s[1] + 1e-4);
						}
					}
			for (int i = 0; i < 256; i++) {
				if (nearest[i] < track[i]) {
					track[i] = nearest[i];
					trackY[i] = nearestY[i];
				}
				if (nearest[i] <= TrackBuilder.GAUGE) {
					gaugeLow[i] = Math.min(gaugeLow[i], nearestY[i]);
					gaugeHigh[i] = Math.max(gaugeHigh[i], nearestY[i]);
				}
			}
		}
	}

	/** Whether the block is on the level of a track whose loading gauge covers its column, or in such a gauge. */
	private boolean inGauge(int x, int y, int z) {
		scan();
		int i = index(x, z);
		return y >= gaugeLow[i] && y <= gaugeHigh[i] + TrackBuilder.CLEARANCE;
	}

	private static int index(int x, int z) {
		return (x & 15) | (z & 15) << 4;
	}

	/** Whether the column is in the loading gauge of a track. */
	boolean inGauge(int x, int z) {
		if (!out.contains(x, z))
			return false;
		scan();
		return track[index(x, z)] <= TrackBuilder.GAUGE;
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
		// once every cut in this chunk is made, so that a vine knows whether the leaves beside it are still there
		for (int x = Math.max(lot.x0() - reach, out.chunk.getMinBlockX()); x <= Math.min(lot.x1() + reach,
			out.chunk.getMaxBlockX()); x++)
			for (int z = Math.max(lot.z0() - reach, out.chunk.getMinBlockZ()); z <= Math.min(lot.z1() + reach,
				out.chunk.getMaxBlockZ()); z++) {
				double d = lot.distance(x, z);
				if (d > 0 && d <= lot.band())
					dropLooseVines(lot, x, z);
			}
	}

	/** Cuts the column down to the lot and fills it up to it; track beds are left as the track builder made them. */
	private void flatten(LotShape lot, int x, int z, StationStyle st, boolean overgrown) {
		int y = lot.y();
		int i = index(x, z);
		scan();
		boolean gauge = track[i] <= TrackBuilder.GAUGE;
		BlockState ground = out.get(x, y - 1, z);
		BlockState surface = ground;
		boolean sheer = false;
		if (gauge)
			// under the lowest track over the column, not the nearest: a higher one beside it would fill its gauge
			fill(x, gaugeLow[i] - 2, z, st.ground().fill());
		else {
			boolean rim = lot.rim(x, z);
			int raised = fill(x, y - 2, z, rim ? st.walls().base() : st.ground().fill());
			// a wall too high for a berm in front of it, over dry land or water, gets a coping and a railing
			sheer = rim && raised >= BERM_MAX && track[i] > TrackBuilder.SIDE;
			surface = sheer ? st.walls().trim() : rim && raised > 0 ? st.walls().base() : track[i] <= TrackBuilder.SIDE
				? BALLAST : isSurface(ground, st) ? ground : st.ground().surface();
			if (surface != ground)
				out.set(x, y - 1, z, surface);
		}
		// low plants and snow stay only on ground that stays: on a new surface they would stand on the wrong block
		boolean keepsCover = !gauge && surface == ground;
		int top = out.level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
		for (int yy = gauge ? gaugeLow[i] + 1 : y; yy < top; yy++) {
			BlockState state = out.get(x, yy, z);
			if (state.isAir() || state.getBlock() instanceof TrackBlock || yy == y && keepsCover && isCover(state))
				continue;
			// what stands between the gauge of a lower track and a nearer higher one is the higher one's bed
			if (gauge && yy > gaugeLow[i] + TrackBuilder.CLEARANCE && yy <= trackY[i])
				continue;
			out.set(x, yy, z, AIR);
		}
		if (sheer)
			out.setConnected(x, y, z, st.dress().lampPost());
		if (!gauge && overgrown && surface.is(Blocks.GRASS_BLOCK) && out.get(x, y, z).isAir())
			overgrow(x, y, z);
	}

	/** Grass and ferns on an abandoned lot, and patches where the ground shows through. */
	private void overgrow(int x, int y, int z) {
		if (Builder.hash(seed, x >> 1, y, z >> 1, 62) < 0.12)
			out.set(x, y - 1, z, Blocks.COARSE_DIRT.defaultBlockState());
		else if (Builder.hash(seed, x, y, z, 61) < 0.3)
			out.set(x, y, z, Blocks.SHORT_GRASS.defaultBlockState());
		else if (Builder.hash(seed, x, y, z, 61) < 0.36)
			out.set(x, y, z, Blocks.FERN.defaultBlockState());
	}

	/**
	 * Cuts back terrain above the slope from the lot with everything that grows on it, or fills a shallow hollow
	 * below it. Only what the generator made is cut, so the track builder's tunnels and walls stay; its track beds are
	 * never filled over.
	 */
	private void blend(LotShape lot, int x, int z, StationStyle st) {
		int y = lot.y();
		int high = lot.highest(x, z);
		int top = out.level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
		orphans(lot, x, z, top);
		int ground = top - 1;
		while (ground > out.minY && (!ChunkWriter.isGround(out.get(x, ground, z)) || isGrown(out.get(x, ground, z))))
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
				out.set(x, high, z, supported(x, high, z, st.ground().surface(), st));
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

	/** The surface block for a position, or the lot's fill where the surface would fall for want of ground below. */
	private BlockState supported(int x, int y, int z, BlockState surface, StationStyle st) {
		return surface.getBlock() instanceof Fallable && !ChunkWriter.isGround(out.get(x, y - 1, z)) ? st.ground().fill()
			: surface;
	}

	/**
	 * Takes away the leaves over the column that hung on a tree inside the lot, whose trunk levelling removes: a leaf
	 * knows how far its nearest log is, and these are no nearer to a log than to the lot, with no log left in reach
	 * in this chunk. A tree standing close outside the lot in the next chunk loses the leaves on its lot side too.
	 */
	private void orphans(LotShape lot, int x, int z, int top) {
		int toLot = Math.max(0, Math.max(lot.x0() - x, x - lot.x1())) + Math.max(0, Math.max(lot.z0() - z, z - lot.z1()));
		if (toLot >= LeavesBlock.DECAY_DISTANCE)
			return;
		for (int yy = lot.y(); yy < top; yy++) {
			BlockState state = out.get(x, yy, z);
			if (state.getBlock() instanceof LeavesBlock && !state.getValue(LeavesBlock.PERSISTENT) && state.getValue(
				LeavesBlock.DISTANCE) >= toLot && !logWithin(lot, x, yy, z, state.getValue(LeavesBlock.DISTANCE)))
				out.set(x, yy, z, AIR);
		}
	}

	/**
	 * Takes away the vines over the column that hung on leaves the levelling took away, from the top down, so that a
	 * vine hanging from a vine that goes goes too. One held by a block in the next chunk stays.
	 */
	private void dropLooseVines(LotShape lot, int x, int z) {
		int top = out.level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
		for (int yy = top - 1; yy >= lot.y(); yy--) {
			BlockState state = out.get(x, yy, z);
			if (state.is(Blocks.VINE) && !held(x, yy, z, state))
				out.set(x, yy, z, AIR);
		}
	}

	private boolean held(int x, int y, int z, BlockState vine) {
		BlockState above = out.get(x, y + 1, z);
		if (above.is(Blocks.VINE) || vine.getValue(VineBlock.UP) && !above.isAir())
			return true;
		for (Direction side : Direction.Plane.HORIZONTAL) {
			if (!vine.getValue(VineBlock.getPropertyForFace(side)))
				continue;
			int nx = x + side.getStepX(), nz = z + side.getStepZ();
			if (!out.contains(nx, nz))
				return true;
			BlockState beside = out.get(nx, y, nz);
			if (!beside.isAir() && !beside.is(Blocks.VINE))
				return true;
		}
		return false;
	}

	/** Whether a log stands within {@code reach} steps of the position in this chunk, outside the lot. */
	private boolean logWithin(LotShape lot, int x, int y, int z, int reach) {
		for (int dx = -reach; dx <= reach; dx++)
			for (int dz = Math.abs(dx) - reach; dz <= reach - Math.abs(dx); dz++) {
				if (!out.contains(x + dx, z + dz) || lot.distance(x + dx, z + dz) == 0)
					continue;
				int up = reach - Math.abs(dx) - Math.abs(dz);
				for (int dy = -up; dy <= up; dy++)
					if (out.get(x + dx, y + dy, z + dz).is(BlockTags.LOGS))
						return true;
			}
		return false;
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
			if (!out.get(x, yy, z).getFluidState().isEmpty() && !inGauge(x, yy, z))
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
			|| isGrown(state) || !state.getFluidState().isEmpty();
	}

	/**
	 * What the generator grew on the terrain: trees, huge mushrooms, and plants whether something can be placed into
	 * them or not, such as flowers, mushrooms, saplings, cane, cactus, bamboo, berry bushes, pumpkins and melons.
	 */
	static boolean isGrown(BlockState state) {
		Block block = state.getBlock();
		return ChunkWriter.isVegetation(state) || block instanceof BushBlock || block instanceof SugarCaneBlock
			|| block instanceof CactusBlock || block instanceof BambooStalkBlock || block instanceof BambooSaplingBlock
			|| block instanceof HugeMushroomBlock || block instanceof MangroveRootsBlock || block instanceof CocoaBlock
			|| block instanceof GrowingPlantBlock || state.is(Blocks.PUMPKIN) || state.is(Blocks.MELON)
			|| state.is(Blocks.MOSS_CARPET) || state.is(Blocks.BEE_NEST);
	}
}
