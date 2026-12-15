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
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;

import cz.brunty.railgen.plan.Earthworks;
import cz.brunty.railgen.runtime.RailChunkData;
import cz.brunty.railgen.world.LineMaterials.Stone;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;

/**
 * Builds the track of several paths inside one chunk and the works around it, decided column by column from the
 * distance to the nearest centre line and from the original terrain of that column:
 * <ul>
 * <li>over ground, a ballast bed with a cess beside it, on an embankment that slopes down to the ground or in a
 * cutting open to the sky whose sides slope up to it, by {@link Grading}; a cave or ravine under the bed is crossed
 * on a small masonry bridge;</li>
 * <li>over deeper gaps and water, a bridge of the path's style: a steel trestle of Create girders, a masonry viaduct
 * with arches, or a timber trestle;</li>
 * <li>under rock, a wider, vaulted tunnel lined with the path's masonry, lit on some paths;</li>
 * <li>everywhere, the loading gauge cleared, trees over the line felled, and water and lava the works would let
 * out walled off.</li>
 * </ul>
 * A column is built from the plan and its own blocks alone, so chunks come out the same in any order.
 */
final class TrackBuilder {

	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");

	/** Air kept above the bottom of the track outside tunnels: room for Create trains. */
	static final int CLEARANCE = 5;
	static final int TUNNEL_CLEARANCE = Grading.HEADROOM;
	static final double CORE = 1.5;
	static final double GAUGE = Grading.GAUGE;
	static final double SIDE = Grading.CESS;
	static final double TUNNEL_WALL = 4.5;
	/** Deeper gaps under the track are bridged instead of filled. */
	static final int EMBANKMENT_MAX = Earthworks.EMBANKMENT_MAX;
	static final int MAX_PIER_DEPTH = 96;
	static final int LIGHT_SPACING = 10;
	/** Half the width of a hanging lantern, which must hang clear of the gauge. */
	static final double LANTERN = 3 / 16.0;
	/** Piers of the small bridge that carries the bed over a cave or ravine stand this far apart. */
	static final int UNDERBRIDGE_SPAN = 8;
	/** A climbing track this far above its bed gets a slab under it; the slab then stays below the sleepers. */
	static final double SLAB_LIFT = 0.65;

	enum BridgeStyle { STEEL, TRUSS, STONE, ARCH, TIMBER }

	private static final int MARGIN = Grading.MARGIN;
	private static final int GRID = 16 + 2 * MARGIN;
	/** Steps from a column to the four beside it. */
	private static final int[] BESIDE = { -1, 1, -GRID, GRID };
	private static final int NONE = Integer.MIN_VALUE;
	private static final double FAR = Double.MAX_VALUE;
	private static final double CORRIDOR_SQUARED = Grading.CORRIDOR * Grading.CORRIDOR;
	/** Widest reach of a bridge deck with its railing, on a diagonal. */
	private static final double DECK = Grading.deckEdge(Math.sqrt(2));
	private static final BlockState AIR = LineMaterials.AIR;

	private final ChunkWriter out;
	private final List<PathModel> paths;
	private final int baseX;
	private final int baseZ;
	private final double[] dist = new double[GRID * GRID];
	private final double[][] point = new double[GRID * GRID][];
	/** For each path, the squared distance from every column to its nearest point, and that point. */
	private final double[][] pathDist;
	private final double[][][] pathPoint;
	private final int[] style = new int[GRID * GRID];
	private final int[] trackY = new int[GRID * GRID];
	private final double[] lift = new double[GRID * GRID];
	private final double[] arc = new double[GRID * GRID];
	private final double[] slice = new double[GRID * GRID];
	private final boolean[] tunnel = new boolean[GRID * GRID];
	private final boolean[] bridge = new boolean[GRID * GRID];
	private final int[] sky = new int[GRID * GRID];
	private final int[] top = new int[GRID * GRID];
	private final int[] ground = new int[GRID * GRID];
	private final int[] dam = new int[GRID * GRID];
	private final BlockState[] cover = new BlockState[GRID * GRID];
	private final boolean[] snow = new boolean[GRID * GRID];
	private final boolean[] lava = new boolean[GRID * GRID];
	private final LongArrayList felled = new LongArrayList();

	TrackBuilder(ChunkWriter out, List<PathModel> paths) {
		this.out = out;
		this.paths = paths;
		this.pathDist = new double[paths.size()][GRID * GRID];
		this.pathPoint = new double[paths.size()][GRID * GRID][];
		this.baseX = out.chunk.getMinBlockX();
		this.baseZ = out.chunk.getMinBlockZ();
	}

	/**
	 * Where Create should build its track graph from (one block per piece of track in this chunk), the cleared
	 * columns of the gauge, and every track block placed, as {@link RailChunkData#track} keeps it.
	 */
	record Graph(List<BlockPos> starts, List<Integer> gauge, List<CompoundTag> track) {

