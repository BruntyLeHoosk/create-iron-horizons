package cz.brunty.railgen.debug;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.simibubi.create.AllBlocks;

import cz.brunty.railgen.plan.Earthworks;
import cz.brunty.railgen.plan.Layout;
import cz.brunty.railgen.world.PathModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.WallSide;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;

/**
 * Measures how the works of one generated path sit in the terrain, so that the self test can say in numbers what a
 * player would see: hills left hanging over the track, raw faces beside it, steps in an embankment, treetops left
 * without a trunk, girders standing dry in water, and railings that do not join.
 */
final class EarthworkMetrics {

	/** Columns this far from the centre line are looked at; wider than the earthworks, for the trees beside them. */
	private static final double REACH = 12;
	private static final double GAUGE = 2.5;
	private static final double CESS = 3.5;
	/** The first columns of a slope lie between the cess and here. */
	private static final double BESIDE = 4.5;
	/** The railing of a bridge stands in the slice of columns just beyond a wall post's width outside the gauge. */
	private static final double RAILING = GAUGE + 1.25 * Math.sqrt(2);
	private static final int CLEARANCE = 5;
	/** A natural face this tall right beside the gauge counts as raw. */
	private static final int FACE = 3;

	enum Mode { GROUND, BRIDGE, TUNNEL }

	private final ServerLevel level;
	private final PathModel model;
	private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();

	/** Blocks of track on the ground, on bridges and in tunnels, as planned. */
	final int[] length = new int[Mode.values().length];
	int open;
	int roofed;
	int built;
	int beside;
	int faces;
	int shoulders;
	int staleLeaves;
	int wakingLeaves;
	int dryGirders;
	int loosePosts;
	int lonePosts;
	String firstRoof;
	String firstFace;
	String firstLoosePost;
	String firstDryGirder;

	private EarthworkMetrics(ServerLevel level, PathModel model) {
		this.level = level;
		this.model = model;
	}

	static EarthworkMetrics of(ServerLevel level, Layout layout) {
		EarthworkMetrics metrics = new EarthworkMetrics(level, PathModel.of(layout));
		metrics.alongTheLine();
		metrics.columns();
		return metrics;
	}

	/** How the track is carried at a point of the centre line, by the rules the builder follows. */
	static Mode mode(double[] sample) {
		int y = trackY(sample);
		if (Double.isNaN(sample[6]))
			return Mode.GROUND;
		if (Earthworks.tunnel(y, sample[6]))
			return Mode.TUNNEL;
		return Earthworks.bridge(y, sample[6], (int) sample[7]) ? Mode.BRIDGE : Mode.GROUND;
	}

	static int trackY(double[] sample) {
		return (int) Math.floor(sample[1] + 1e-4);
	}

	/** One line for the log. */
	String summary() {
		return String.format(Locale.ROOT, "track %d on the ground, %d on bridges, %d in tunnels; natural roof over %d of "
			+ "%d open gauge columns (%.1f%%), %d gauge columns under a built roof; natural face of %d or more on %d of %d "
			+ "columns beside the cess (%.1f%%), shoulder steps on %d; stale leaves %d, and %d more waiting for their "
			+ "update; dry girders in water %d; railing posts %d unjoined, %d alone",
			length[Mode.GROUND.ordinal()], length[Mode.BRIDGE.ordinal()], length[Mode.TUNNEL.ordinal()], roofed, open,
			percent(roofed, open), built, FACE, faces, beside, percent(faces, beside), shoulders, staleLeaves,
			wakingLeaves, dryGirders, loosePosts, lonePosts);
	}

	/** What must not occur at all on a line built by the present generator. */
	void problems(String name, List<String> problems) {
		if (roofed > 0)
			problems.add(name + ": " + roofed + " columns of the open gauge under a natural roof, first at " + firstRoof);
		if (faces > 0)
			problems.add(name + ": " + faces + " natural faces of " + FACE + " or more beside the cess, first at "
				+ firstFace);
		if (dryGirders > 0)
			problems.add(name + ": " + dryGirders + " girders stand dry in water, first at " + firstDryGirder);
		if (loosePosts > 0)
			problems.add(name + ": " + loosePosts + " railing posts do not join the railing beside them, first at "
				+ firstLoosePost);
	}

