package cz.brunty.railgen.world;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.simibubi.create.AllBlockEntityTypes;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.decoration.girder.GirderBlock;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;

import cz.brunty.railgen.plan.Earthworks;
import cz.brunty.railgen.runtime.RailChunkData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Builds the track of several paths inside one chunk and the works around it, decided column by column from the
 * distance to the nearest centre line and from the original terrain of that column:
 * <ul>
 * <li>over ground, a ballast bed with an embankment down to nearby ground, or a cutting open to the sky;</li>
 * <li>over deeper gaps and water, a bridge of the path's style: a steel trestle of Create girders, a masonry viaduct
 * with arches, or a timber trestle;</li>
 * <li>under rock, a wider, vaulted tunnel lined with the path's masonry, lit on some paths;</li>
 * <li>everywhere, the loading gauge cleared, with water and falling blocks next to it sealed off.</li>
 * </ul>
 */
final class TrackBuilder {

	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");

	/** Air kept above the bottom of the track outside tunnels: room for Create trains. */
	static final int CLEARANCE = 5;
	static final int TUNNEL_CLEARANCE = 6;
	static final double CORE = 1.5;
	static final double GAUGE = 2.5;
	static final double SIDE = 3.5;
	static final double TUNNEL_WALL = 4.5;
	/** Deeper gaps under the track are bridged instead of filled. */
	static final int EMBANKMENT_MAX = Earthworks.EMBANKMENT_MAX;
	/** Deepest fill under an embankment where a cave or ravine opens below it. */
	static final int MAX_FILL = 8;
	/** Ground standing higher than this above the ballast is not opened to the sky: the line runs in a lined gallery. */
	static final int MAX_CUT = 14;
	static final int MAX_PIER_DEPTH = 96;
	static final int LIGHT_SPACING = 10;
	static final int RIGHT_OF_WAY_HEIGHT = 16;

	enum BridgeStyle { STEEL, TRUSS, STONE, ARCH, TIMBER }

	private static final BlockState AIR = Blocks.AIR.defaultBlockState();
	private static final BlockState BALLAST = Blocks.GRAVEL.defaultBlockState();
	private static final BlockState FILL = Blocks.COBBLESTONE.defaultBlockState();
	private static final BlockState SLOPE = Blocks.COARSE_DIRT.defaultBlockState();

	private final ChunkWriter out;
	private final List<PathModel> paths;
	private final double[] dist = new double[256];
	private final int[] trackY = new int[256];
	private final double[] arc = new double[256];
	private final double[] tangentX = new double[256];
	private final double[] tangentZ = new double[256];
	private final int[] style = new int[256];
	private final boolean[] tunnel = new boolean[256];
	private final boolean[] bridge = new boolean[256];
	private final int[] ground = new int[256];
	private final double[] plannedSurface = new double[256];
	private final int[] plannedWater = new int[256];

	TrackBuilder(ChunkWriter out, List<PathModel> paths) {
		this.out = out;
		this.paths = paths;
	}

	/**
	 * Where Create should build its track graph from (one block per piece of track in this chunk), the cleared
	 * columns of the gauge, and every track block placed, as {@link RailChunkData#track} keeps it.
	 */
	record Graph(List<BlockPos> starts, List<Integer> gauge, List<CompoundTag> track) {}

	Graph build() {
		measure();
		clearRightOfWay();
		readTerrain();
		List<Integer> gauge = new ArrayList<>();
		for (int i = 0; i < 256; i++) {
			if (dist[i] > TUNNEL_WALL)
				continue;
			if (tunnel[i])
				tunnelColumn(i, gauge);
			else if (bridge[i])
				bridgeColumn(i, gauge);
			else
				groundColumn(i, gauge);
		}
		portals();
		List<CompoundTag> track = new ArrayList<>();
		return new Graph(placeTrack(track), gauge, track);
	}

	private int baseX() {
		return out.chunk.getMinBlockX();
	}