		static final Graph EMPTY = new Graph(List.of(), List.of(), List.of());
	}

	Graph build() {
		List<Integer> gauge = new ArrayList<>();
		boolean works = measure();
		if (works) {
			for (int lz = 0; lz < 16; lz++)
				for (int lx = 0; lx < 16; lx++)
					column(cell(lx, lz), gauge);
			reach(gauge);
			portals();
			wakeLeaves();
		}
		List<CompoundTag> track = new ArrayList<>();
		List<BlockPos> starts = placeTrack(track);
		if (works)
			rampSlabs();
		return new Graph(starts, gauge, track);
	}

	private static int cell(int localX, int localZ) {
		return (localZ + MARGIN) * GRID + localX + MARGIN;
	}

	private int x(int i) {
		return baseX + i % GRID - MARGIN;
	}

	private int z(int i) {
		return baseZ + i / GRID - MARGIN;
	}

	/**
	 * For every column of the chunk and of the ring around it: the distance to the nearest centre line, and the
	 * track there. Returns whether any column lies within reach of a line.
	 */
	private boolean measure() {
		Arrays.fill(dist, FAR);
		boolean any = false;
		for (int p = 0; p < paths.size(); p++) {
			PathModel path = paths.get(p);
			double[] own = pathDist[p];
			Arrays.fill(own, FAR);
			for (int index : path.samplesNear(out.chunk)) {
				double[] s = path.sample(index);
				int x0 = Math.max(baseX - MARGIN, (int) Math.floor(s[0] - Grading.CORRIDOR));
				int x1 = Math.min(baseX + 15 + MARGIN, (int) Math.floor(s[0] + Grading.CORRIDOR));
				int z0 = Math.max(baseZ - MARGIN, (int) Math.floor(s[2] - Grading.CORRIDOR));
				int z1 = Math.min(baseZ + 15 + MARGIN, (int) Math.floor(s[2] + Grading.CORRIDOR));
				for (int z = z0; z <= z1; z++) {
					double dz = z + 0.5 - s[2];
					for (int x = x0; x <= x1; x++) {
						double dx = x + 0.5 - s[0];
						double squared = dx * dx + dz * dz;
						int i = cell(x - baseX, z - baseZ);
						if (squared > CORRIDOR_SQUARED)
							continue;
						if (squared < own[i]) {
							own[i] = squared;
							pathPoint[p][i] = s;
						}
						if (squared >= dist[i])
							continue;
						dist[i] = squared;
						point[i] = s;
						style[i] = path.style();
						any = true;
					}
				}
			}
		}
		if (!any)
			return false;
		boolean unplanned = false;
		for (int i = 0; i < dist.length; i++) {
			if (dist[i] == FAR)
				continue;
			double[] s = point[i];
			dist[i] = Math.sqrt(dist[i]);
			trackY[i] = (int) Math.floor(s[1] + 1e-4);
			lift[i] = s[1] - trackY[i];
			arc[i] = Chainage.project(s[3], s[0], s[2], s[4], s[5], x(i) + 0.5, z(i) + 0.5);
			slice[i] = Chainage.slice(s[4], s[5]);
			if (Double.isNaN(s[6])) {
				unplanned = true;
				continue;
			}
			// decided from the planned terrain of the centre line, so every column of a cross-section agrees
			// and each chunk decides the same as its neighbours
			tunnel[i] = Earthworks.tunnel(trackY[i], s[6]);
			bridge[i] = Earthworks.bridge(trackY[i], s[6], (int) s[7]);
		}
		if (unplanned)
			readModes();
		return true;
	}

	/** Where a path carries no planned terrain, rock above the gauge makes a tunnel and a deep gap below a bridge. */
	private void readModes() {
		for (int lz = 0; lz < 16; lz++)
			for (int lx = 0; lx < 16; lx++) {
				int i = cell(lx, lz);
				if (dist[i] == FAR || !Double.isNaN(point[i][6]))
					continue;
				int x = x(i);
				int z = z(i);
				int y = trackY[i];
				int roof = y + TUNNEL_CLEARANCE + 1;
				tunnel[i] = solid(out.get(x, roof, z)) && solid(out.get(x, roof + 1, z));
				bridge[i] = !tunnel[i];
				for (int yy = y - 2; bridge[i] && yy >= y - 2 - EMBANKMENT_MAX; yy--)
					bridge[i] = !ChunkWriter.isGround(out.get(x, yy, z));
			}
	}

	private static boolean solid(BlockState state) {
		return ChunkWriter.isGround(state) || ChunkWriter.isUnstable(state) && state.getFluidState().isEmpty();
	}