	private static double percent(int part, int whole) {
		return whole == 0 ? 0 : 100.0 * part / whole;
	}

	private void alongTheLine() {
		int last = Integer.MIN_VALUE;
		for (int i = 0; i < model.sampleCount(); i++) {
			double[] s = model.sample(i);
			if ((int) Math.floor(s[3]) == last)
				continue;
			last = (int) Math.floor(s[3]);
			length[mode(s).ordinal()]++;
		}
	}

	// ---- every column near the line ---------------------------------------------------------------------------------

	private record Nearest(double squared, double[] sample) {}

	private void columns() {
		Map<Long, Nearest> nearest = new HashMap<>();
		int reach = (int) Math.ceil(REACH);
		for (int i = 0; i < model.sampleCount(); i++) {
			double[] s = model.sample(i);
			int bx = (int) Math.floor(s[0]);
			int bz = (int) Math.floor(s[2]);
			for (int x = bx - reach; x <= bx + reach; x++)
				for (int z = bz - reach; z <= bz + reach; z++) {
					double dx = x + 0.5 - s[0];
					double dz = z + 0.5 - s[2];
					double squared = dx * dx + dz * dz;
					if (squared > REACH * REACH)
						continue;
					long key = ChunkPos.asLong(x, z);
					Nearest known = nearest.get(key);
					if (known == null || squared < known.squared())
						nearest.put(key, new Nearest(squared, s));
				}
		}
		for (Map.Entry<Long, Nearest> e : nearest.entrySet()) {
			int x = ChunkPos.getX(e.getKey());
			int z = ChunkPos.getZ(e.getKey());
			if (!loaded(x, z))
				continue;
			double[] s = e.getValue().sample();
			double d = Math.sqrt(e.getValue().squared());
			int y = trackY(s);
			Mode mode = mode(s);
			if (d <= GAUGE) {
				if (mode != Mode.TUNNEL)
					roof(x, y, z);
				if (mode == Mode.BRIDGE)
					girders(x, y, z);
			} else if (mode == Mode.GROUND && d > CESS && d <= BESIDE)
				slope(x, y - 1, z);
			else if (mode == Mode.BRIDGE && d <= RAILING)
				post(x, y, z);
			leaves(x, y, z);
		}
	}

	/**
	 * Counts open columns of the gauge over which ground hangs that the generator did not line; a column under a
	 * roof the generator built, a gallery or the bracing of a truss, is not open.
	 */
	private void roof(int x, int y, int z) {
		int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
		for (int yy = y + CLEARANCE + 1; yy < top; yy++) {
			BlockState state = level.getBlockState(at.set(x, yy, z));
			if (!solid(state))
				continue;
			if (!natural(state)) {
				built++;
				return;
			}
			roofed++;
			if (firstRoof == null)
				firstRoof = x + " " + yy + " " + z;
			break;
		}
		open++;
	}

	/**
	 * Looks at a column where the slope begins: a face is natural ground standing {@link #FACE} blocks or more
	 * straight up from the formation, a shoulder step is a drop of more than a block below the slope of an embankment.
	 */
	private void slope(int x, int formation, int z) {
		beside++;
		boolean face = true;
		for (int yy = formation + 1; face && yy <= formation + FACE; yy++) {
			BlockState state = level.getBlockState(at.set(x, yy, z));
			face = solid(state) && natural(state);
		}
		if (face) {
			faces++;
			if (firstFace == null)
				firstFace = x + " " + (formation + 1) + " " + z;
		}
		for (int yy = formation; yy >= formation - 3; yy--)
			if (solid(level.getBlockState(at.set(x, yy, z))))
				return;
		shoulders++;
	}

	private void girders(int x, int y, int z) {
		for (int yy = y - 3; yy > level.getMinBuildHeight(); yy--) {
			BlockState state = level.getBlockState(at.set(x, yy, z));
			if (!state.is(AllBlocks.METAL_GIRDER.get()))
				return;
			if (state.getValue(BlockStateProperties.WATERLOGGED))
				continue;
			for (Direction side : Direction.Plane.HORIZONTAL)
				if (level.getFluidState(at.set(x, yy, z).move(side)).isSourceOfType(Fluids.WATER)) {
					dryGirders++;
					if (firstDryGirder == null)
						firstDryGirder = x + " " + yy + " " + z;
					break;
				}
		}
	}