	private int baseZ() {
		return out.chunk.getMinBlockZ();
	}

	private int x(int i) {
		return baseX() + (i & 15);
	}

	private int z(int i) {
		return baseZ() + (i >> 4);
	}

	/** For every column: distance to the nearest centre line, and the track height and direction there. */
	private void measure() {
		Arrays.fill(dist, Double.MAX_VALUE);
		for (PathModel path : paths)
			for (int index : path.samplesNear(out.chunk)) {
				double[] s = path.sample(index);
				int x0 = Math.max(baseX(), (int) Math.floor(s[0] - TUNNEL_WALL));
				int x1 = Math.min(baseX() + 15, (int) Math.floor(s[0] + TUNNEL_WALL));
				int z0 = Math.max(baseZ(), (int) Math.floor(s[2] - TUNNEL_WALL));
				int z1 = Math.min(baseZ() + 15, (int) Math.floor(s[2] + TUNNEL_WALL));
				for (int x = x0; x <= x1; x++)
					for (int z = z0; z <= z1; z++) {
						double d = Math.hypot(x + 0.5 - s[0], z + 0.5 - s[2]);
						int i = (x - baseX()) | ((z - baseZ()) << 4);
						if (d > TUNNEL_WALL || d >= dist[i])
							continue;
						dist[i] = d;
						trackY[i] = (int) Math.floor(s[1] + 1e-4);
						arc[i] = s[3];
						tangentX[i] = s[4];
						tangentZ[i] = s[5];
						plannedSurface[i] = s[6];
						plannedWater[i] = (int) s[7];
						style[i] = path.style();
					}
			}
	}

	/** Trees growing over the line are felled; their crowns outside the cleared strip decay by themselves. */
	private void clearRightOfWay() {
		for (int i = 0; i < 256; i++) {
			if (dist[i] > TUNNEL_WALL)
				continue;
			int x = x(i);
			int z = z(i);
			for (int yy = trackY[i] - 1; yy <= trackY[i] + RIGHT_OF_WAY_HEIGHT; yy++)
				if (ChunkWriter.isVegetation(out.get(x, yy, z)))
					out.set(x, yy, z, AIR);
		}
	}

	/** Reads the untouched terrain: rock above the gauge makes a tunnel, a deep gap below makes a bridge. */
	private void readTerrain() {
		for (int i = 0; i < 256; i++) {
			if (dist[i] > TUNNEL_WALL)
				continue;
			int x = x(i);
			int z = z(i);
			int y = trackY[i];
			ground[i] = Integer.MIN_VALUE;
			for (int yy = y - 2; yy >= Math.max(out.minY, y - 2 - MAX_PIER_DEPTH); yy--)
				if (ChunkWriter.isGround(out.get(x, yy, z))) {
					ground[i] = yy;
					break;
				}
			if (!Double.isNaN(plannedSurface[i])) {
				// decided from the planned terrain of the centre line, so every column of a cross-section agrees
				// and each chunk decides the same as its neighbours
				tunnel[i] = Earthworks.tunnel(y, plannedSurface[i]);
				bridge[i] = Earthworks.bridge(y, plannedSurface[i], plannedWater[i]);
				continue;
			}
			int roof = y + TUNNEL_CLEARANCE + 1;
			tunnel[i] = solid(out.get(x, roof, z)) && solid(out.get(x, roof + 1, z));
			bridge[i] = ground[i] < y - 2 - EMBANKMENT_MAX;
		}
	}

	private static boolean solid(BlockState state) {
		return ChunkWriter.isGround(state) || ChunkWriter.isUnstable(state) && state.getFluidState().isEmpty();
	}

	// ---- open ground ------------------------------------------------------------------------------------------------