	private void column(int i, List<Integer> gauge) {
		if (dist[i] == FAR || tunnel[i]) {
			if (tunnel[i] && dist[i] <= TUNNEL_WALL)
				tunnelColumn(i, gauge);
			// beside an opened column, what lies over a tunnel or beyond the earthworks must not pour into it
			if (sealLevel(i) != Integer.MAX_VALUE) {
				int x = x(i);
				int z = z(i);
				wallOff(i, x, z, out.top(Heightmap.Types.WORLD_SURFACE, x, z));
			}
			return;
		}
		survey(i);
		if (dist[i] > (bridge[i] || spanned(i) ? Grading.deckEdge(slice[i]) : SIDE))
			slope(i);
		else if (bridge[i])
			bridgeColumn(i, gauge);
		else
			groundColumn(i, gauge);
	}

	// ---- terrain ----------------------------------------------------------------------------------------------------

	/**
	 * Reads the untouched terrain of a column: its highest block, its natural top with the block there, snow lying
	 * on it, water and lava the works would let out, and under the track the ground that can carry a fill or a pier.
	 */
	private void survey(int i) {
		int x = x(i);
		int z = z(i);
		int y = trackY[i];
		sky[i] = out.top(Heightmap.Types.WORLD_SURFACE, x, z);
		snow[i] = out.get(x, sky[i], z).is(LineMaterials.SNOW.getBlock());
		top[i] = NONE;
		ground[i] = NONE;
		boolean carries = dist[i] <= DECK;
		int lowest;
		if (carries)
			lowest = y - 2 - MAX_PIER_DEPTH;
		else if (bridge[i])
			lowest = y + Grading.cutLevel(dist[i], false);
		else
			lowest = y - 1 + Grading.fillLevel(dist[i]) - Grading.MAX_FILL;
		int surface = out.top(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
		// the scan below starts on the floor of a pool, so lava is looked for at the surface too
		lava[i] = surface < y && out.get(x, surface, z).getFluidState().is(FluidTags.LAVA);
		int yy = Math.min(out.top(Heightmap.Types.OCEAN_FLOOR, x, z), surface);
		for (; yy >= Math.max(lowest, out.minY); yy--) {
			BlockState state = out.get(x, yy, z);
			if (!LineMaterials.ground(state)) {
				lava[i] |= yy < y && state.getFluidState().is(FluidTags.LAVA);
				continue;
			}
			if (top[i] == NONE) {
				top[i] = yy;
				cover[i] = state;
				if (!carries)
					break;
				if (yy > y - 2) {
					yy = y - 1;
					continue;
				}
			}
			// a pier stands on the bed of frozen water, not on its ice
			if (!state.is(BlockTags.ICE)) {
				ground[i] = yy;
				break;
			}
		}
		int level = sealLevel(i);
		dam[i] = NONE;
		for (yy = sky[i]; yy >= level && dam[i] == NONE; yy--)
			if (!out.get(x, yy, z).getFluidState().isEmpty())
				dam[i] = yy;
	}

	/** The level down to which the plan lets a column be opened: its cut level in soil, the lowest it can get. */
	private int openTo(int i) {
		if (dist[i] == FAR || tunnel[i])
			return Integer.MAX_VALUE;
		return trackY[i] - 1 + Grading.cutLevel(dist[i], false);
	}

	/** Of a column and the four beside it, the one the plan lets be opened lowest. */
	private int lowestBeside(int i) {
		int lowest = i;
		for (int step : BESIDE)
			if (openTo(i + step) < openTo(lowest))
				lowest = i + step;
		return lowest;
	}

	/**
	 * Water and lava of a column at this level or above could pour into an opening beside it: the cess of an
	 * embankment lies a block below the level, and a cave or recess can leave the new top there missing.
	 */
	private int sealLevel(int i) {
		return openTo(lowestBeside(i));
	}

	/**
	 * Replaces the water and lava of a column, from {@code from} down to its seal level, by the masonry of the line
	 * beside it, so that nothing pours into the works.
	 */
	private void wallOff(int i, int x, int z, int from) {
		int beside = lowestBeside(i);
		int level = openTo(beside);
		for (int yy = from; yy >= level; yy--)
			if (!out.get(x, yy, z).getFluidState().isEmpty())
				out.set(x, yy, z, LineMaterials.stone(style[beside]).block());
	}

	/** Removes everything in a column from {@code from} up, or only what trees are made of. */
	private void open(int i, int x, int z, int from, boolean treesOnly) {
		for (int yy = sky[i]; yy >= from; yy--) {
			BlockState state = out.get(x, yy, z);
			if (state.isAir() || treesOnly && !ChunkWriter.isTree(state))
				continue;
			out.set(x, yy, z, AIR);
			if (state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS))
				felled.add(BlockPos.asLong(x, yy, z));
		}
	}