	/**
	 * A railing block joined to nothing: unjoined if another block of the same railing touches it, even only at a
	 * corner, and they still did not join; alone otherwise, as where a railing steps up or meets one of another kind.
	 */
	private void post(int x, int y, int z) {
		BlockState state = level.getBlockState(at.set(x, y, z));
		if (!railing(state) || joined(state))
			return;
		for (int dx = -1; dx <= 1; dx++)
			for (int dz = -1; dz <= 1; dz++)
				if ((dx != 0 || dz != 0) && level.getBlockState(at.set(x + dx, y, z + dz)).is(state.getBlock())) {
					loosePosts++;
					if (firstLoosePost == null)
						firstLoosePost = x + " " + y + " " + z;
					return;
				}
		lonePosts++;
	}

	private static boolean railing(BlockState state) {
		return state.is(BlockTags.WALLS) || state.is(BlockTags.FENCES) || state.hasProperty(BlockStateProperties.NORTH)
			&& state.hasProperty(BlockStateProperties.WATERLOGGED) && !state.is(BlockTags.LEAVES);
	}

	private static boolean joined(BlockState state) {
		if (state.hasProperty(BlockStateProperties.NORTH_WALL))
			return state.getValue(BlockStateProperties.NORTH_WALL) != WallSide.NONE
				|| state.getValue(BlockStateProperties.EAST_WALL) != WallSide.NONE
				|| state.getValue(BlockStateProperties.SOUTH_WALL) != WallSide.NONE
				|| state.getValue(BlockStateProperties.WEST_WALL) != WallSide.NONE;
		return state.getValue(BlockStateProperties.NORTH) || state.getValue(BlockStateProperties.EAST)
			|| state.getValue(BlockStateProperties.SOUTH) || state.getValue(BlockStateProperties.WEST);
	}

	/**
	 * Counts leaves whose distance to a trunk is stale: they say a log is near, yet no neighbour is a log or a leaf
	 * one step nearer to one. Unless an update is pending for them, such leaves never decay; those waiting for one,
	 * in chunks whose scheduled ticks have not run yet, are counted apart.
	 */
	private void leaves(int x, int y, int z) {
		int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
		for (int yy = Math.max(level.getMinBuildHeight(), y - 16); yy < top; yy++) {
			BlockState state = level.getBlockState(at.set(x, yy, z));
			if (!(state.getBlock() instanceof LeavesBlock) || state.getValue(LeavesBlock.PERSISTENT))
				continue;
			int distance = state.getValue(LeavesBlock.DISTANCE);
			if (distance >= LeavesBlock.DECAY_DISTANCE)
				continue;
			boolean held = false;
			for (Direction side : Direction.values()) {
				BlockState beside = level.getBlockState(at.set(x, yy, z).move(side));
				if (beside.is(BlockTags.LOGS) ? distance == 1
					: beside.getBlock() instanceof LeavesBlock && beside.getValue(LeavesBlock.DISTANCE) == distance - 1) {
					held = true;
					break;
				}
			}
			if (held)
				continue;
			if (level.getBlockTicks().hasScheduledTick(at.set(x, yy, z), state.getBlock()))
				wakingLeaves++;
			else
				staleLeaves++;
		}
	}

	// ---- reading the world ------------------------------------------------------------------------------------------

	private boolean loaded(int x, int z) {
		LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
		return chunk != null;
	}

	private static boolean solid(BlockState state) {
		return state.blocksMotion() && !state.is(BlockTags.LEAVES) && !state.is(BlockTags.LOGS);
	}

	/** Terrain the generator found, as opposed to anything it or another feature built. */
	static boolean natural(BlockState state) {
		return state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(BlockTags.BASE_STONE_OVERWORLD)
			|| state.is(BlockTags.TERRACOTTA) || state.is(BlockTags.ICE) || state.is(BlockTags.SNOW)
			|| state.is(Blocks.GRAVEL) || state.is(Blocks.CLAY) || state.is(Blocks.SANDSTONE)
			|| state.is(Blocks.RED_SANDSTONE) || state.is(Blocks.CALCITE) || state.is(BlockTags.COAL_ORES)
			|| state.is(BlockTags.IRON_ORES) || state.is(BlockTags.COPPER_ORES);
	}
}