	/**
	 * Ballast on an embankment or in a cutting. The cutting is open to the sky over the ballast and the strip beside
	 * it, and water and lava in its faces are walled off.
	 */
	private void groundColumn(int i, List<Integer> gauge) {
		int x = x(i);
		int z = z(i);
		int y = trackY[i];
		double d = dist[i];
		int top = Math.max(y + CLEARANCE, out.level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1);
		if (d > SIDE) {
			for (int yy = y - 1; yy <= top; yy++)
				if (!out.get(x, yy, z).getFluidState().isEmpty())
					out.set(x, yy, z, masonry(i).block());
			return;
		}
		if (groundAbove(x, y - 1, z, top) > MAX_CUT) {
			tunnelColumn(i, gauge);
			return;
		}
		if (d <= GAUGE) {
			for (int yy = Math.max(ground[i] + 1, y - 2 - MAX_FILL); yy <= y - 2; yy++)
				out.set(x, yy, z, FILL);
			out.set(x, y - 1, z, BALLAST);
			clear(x, y, top, z);
			gauge.add(RailChunkData.gaugeColumn(x - baseX(), z - baseZ(), y, CLEARANCE));
			return;
		}
		// the shoulder of an embankment steps down one block
		for (int yy = Math.max(ground[i] + 1, y - 2 - MAX_FILL); yy <= y - 2; yy++)
			out.set(x, yy, z, yy == y - 2 ? SLOPE : FILL);
		seal(x, y - 1, z, masonry(i));
		clear(x, y, top, z);
	}

	/** How far the natural ground of a column stands above {@code level}, looking no higher than {@code top}. */
	private int groundAbove(int x, int level, int z, int top) {
		for (int yy = top; yy > level; yy--)
			if (ChunkWriter.isGround(out.get(x, yy, z)))
				return yy - level;
		return 0;
	}

	// ---- bridges ----------------------------------------------------------------------------------------------------

	/** One style per path, so a bridge never mixes styles; across the network all of them appear. */
	private BridgeStyle bridgeStyle(int i) {
		int roll = Math.floorMod(style[i], 20);
		return roll < 5 ? BridgeStyle.STEEL : roll < 10 ? BridgeStyle.TRUSS : roll < 13 ? BridgeStyle.STONE
			: roll < 17 ? BridgeStyle.ARCH : BridgeStyle.TIMBER;
	}

	private void bridgeColumn(int i, List<Integer> gauge) {
		int x = x(i);
		int z = z(i);
		int y = trackY[i];
		double d = dist[i];
		if (d > SIDE)
			return;
		if (d <= GAUGE) {
			clear(x, y, y + CLEARANCE, z);
			gauge.add(RailChunkData.gaugeColumn(x - baseX(), z - baseZ(), y, CLEARANCE));
		}
		switch (bridgeStyle(i)) {
		case STEEL -> steel(i, x, y, z, d);
		case TRUSS -> {
			if (axisAlong(i) == null)
				steel(i, x, y, z, d);
			else
				truss(i, x, y, z, d);
		}
		case STONE -> stone(i, x, y, z, d);
		case ARCH -> arch(i, x, y, z, d);
		case TIMBER -> timber(i, x, y, z, d);
		}
	}

	/**
	 * A through truss of Create girders: posts and a top chord along both sides, a mid rail of bars, and cross
	 * bracing over the track above the loading gauge; massive piers of casing carry it.
	 */
	private void truss(int i, int x, int y, int z, double d) {
		Direction.Axis along = axisAlong(i);
		boolean post = spanPosition(i, 4) < 1;
		out.set(x, y - 1, z, d <= CORE ? Palette.state("create:polished_cut_andesite", Blocks.POLISHED_ANDESITE)
			: Palette.state("create:polished_cut_andesite_slab", Blocks.SMOOTH_STONE_SLAB).setValue(SlabBlock.TYPE,
				SlabType.TOP));
		if (d > CORE && d <= GAUGE)
			out.setConnected(x, y - 2, z, girder(along));
		if (d > GAUGE) {
			for (int yy = y; yy <= y + CLEARANCE; yy++)
				if (post)
					out.setConnected(x, yy, z, girder(Direction.Axis.Y));
				else if (yy == y || yy == y + 3)
					out.setConnected(x, yy, z, Palette.state("create:andesite_bars", Blocks.IRON_BARS));
			out.setConnected(x, y + CLEARANCE + 1, z, girder(along));
		} else if (post)
			out.setConnected(x, y + CLEARANCE + 2, z, girder(across(along)));
		if (spanPosition(i, 24) < 2 && ground[i] != Integer.MIN_VALUE && d <= GAUGE)
			for (int yy = y - 3; yy > ground[i]; yy--)
				out.set(x, yy, z, casing());
	}