	/**
	 * Leaves left beside a felled tree take their distance to a trunk afresh when the chunk loads; the crown that
	 * lost its trunk then decays instead of hanging over the line for ever. A tree felled in the next chunk is not
	 * seen from here, so at the edge of the chunk the leaves beside every column the plan opens there are woken.
	 */
	private void wakeLeaves() {
		LongOpenHashSet woken = new LongOpenHashSet();
		for (int k = 0; k < felled.size(); k++) {
			long at = felled.getLong(k);
			for (Direction side : Direction.values())
				wake(BlockPos.getX(at) + side.getStepX(), BlockPos.getY(at) + side.getStepY(),
					BlockPos.getZ(at) + side.getStepZ(), woken);
		}
		for (int edge = 0; edge < 16; edge++) {
			wakeBeside(cell(edge, 0), -GRID, woken);
			wakeBeside(cell(edge, 15), GRID, woken);
			wakeBeside(cell(0, edge), -1, woken);
			wakeBeside(cell(15, edge), 1, woken);
		}
	}

	private void wakeBeside(int i, int outward, LongOpenHashSet woken) {
		if (openTo(i + outward) == Integer.MAX_VALUE)
			return;
		int x = x(i);
		int z = z(i);
		int trunk = out.top(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
		for (int yy = out.top(Heightmap.Types.WORLD_SURFACE, x, z); yy > trunk; yy--)
			wake(x, yy, z, woken);
	}

	private void wake(int x, int y, int z, LongOpenHashSet woken) {
		if (out.contains(x, y, z) && out.get(x, y, z).is(BlockTags.LEAVES) && woken.add(BlockPos.asLong(x, y, z)))
			out.updateOnLoad(x, y, z);
	}

	/**
	 * Whether the gauge of a column under the track stays roofed: too much ground stands over it to open it to the
	 * sky, or water or lava lies over it.
	 */
	private boolean roofed(int i) {
		return top[i] != NONE && Grading.capped(top[i] - (trackY[i] - 1)) || dam[i] > trackY[i] + TUNNEL_CLEARANCE;
	}

	// ---- open ground ------------------------------------------------------------------------------------------------

	/** Whether the bed is carried over a cave or ravine here, on ground too deep to fill up from. */
	private boolean spanned(int i) {
		return !bridge[i] && dist[i] <= DECK && ground[i] < trackY[i] - 2 - Grading.MAX_FILL;
	}

	/** The ballast and the cess beside it, on a fill of masonry or in a cutting open to the sky. */
	private void groundColumn(int i, List<Integer> gauge) {
		int x = x(i);
		int z = z(i);
		int y = trackY[i];
		double d = dist[i];
		Stone stone = LineMaterials.stone(style[i]);
		if (roofed(i)) {
			tunnelColumn(i, gauge);
			wallOff(i, x, z, sky[i]);
			return;
		}
		if (spanned(i)) {
			open(i, x, z, Math.min(y, gaugeFloor(i)), false);
			underbridge(i, x, y, z, stone, gauge);
			return;
		}
		// the cess lies level with the ballast in a cutting and a step below it on an embankment
		int level = d <= GAUGE || top[i] >= y - 1 ? y - 1 : y - 2;
		open(i, x, z, Math.min(level + 1, gaugeFloor(i)), false);
		for (int yy = ground[i] + 1; yy < level; yy++)
			carry(i, x, yy, z, stone.block());
		if (d <= GAUGE) {
			carry(i, x, level, z, LineMaterials.BALLAST);
			gauge.add(RailChunkData.gaugeColumn(x - baseX, z - baseZ, y, CLEARANCE));
			return;
		}
		carry(i, x, level, z, LineMaterials.cess(Cover.cess(x, z, snow[i])));
		snow(i, x, level, z);
	}

	/**
	 * A masonry deck under the ballast where a cave or ravine opens below the bed, with parapets and, where there
	 * is ground to stand on, piers.
	 */
	private void underbridge(int i, int x, int y, int z, Stone stone, List<Integer> gauge) {
		carry(i, x, y - 3, z, stone.block());
		carry(i, x, y - 2, z, stone.block());
		if (dist[i] <= GAUGE) {
			carry(i, x, y - 1, z, LineMaterials.BALLAST);
			gauge.add(RailChunkData.gaugeColumn(x - baseX, z - baseZ, y, CLEARANCE));
		} else {
			carry(i, x, y - 1, z, stone.block());
			if (railing(i, y + 1))
				out.setConnected(x, y, z, stone.wall());
		}
		if (ground[i] != NONE && spanPosition(i, UNDERBRIDGE_SPAN) < 2)
			for (int yy = y - 4; yy > ground[i]; yy--)
				carry(i, x, yy, z, stone.block());
	}

	/**
	 * A column beside the formation: cut down to the side of the cutting, filled up to the slope of the embankment,
	 * or left as it is where it lies between the two. Soil in the outermost ring is not cut, and powder snow does not
	 * stand above the slope.
	 */
	private void slope(int i) {
		int x = x(i);
		int z = z(i);
		int formation = trackY[i] - 1;
		double d = dist[i];
		int natural = top[i];
		if (dam[i] != NONE)
			wallOff(i, x, z, dam[i]);
		int soilCut = formation + Grading.cutLevel(d, false);
		if (natural != NONE && natural > soilCut) {
			boolean rock = !LineMaterials.soil(out.get(x, soilCut, z));
			int level = formation + Grading.cutLevel(d, rock);
			boolean capped = Grading.capped(natural - formation);
			BlockState stone = LineMaterials.stone(style[i]).block();
			if (natural <= level) {
				fellBeside(i, x, z);
				clearDrift(i, x, level, z);
			} else if (capped && d <= TUNNEL_WALL)
				// the wall of the gallery beside it, or of a cutting whose side stands too high to be opened
				for (int yy = formation; yy <= formation + TUNNEL_CLEARANCE; yy++)
					out.set(x, yy, z, stone);
			else if (Grading.retained(d, natural - formation, rock))
				for (int yy = soilCut; yy <= formation + Grading.wallTop(d, natural - formation); yy++)
					out.set(x, yy, z, stone);
			else if (Grading.cuts(d, rock) && dam[i] > level) {
				// what holds water or lava back stays, as a wall
				open(i, x, z, dam[i] + 1, false);
				for (int yy = level + 1; yy < dam[i]; yy++)
					if (LineMaterials.ground(out.get(x, yy, z)))
						out.set(x, yy, z, stone);
			} else if (Grading.cuts(d, rock) && !capped) {
				open(i, x, z, level + 1, false);
				surface(i, x, level, z, true);
			}
			return;
		}
		int low = formation + Grading.fillLevel(d);
		if (bridge[i] || natural == NONE || natural >= low) {
			fellBeside(i, x, z);
			if (natural != NONE)
				clearDrift(i, x, soilCut, z);
			return;
		}
		Cover.Kind kind = LineMaterials.kind(cover[i]);
		BlockState core = LineMaterials.core(Cover.core(kind), cover[i]);
		for (int yy = natural + 1; yy < low; yy++)
			out.set(x, yy, z, core);
		clearDrift(i, x, low, z);
		surface(i, x, low, z, false);
		fellBeside(i, x, z);
	}

	/**
	 * Powder snow standing above {@code level}, the highest a graded column may stand, is cleared with the snow
	 * lying on it, and where the drift reaches that level its top is packed into a snow block that carries the snow.
	 */
	private void clearDrift(int i, int x, int level, int z) {
		int yy = snow[i] ? sky[i] - 1 : sky[i];
		if (yy <= level || !LineMaterials.drift(out.get(x, yy, z)))
			return;
		if (snow[i])
			out.set(x, sky[i], z, AIR);
		for (; yy > level && LineMaterials.drift(out.get(x, yy, z)); yy--)
			out.set(x, yy, z, AIR);
		if (yy == level && LineMaterials.drift(out.get(x, yy, z)))
			out.set(x, yy, z, LineMaterials.SNOW_BLOCK);
		snow(i, x, yy, z);
	}

	/** Trees standing right beside the cess are felled even where the ground stays as it is. */
	private void fellBeside(int i, int x, int z) {
		if (dist[i] <= TUNNEL_WALL && top[i] != NONE)
			open(i, x, z, top[i] + 1, true);
	}

	/** Covers the new top of a graded column, at {@code level}, as {@link Cover} chooses, and puts its snow back. */
	private void surface(int i, int x, int level, int z, boolean cut) {
		Cover.Kind kind = LineMaterials.kind(cover[i]);
		BlockState below = out.get(x, level - 1, z);
		boolean drowned = !out.get(x, level + 1, z).getFluidState().isEmpty();
		Cover.Surface choice = cut ? Cover.onCut(kind, LineMaterials.soil(out.get(x, level, z))) : Cover.onFill(kind);
		// loose ground needs something under it, and turf does not grow under water
		if (choice == Cover.Surface.OWN && (Cover.loose(kind) && !LineMaterials.ground(below)
			|| drowned && kind == Cover.Kind.TURF))
			choice = cut ? Cover.Surface.BARE : Cover.Surface.EARTH;
		// nor is loose ground the cut lays bare left over a cave
		if (choice == Cover.Surface.BARE && LineMaterials.falls(out.get(x, level, z)) && !LineMaterials.ground(below))
			choice = Cover.Surface.EARTH;
		boolean snowy = snow[i] && !drowned;
		// a plant whose foot was graded away goes with it
		for (int yy = level + 1; yy <= level + 2 && plant(out.get(x, yy, z)); yy++)
			out.set(x, yy, z, AIR);
		if (choice == Cover.Surface.OWN)
			out.set(x, level, z, LineMaterials.surface(cover[i], snowy));
		else if (choice == Cover.Surface.EARTH)
			out.set(x, level, z, drowned ? LineMaterials.DIRT : LineMaterials.EARTH);
		if (snowy)
			snow(i, x, level, z);
	}

	private static boolean plant(BlockState state) {
		return ChunkWriter.isVegetation(state) && !ChunkWriter.isTree(state);
	}

	/** Snow that lay on a column lies on its new top again. */
	private void snow(int i, int x, int level, int z) {
		if (snow[i] && LineMaterials.carriesSnow(out.get(x, level, z)) && out.get(x, level + 1, z).isAir())
			out.set(x, level + 1, z, LineMaterials.SNOW);
	}

	// ---- bridges ----------------------------------------------------------------------------------------------------

	/** One style per path, so a bridge never mixes styles; across the network all of them appear. */
	private BridgeStyle bridgeStyle(int i) {
		int roll = Math.floorMod(style[i], 20);
		return roll < 5 ? BridgeStyle.STEEL : roll < 10 ? BridgeStyle.TRUSS : roll < 13 ? BridgeStyle.STONE
			: roll < 17 ? BridgeStyle.ARCH : BridgeStyle.TIMBER;
	}

	/**
	 * A column of the deck or of the railing beside it. The railing reaches one slice of track beyond the gauge, so
	 * that on a diagonal its two rows of columns touch and walls, bars and fences join up.
	 */
	private void bridgeColumn(int i, List<Integer> gauge) {
		int x = x(i);
		int z = z(i);
		int y = trackY[i];
		double d = dist[i];
		if (roofed(i)) {
			for (int yy = y; yy <= y + CLEARANCE; yy++)
				out.set(x, yy, z, AIR);
			out.set(x, y + CLEARANCE + 1, z, LineMaterials.stone(style[i]).block());
			wallOff(i, x, z, sky[i]);
		} else
			open(i, x, z, Math.min(y, gaugeFloor(i)), false);
		if (d <= GAUGE)
			gauge.add(RailChunkData.gaugeColumn(x - baseX, z - baseZ, y, CLEARANCE));
		switch (bridgeStyle(i)) {
		case STEEL -> steel(i, x, y, z, d);
		case TRUSS -> {
			if (axisAlong(i) == null)
				steel(i, x, y, z, d);
			else
				truss(i, x, y, z, d);
		}
		case STONE -> stone(i, x, y, z);
		case ARCH -> arch(i, x, y, z);
		case TIMBER -> timber(i, x, y, z, d);
		}
	}

	/**
	 * A through truss of Create girders: posts and a top chord along both sides, a mid rail of bars, and cross
	 * bracing over the track above the loading gauge; massive piers of casing carry it.
	 */
	private void truss(int i, int x, int y, int z, double d) {
		Direction.Axis along = axisAlong(i);
		boolean post = spanPosition(i, 4) < slice[i];
		carry(i, x, y - 1, z, d <= CORE ? LineMaterials.DECK : LineMaterials.DECK_EDGE);
		if (d > CORE && d <= GAUGE)
			carryConnected(i, x, y - 2, z, LineMaterials.girder(along, false));
		if (railing(i, y + CLEARANCE + 1)) {
			for (int yy = y; yy <= y + CLEARANCE; yy++)
				if (post)
					out.setConnected(x, yy, z, LineMaterials.girder(Direction.Axis.Y, false));
				else if (yy == y || yy == y + 3)
					out.setConnected(x, yy, z, LineMaterials.BARS);
			out.setConnected(x, y + CLEARANCE + 1, z, LineMaterials.girder(along, false));
		} else if (post)
			out.setConnected(x, y + CLEARANCE + 2, z, LineMaterials.girder(across(along), false));
		if (spanPosition(i, 24) < 2 && ground[i] != NONE && d <= GAUGE)
			for (int yy = y - 3; yy > ground[i]; yy--)
				carry(i, x, yy, z, LineMaterials.CASING);
	}

	/** A masonry viaduct of tall piers and round arches between them, with parapets. */
	private void arch(int i, int x, int y, int z) {
		Stone m = LineMaterials.stone(style[i]);
		carry(i, x, y - 1, z, m.block());
		if (railing(i, y + 1))
			out.setConnected(x, y, z, m.wall());
		if (ground[i] == NONE)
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
			carry(i, x, yy, z, m.block());
	}

	/** A deck on Create girders with railings of andesite bars, carried by girder towers. */
	private void steel(int i, int x, int y, int z, double d) {
		boolean pier = spanPosition(i, 16) < slice[i];
		carry(i, x, y - 1, z, d <= CORE ? LineMaterials.DECK : LineMaterials.DECK_EDGE);
		if (railing(i, y + 1))
			out.setConnected(x, y, z, LineMaterials.BARS);
		Direction.Axis along = axisAlong(i);
		if (d > CORE && d <= GAUGE)
			carryConnected(i, x, y - 2, z, along == null ? LineMaterials.CASING : LineMaterials.girder(along, false));
		if (!pier || ground[i] == NONE)
			return;
		if (d > CORE && d <= GAUGE) {
			for (int yy = y - 3; yy > ground[i]; yy--)
				carryConnected(i, x, yy, z, LineMaterials.girder(Direction.Axis.Y,
					out.get(x, yy, z).getFluidState().isSourceOfType(Fluids.WATER)));
			carry(i, x, ground[i] + 1, z, LineMaterials.CASING);
		} else if (d <= CORE)
			carryConnected(i, x, y - 2, z, along == null ? LineMaterials.CASING
				: LineMaterials.girder(across(along), false));
	}

	/** A masonry viaduct: parapets at the edges, piers with arches between them. */
	private void stone(int i, int x, int y, int z) {
		Stone m = LineMaterials.stone(style[i]);
		carry(i, x, y - 1, z, m.block());
		if (railing(i, y + 1))
			out.setConnected(x, y, z, m.wall());
		if (ground[i] == NONE)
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
			carry(i, x, yy, z, m.block());
	}

	/** A timber trestle: plank deck, fence railings, log bents; over lava the bents are masonry, which does not burn. */
	private void timber(int i, int x, int y, int z, double d) {
		carry(i, x, y - 1, z, d <= GAUGE ? LineMaterials.PLANKS : LineMaterials.TIMBER);
		if (railing(i, y + 1))
			out.setConnected(x, y, z, LineMaterials.FENCE);
		boolean bent = spanPosition(i, 8) < slice[i];
		if (!bent || ground[i] == NONE)
			return;
		if (d <= CORE)
			carry(i, x, y - 2, z, LineMaterials.PLANKS);
		else if (d <= SIDE)
			for (int yy = y - 2; yy > ground[i]; yy--)
				carry(i, x, yy, z, lava[i] ? LineMaterials.stone(style[i]).block() : LineMaterials.TIMBER);
	}

	// ---- tunnels ----------------------------------------------------------------------------------------------------

	/** A vault seven blocks wide, lined with the path's masonry; lanterns hang from it on some paths. */
	private void tunnelColumn(int i, List<Integer> gauge) {
		int x = x(i);
		int z = z(i);
		int y = trackY[i];
		double d = dist[i];
		Stone m = LineMaterials.stone(style[i]);
		if (d > SIDE) {
			for (int yy = y - 1; yy <= y + TUNNEL_CLEARANCE - 1; yy++)
				out.set(x, yy, z, m.block());
			return;
		}
		int crown = d <= GAUGE ? y + TUNNEL_CLEARANCE : y + TUNNEL_CLEARANCE - 1;
		carry(i, x, y - 1, z,
			d <= CORE && ChunkWriter.isGround(out.get(x, y - 2, z)) ? LineMaterials.BALLAST : m.block());
		for (int yy = y; yy <= crown; yy++)
			if (!out.get(x, yy, z).isAir())
				out.set(x, yy, z, AIR);
		out.set(x, crown + 1, z, m.block());
		if (d <= GAUGE)
			gauge.add(RailChunkData.gaugeColumn(x - baseX, z - baseZ, y, crown - y));
		boolean lit = Math.floorMod(style[i] >> 8, 10) < 5;
		if (lit && clear(i, crown, crown, LANTERN) && spanPosition(i, LIGHT_SPACING) < slice[i])
			out.set(x, crown, z, LineMaterials.LAMP);
	}

	/**
	 * Records the columns beside the gauge from which a whole block would still reach into it with a corner, and those
	 * in the gauge of a path other than their nearest, with the gauge of each path they reach: the runtime sweeps what
	 * trees of neighbouring chunks grow into them as well.
	 */
	private void reach(List<Integer> gauge) {
		for (int lz = 0; lz < 16; lz++)
			for (int lx = 0; lx < 16; lx++) {
				int i = cell(lx, lz);
				for (int p = 0; p < paths.size(); p++) {
					double[] s = pathPoint[p][i];
					if (s == null)
						continue;
					double d = Math.sqrt(pathDist[p][i]);
					if ((d > GAUGE || s != point[i]) && !Grading.clears(d, Chainage.slice(s[4], s[5]), 0.5))
						gauge.add(RailChunkData.gaugeColumn(lx, lz, (int) Math.floor(s[1] + 1e-4) + 1, CLEARANCE - 1));
				}
			}
	}

	/**
	 * Frames each tunnel mouth: open columns beside a tunnel column get masonry piers at the sides, where a whole
	 * block stands clear of the gauge of every track, and a lintel over the rest, level with the tunnel's crown.
	 */
	private void portals() {
		for (int lz = 0; lz < 16; lz++)
			for (int lx = 0; lx < 16; lx++) {
				int i = cell(lx, lz);
				if (dist[i] > TUNNEL_WALL || tunnel[i] || !besideTunnel(i))
					continue;
				int x = x(i);
				int z = z(i);
				int y = trackY[i];
				int top = y + TUNNEL_CLEARANCE + 2;
				int from = clear(i, y - 1, top, 0.5) ? y - 1 : y + TUNNEL_CLEARANCE + 1;
				if (!clear(i, from, top, 0.5))
					continue;
				BlockState stone = LineMaterials.stone(style[i]).block();
				for (int yy = from; yy <= top; yy++)
					out.set(x, yy, z, stone);
			}
	}

	private boolean besideTunnel(int i) {
		for (int step : BESIDE)
			if (dist[i + step] <= TUNNEL_WALL && tunnel[i + step] && Math.abs(trackY[i + step] - trackY[i]) <= 1)
				return true;
		return false;
	}

	// ---- helpers ----------------------------------------------------------------------------------------------------

	/**
	 * Whether a piece reaching {@code half} from the centre of column i, in rows {@code from} to {@code to}, stays
	 * outside the gauge of every path near the column, not only of the track it is built for: at a junction or in a
	 * station another track can run within reach of it.
	 */
	private boolean clear(int i, int from, int to, double half) {
		for (int p = 0; p < paths.size(); p++) {
			double[] s = pathPoint[p][i];
			if (s != null && !Grading.clears(Math.sqrt(pathDist[p][i]), Chainage.slice(s[4], s[5]), half,
				(int) Math.floor(s[1] + 1e-4), from, to))
				return false;
		}
		return true;
	}

	/**
	 * The lowest row of the gauge of any path that a whole block in column i would reach into: a column is opened down
	 * to it even where a higher track lies nearer and decides the column.
	 */
	private int gaugeFloor(int i) {
		int floor = Integer.MAX_VALUE;
		for (int p = 0; p < paths.size(); p++) {
			double[] s = pathPoint[p][i];
			if (s != null && !Grading.clears(Math.sqrt(pathDist[p][i]), Chainage.slice(s[4], s[5]), 0.5))
				floor = Math.min(floor, (int) Math.floor(s[1] + 1e-4) + 1);
		}
		return floor;
	}

	/** Sets a whole block of a bed, a fill, a deck or a pier, unless it would stand in the gauge of another track. */
	private void carry(int i, int x, int y, int z, BlockState state) {
		if (clear(i, y, y, 0.5))
			out.set(x, y, z, state);
	}

	private void carryConnected(int i, int x, int y, int z, BlockState state) {
		if (clear(i, y, y, 0.5))
			out.setConnected(x, y, z, state);
	}

	/** Whether column i carries the railing of its bridge, which stands from the track up to row {@code top}. */
	private boolean railing(int i, int top) {
		return Grading.railing(dist[i], slice[i]) && clear(i, trackY[i], top, Grading.POST);
	}

	/** Position within the repeating span of a bridge, in blocks of track from the last pier. */
	private double spanPosition(int i, int spacing) {
		return Chainage.within(arc[i], spacing);
	}

	/** The horizontal axis the track runs along here, or null on diagonals and curves. */
	private Direction.Axis axisAlong(int i) {
		if (Math.abs(point[i][4]) > 0.98)
			return Direction.Axis.X;
		if (Math.abs(point[i][5]) > 0.98)
			return Direction.Axis.Z;
		return null;
	}

	private static Direction.Axis across(Direction.Axis axis) {
		return axis == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
	}

	/**
	 * Under a climbing track the bed rises a whole block at a time; where the track has left it far enough behind, a
	 * slab on the bed halves the gap. Create paves its own curves the same way.
	 */
	private void rampSlabs() {
		for (int lz = 0; lz < 16; lz++)
			for (int lx = 0; lx < 16; lx++) {
				int i = cell(lx, lz);
				if (dist[i] > GAUGE || lift[i] < SLAB_LIFT)
					continue;
				int x = x(i);
				int z = z(i);
				int y = trackY[i];
				BlockState slab = LineMaterials.slabOn(out.get(x, y - 1, z), LineMaterials.stone(style[i]));
				if (slab != null && out.get(x, y, z).isAir())
					carry(i, x, y, z, slab);
			}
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