	/** A masonry viaduct of tall piers and round arches between them, with parapets. */
	private void arch(int i, int x, int y, int z, double d) {
		Palette.Masonry m = masonry(i);
		out.set(x, y - 1, z, m.block());
		if (d > GAUGE)
			out.setConnected(x, y, z, m.wall());
		if (ground[i] == Integer.MIN_VALUE)
			return;
		int spacing = 24;
		int pier = 3;
		double t = spanPosition(i, spacing);
		int bottom;
		if (t < pier)
			bottom = ground[i] + 1;
		else {
			double radius = (spacing - pier) / 2.0;
			double c = t - pier - radius;
			bottom = y - 3 - (int) Math.round(radius - Math.sqrt(Math.max(0, radius * radius - c * c)));
		}
		for (int yy = y - 2; yy >= Math.max(bottom, ground[i] + 1); yy--)
			out.set(x, yy, z, m.block());
	}

	/** A deck on Create girders with railings of andesite bars, carried by girder towers. */
	private void steel(int i, int x, int y, int z, double d) {
		boolean pier = spanPosition(i, 16) < 1;
		if (d <= CORE)
			out.set(x, y - 1, z, Palette.state("create:polished_cut_andesite", Blocks.POLISHED_ANDESITE));
		else
			out.set(x, y - 1, z, Palette.state("create:polished_cut_andesite_slab", Blocks.SMOOTH_STONE_SLAB)
				.setValue(SlabBlock.TYPE, SlabType.TOP));
		if (d > GAUGE)
			out.setConnected(x, y, z, Palette.state("create:andesite_bars", Blocks.IRON_BARS));
		Direction.Axis along = axisAlong(i);
		if (d > CORE && d <= GAUGE)
			out.setConnected(x, y - 2, z, along == null ? casing() : girder(along));
		if (!pier || ground[i] == Integer.MIN_VALUE)
			return;
		if (d > CORE && d <= GAUGE) {
			for (int yy = y - 3; yy > ground[i]; yy--)
				out.setConnected(x, yy, z, girder(Direction.Axis.Y));
			out.set(x, ground[i] + 1, z, casing());
		} else if (d <= CORE)
			out.setConnected(x, y - 2, z, along == null ? casing() : girder(across(along)));
	}

	/** A masonry viaduct: parapets at the edges, piers with arches between them. */
	private void stone(int i, int x, int y, int z, double d) {
		Palette.Masonry m = masonry(i);
		out.set(x, y - 1, z, m.block());
		if (d > GAUGE)
			out.setConnected(x, y, z, m.wall());
		if (ground[i] == Integer.MIN_VALUE)
			return;
		int spacing = 14;
		double t = spanPosition(i, spacing);
		int bottom;
		if (t < 2)
			bottom = ground[i] + 1;
		else {
			double u = (t - 2) / (spacing - 2);
			bottom = y - 2 - (int) Math.round(4 * (1 - Math.sin(Math.PI * u)));
		}
		for (int yy = y - 2; yy >= Math.max(bottom, ground[i] + 1); yy--)
			out.set(x, yy, z, m.block());
	}

	/** A timber trestle: plank deck, fence railings, log bents. */
	private void timber(int i, int x, int y, int z, double d) {
		out.set(x, y - 1, z, d <= GAUGE ? Blocks.SPRUCE_PLANKS.defaultBlockState()
			: Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState());
		if (d > GAUGE)
			out.setConnected(x, y, z, Blocks.SPRUCE_FENCE.defaultBlockState());
		boolean bent = spanPosition(i, 8) < 1;
		if (!bent || ground[i] == Integer.MIN_VALUE)
			return;
		if (d > CORE) {
			for (int yy = y - 2; yy > ground[i]; yy--)
				out.set(x, yy, z, Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState()
					.setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y));
		} else
			out.set(x, y - 2, z, Blocks.SPRUCE_PLANKS.defaultBlockState());
	}

	// ---- tunnels ----------------------------------------------------------------------------------------------------

	/** A vault seven blocks wide, lined with the path's masonry; lanterns hang from it on some paths. */
	private void tunnelColumn(int i, List<Integer> gauge) {
		int x = x(i);
		int z = z(i);
		int y = trackY[i];
		double d = dist[i];
		Palette.Masonry m = masonry(i);
		if (d > SIDE) {
			for (int yy = y - 1; yy <= y + TUNNEL_CLEARANCE - 1; yy++)
				out.set(x, yy, z, m.block());
			return;
		}
		int top = d <= GAUGE ? y + TUNNEL_CLEARANCE : y + TUNNEL_CLEARANCE - 1;
		out.set(x, y - 1, z, d <= CORE && ground[i] == y - 2 ? BALLAST : m.block());
		clear(x, y, top, z);
		out.set(x, top + 1, z, m.block());
		if (d <= GAUGE)
			gauge.add(RailChunkData.gaugeColumn(x - baseX(), z - baseZ(), y, top - y));
		boolean lit = Math.floorMod(style[i] >> 8, 10) < 5;
		if (lit && d > GAUGE && spanPosition(i, LIGHT_SPACING) < 1)
			out.set(x, top, z, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
	}

	/**
	 * Frames each tunnel mouth: open columns beside a tunnel column get masonry piers at the sides and a lintel over
	 * the gauge, level with the tunnel's crown.
	 */
	private void portals() {
		for (int i = 0; i < 256; i++) {
			if (dist[i] > TUNNEL_WALL || tunnel[i] || !besideTunnel(i))
				continue;
			int x = x(i);
			int z = z(i);
			int y = trackY[i];
			BlockState stone = masonry(i).block();
			if (dist[i] > GAUGE)
				for (int yy = y - 1; yy <= y + TUNNEL_CLEARANCE + 2; yy++)
					out.set(x, yy, z, stone);
			else
				for (int yy = y + TUNNEL_CLEARANCE + 1; yy <= y + TUNNEL_CLEARANCE + 2; yy++)
					out.set(x, yy, z, stone);
		}
	}

	private boolean besideTunnel(int i) {
		int lx = i & 15;
		int lz = i >> 4;
		int[][] steps = { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } };
		for (int[] step : steps) {
			int nx = lx + step[0];
			int nz = lz + step[1];
			if (nx < 0 || nx > 15 || nz < 0 || nz > 15)
				continue;
			int j = nx | (nz << 4);
			if (dist[j] <= TUNNEL_WALL && tunnel[j] && Math.abs(trackY[j] - trackY[i]) <= 1)
				return true;
		}
		return false;
	}

	// ---- helpers ----------------------------------------------------------------------------------------------------

	private Palette.Masonry masonry(int i) {
		return Palette.masonry(style[i] >> 4);
	}

	private void clear(int x, int y0, int y1, int z) {
		for (int yy = y0; yy <= y1; yy++)
			if (!out.get(x, yy, z).isAir())
				out.set(x, yy, z, AIR);
	}

	/** Water, lava and falling blocks next to an opening are replaced by masonry. */
	private void seal(int x, int y, int z, Palette.Masonry m) {
		if (ChunkWriter.isUnstable(out.get(x, y, z)))
			out.set(x, y, z, m.block());
	}

	/** Position within the repeating span of a bridge, in blocks of track from the last pier. */
	private double spanPosition(int i, int spacing) {
		return Math.floorMod((int) Math.floor(arc[i]), spacing) + (arc[i] - Math.floor(arc[i]));
	}

	/** The horizontal axis the track runs along here, or null on diagonals and curves. */
	private Direction.Axis axisAlong(int i) {
		if (Math.abs(tangentX[i]) > 0.98)
			return Direction.Axis.X;
		if (Math.abs(tangentZ[i]) > 0.98)
			return Direction.Axis.Z;
		return null;
	}

	private static Direction.Axis across(Direction.Axis axis) {
		return axis == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
	}

	private static BlockState girder(Direction.Axis axis) {
		BlockState state = AllBlocks.METAL_GIRDER.getDefaultState().setValue(GirderBlock.AXIS, axis)
			.setValue(BlockStateProperties.WATERLOGGED, false);
		return switch (axis) {
		case X -> state.setValue(GirderBlock.X, true);
		case Z -> state.setValue(GirderBlock.Z, true);
		case Y -> state.setValue(GirderBlock.TOP, true).setValue(GirderBlock.BOTTOM, true);
		};
	}

	private static BlockState casing() {
		return AllBlocks.ANDESITE_CASING.getDefaultState();
	}

	/** Places the track of this chunk, adds each block placed to {@code placed}, and returns the graph starts. */
	private List<BlockPos> placeTrack(List<CompoundTag> placed) {
		Map<BlockPos, TrackShape> shapes = new LinkedHashMap<>();
		Map<BlockPos, List<BezierConnection>> connections = new LinkedHashMap<>();
		Map<BlockPos, Double> tilts = new LinkedHashMap<>();
		List<BlockPos> starts = new ArrayList<>();
		for (PathModel path : paths) {
			int previous = Integer.MIN_VALUE;
			for (int index : path.blocksIn(out.chunk)) {
				PathModel.TrackBlock block = path.blocks().get(index);
				TrackShape known = shapes.putIfAbsent(block.pos(), block.shape());
				if (known != null && known != block.shape())
					LOGGER.error("Two paths want different track at {}: {} and {}", block.pos(), known, block.shape());
				connections.computeIfAbsent(block.pos(), p -> new ArrayList<>()).addAll(block.connections());
				if (block.tilt() != null)
					tilts.put(block.pos(), block.tilt());
				if (index != previous + 1)
					starts.add(block.pos());
				previous = index;
			}
		}

		BlockState base = AllBlocks.TRACK.getDefaultState().setValue(BlockStateProperties.WATERLOGGED, false);
		String trackType = BlockEntityType.getKey(AllBlockEntityTypes.TRACK.get()).toString();
		for (Map.Entry<BlockPos, TrackShape> e : shapes.entrySet()) {
			BlockPos pos = e.getKey();
			List<BezierConnection> owned = connections.get(pos);
			BlockState state = base.setValue(TrackBlock.SHAPE, e.getValue()).setValue(TrackBlock.HAS_BE, !owned.isEmpty());
			out.set(pos.getX(), pos.getY(), pos.getZ(), state);
			out.markTrackPlaced();
			CompoundTag record = new CompoundTag();
			record.putLong("pos", pos.asLong());
			record.put("state", NbtUtils.writeBlockState(state));
			placed.add(record);
			if (owned.isEmpty()) {
				out.clearBlockEntity(pos);
				continue;
			}
			ListTag list = new ListTag();
			for (BezierConnection c : owned)
				list.add(c.write(pos));
			CompoundTag tag = new CompoundTag();
			tag.putString("id", trackType);
			tag.put("Connections", list);
			// a block in the middle of a slope lies tilted along it, as Create stores a slope a player smoothed
			Double tilt = tilts.get(pos);
			if (tilt != null)
				tag.putDouble("Smoothing", tilt);
			record.put("be", tag.copy());
			out.setBlockEntity(pos, tag);
		}
		return starts;
	}
}
