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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Builds the track of several paths inside one chunk and the works around it, decided column by column from the
 * distance to the nearest centre line and from the original terrain of that column:
 * <ul>
 * <li>over ground, a ballast bed with a cess beside it, on an embankment that slopes down to the ground or in a
 * cutting open to the sky whose sides slope up to it, by {@link Grading}; a cave or ravine under the bed is crossed
 * on a small masonry bridge;</li>
 * <li>over deeper gaps and water, a bridge by {@link Bridges}, of the kind its {@link Crossing} chose;</li>
 * <li>under rock, a wider, vaulted tunnel by {@link Tunnels}, with a portal at each mouth;</li>
 * <li>beside the open line, posts, lamps and fences by {@link Furniture};</li>
 * <li>everywhere, the loading gauge cleared, trees over the line felled, and water and lava the works would let
 * out walled off.</li>
 * </ul>
 * Where the plan knows the terrain, ground, bridge and tunnel are taken from its runs, so the world builds what the
 * map shows. A column is built from the plan and its own blocks alone, so chunks come out the same in any order.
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
	/** Half the width of a hanging lantern, which must hang clear of the gauge. */
	static final double LANTERN = 3 / 16.0;
	/** The fill beside the end of a bridge is masonry this far along the track: the wing walls of its abutment. */
	static final int WING = 3;
	/** Piers of the small bridge that carries the bed over a cave or ravine stand this far apart. */
	static final int UNDERBRIDGE_SPAN = 8;
	/** A climbing track this far above its bed gets a slab under it; the slab then stays below the sleepers. */
	static final double SLAB_LIFT = 0.65;

	private static final int MARGIN = Grading.MARGIN;
	static final int GRID = 16 + 2 * MARGIN;
	/** Steps from a column to the four beside it. */
	static final int[] BESIDE = { -1, 1, -GRID, GRID };
	static final int NONE = Integer.MIN_VALUE;
	static final double FAR = Double.MAX_VALUE;
	private static final double CORRIDOR_SQUARED = Grading.CORRIDOR * Grading.CORRIDOR;
	/** Widest reach of a bridge deck with its railing, on a diagonal. */
	private static final double DECK = Grading.deckEdge(Math.sqrt(2));
	private static final BlockState AIR = LineMaterials.AIR;

	final ChunkWriter out;
	final List<PathModel> paths;
	private final int yards;
	private final Structures.Biomes biomes;
	private final Bridges bridges = new Bridges(this);
	private final Tunnels tunnels = new Tunnels(this);
	final int baseX;
	final int baseZ;
	final double[] dist = new double[GRID * GRID];
	final double[][] point = new double[GRID * GRID][];
	/** The path each column is nearest to, as its index. */
	final int[] owner = new int[GRID * GRID];
	/** The stretch of that path abreast of each column, and the materials the column is built of. */
	final PathModel.Stretch[] stretch = new PathModel.Stretch[GRID * GRID];
	private final Tones[] tones = new Tones[GRID * GRID];
	/** Whether a column of ground lies beside the end of a bridge, where the fill is the abutment's wing wall. */
	final boolean[] wing = new boolean[GRID * GRID];
	/** For each path, the squared distance from every column to its nearest point, and that point. */
	private final double[][] pathDist;
	private final double[][][] pathPoint;
	final int[] trackY = new int[GRID * GRID];
	final double[] lift = new double[GRID * GRID];
	/** The arc length in the plan of the point of the centre line abreast of each column. */
	final double[] arc = new double[GRID * GRID];
	final double[] slice = new double[GRID * GRID];
	final boolean[] tunnel = new boolean[GRID * GRID];
	final boolean[] bridge = new boolean[GRID * GRID];
	private final int[] sky = new int[GRID * GRID];
	private final int[] top = new int[GRID * GRID];
	final int[] ground = new int[GRID * GRID];
	private final int[] dam = new int[GRID * GRID];
	private final BlockState[] cover = new BlockState[GRID * GRID];
	private final boolean[] snow = new boolean[GRID * GRID];
	final boolean[] lava = new boolean[GRID * GRID];
	private final LongArrayList felled = new LongArrayList();

	/** The first {@code yards} of the paths are those of stations, whose track lies in gravel like their yards. */
	TrackBuilder(ChunkWriter out, List<PathModel> paths, int yards, Structures.Biomes biomes) {
		this.out = out;
		this.paths = paths;
		this.yards = yards;
		this.biomes = biomes;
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

	/**
	 * @param keepOut boxes of the buildings beside the line, as {x0, z0, x1, z1}: no furniture is put there
	 */
	Graph build(List<int[]> keepOut) {
		List<Integer> gauge = new ArrayList<>();
		boolean works = measure();
		if (works) {
			for (int lz = 0; lz < 16; lz++)
				for (int lx = 0; lx < 16; lx++)
					column(cell(lx, lz), gauge);
			reach(gauge);
			new Furniture(this, keepOut).build();
			wakeLeaves();
		}
		List<CompoundTag> track = new ArrayList<>();
		List<BlockPos> starts = placeTrack(track);
		if (works)
			rampSlabs();
		return new Graph(starts, gauge, track);
	}

	static int cell(int localX, int localZ) {
		return (localZ + MARGIN) * GRID + localX + MARGIN;
	}

	int x(int i) {
		return baseX + i % GRID - MARGIN;
	}

	int z(int i) {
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
						owner[i] = p;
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
			arc[i] = Chainage.project(s[8], s[0], s[2], s[4], s[5], x(i) + 0.5, z(i) + 0.5);
			slice[i] = Chainage.slice(s[4], s[5]);
			PathModel path = paths.get(owner[i]);
			stretch[i] = path.stretchAt(arc[i]);
			PathModel.Stretch abutting = stretch[i].works == Earthworks.Works.GROUND
				? path.bridgeBeside(stretch[i], arc[i], WING) : null;
			wing[i] = abutting != null;
			tones[i] = (wing[i] ? abutting : stretch[i]).tones(biomes, path.style());
			if (!path.planned()) {
				unplanned = true;
				continue;
			}
			// taken from the plan's runs along the centre line, so every column of a cross-section agrees and each
			// chunk decides the same as its neighbours; in front of the face of a portal the cutting runs on
			tunnel[i] = stretch[i].works == Earthworks.Works.TUNNEL && tunnels.depth(i) >= 0;
			bridge[i] = stretch[i].works == Earthworks.Works.BRIDGE;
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
				if (dist[i] == FAR || paths.get(owner[i]).planned())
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
			if (tunnel[i]) {
				out.formation(x(i), z(i));
				tunnels.column(i, gauge);
			}
			// beside an opened column, what lies over a tunnel or beyond the earthworks must not pour into it
			if (sealLevel(i) != Integer.MAX_VALUE) {
				int x = x(i);
				int z = z(i);
				wallOff(i, x, z, out.top(Heightmap.Types.WORLD_SURFACE, x, z));
			}
			return;
		}
		survey(i);
		if (dist[i] > (bridge[i] || spanned(i) ? Grading.deckEdge(slice[i]) : SIDE)) {
			slope(i);
			return;
		}
		out.formation(x(i), z(i));
		if (bridge[i])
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
	void wallOff(int i, int x, int z, int from) {
		int beside = lowestBeside(i);
		int level = openTo(beside);
		for (int yy = from; yy >= level; yy--)
			if (!out.get(x, yy, z).getFluidState().isEmpty()) {
				out.set(x, yy, z, stone(beside).block());
				clearPlants(x, yy, z);
			}
	}

	/**
	 * A plant whose foot was graded away or built over goes with it: none is left standing on masonry. Snow stays
	 * where it lies.
	 */
	void clearPlants(int x, int level, int z) {
		for (int yy = level + 1; yy <= level + 2; yy++) {
			BlockState state = out.get(x, yy, z);
			if (!plant(state) || state.is(LineMaterials.SNOW.getBlock()))
				return;
			out.set(x, yy, z, AIR);
		}
	}

	/** Removes everything in a column from {@code from} up, or only what trees are made of. */
	void open(int i, int x, int z, int from, boolean treesOnly) {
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
	boolean roofed(int i) {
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
		Stone stone = stone(i);
		if (roofed(i)) {
			tunnels.column(i, gauge);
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
			carry(i, x, level, z, ballast(i));
			gauge.add(RailChunkData.gaugeColumn(x - baseX, z - baseZ, y, CLEARANCE));
			return;
		}
		Cover.Kind kind = top[i] == NONE ? Cover.Kind.ROCK : LineMaterials.kind(cover[i]);
		carry(i, x, level, z, LineMaterials.cess(Cover.cess(kind, x, z, snow[i]), ballast(i), cover[i], snow[i]));
		snow(i, x, level, z);
	}

	/** The masonry of the stretch of line a column belongs to. */
	Stone stone(int i) {
		return LineMaterials.stone(tones[i]);
	}

	LineMaterials.Dressing dressing(int i) {
		return LineMaterials.dressing(tones[i]);
	}

	LineMaterials.Timber timber(int i) {
		return LineMaterials.timber(tones[i]);
	}

	/**
	 * What the track of a column is bedded in: the ballast of the land, and gravel in stations and on the first and
	 * the last stretch of a line, which meet them.
	 */
	BlockState ballast(int i) {
		return owner[i] < yards || path(i).outer(stretch[i]) ? LineMaterials.BALLAST : LineMaterials.ballast(tones[i]);
	}

	/** The path a column is nearest to. */
	PathModel path(int i) {
		return paths.get(owner[i]);
	}

	/** The masonry of a large face: the block of the stretch with its varied block mixed in, by position. */
	BlockState masonry(int i, int x, int y, int z) {
		long h = BlockPos.asLong(x, y, z) * 0x9E3779B97F4A7C15L;
		return Long.remainderUnsigned(h ^ (h >>> 29), 7) == 0 ? stone(i).varied() : stone(i).block();
	}

	/**
	 * A masonry deck under the ballast where a cave or ravine opens below the bed, with parapets and, where there
	 * is ground to stand on, piers. On a diagonal the rim of a cave can part the two rows of a parapet, whose posts
	 * would then not join, so the parapet is of whole blocks there, as on a bridge.
	 */
	private void underbridge(int i, int x, int y, int z, Stone stone, List<Integer> gauge) {
		carry(i, x, y - 3, z, stone.block());
		carry(i, x, y - 2, z, stone.block());
		if (dist[i] <= GAUGE) {
			carry(i, x, y - 1, z, ballast(i));
			gauge.add(RailChunkData.gaugeColumn(x - baseX, z - baseZ, y, CLEARANCE));
		} else {
			carry(i, x, y - 1, z, stone.block());
			if (railing(i, y + 1)) {
				if (axisAlong(i) != null)
					out.setConnected(x, y, z, stone.wall());
				else
					carry(i, x, y, z, stone.block());
			}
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
		// a spring shut in the rock is sealed and cut with its column; only a body of water needs a wall before it
		boolean pool = dam[i] != NONE && !enclosed(x, dam[i], z);
		if (dam[i] != NONE)
			wallOff(i, x, z, dam[i]);
		int soilCut = formation + Grading.cutLevel(d, false);
		if (natural != NONE && natural > soilCut) {
			boolean rock = !LineMaterials.soil(out.get(x, soilCut, z));
			int level = formation + Grading.cutLevel(d, rock);
			boolean capped = Grading.capped(natural - formation);
			BlockState stone = stone(i).block();
			if (natural <= level) {
				fellBeside(i, x, z);
				clearDrift(i, x, level, z);
			} else if (capped && d <= TUNNEL_WALL) {
				// the wall of the gallery beside it, or of a cutting whose side stands too high to be opened; it
				// faces the ground it finds, so nothing stands under an overhang whose foot is open
				for (int yy = formation; yy <= formation + TUNNEL_CLEARANCE + 1; yy++)
					if (LineMaterials.ground(out.get(x, yy, z))) {
						out.set(x, yy, z, stone);
						clearPlants(x, yy, z);
					}
			} else if (Grading.retained(d, natural - formation, rock))
				// a wall that reaches the ground keeps the turf on top of it
				for (int yy = soilCut; yy <= Math.min(formation + Grading.wallTop(d, natural - formation), natural - 1); yy++)
					out.set(x, yy, z, stone);
			else if (Grading.cuts(d, rock) && pool && dam[i] > level) {
				// what holds water or lava back stays, as a wall
				open(i, x, z, dam[i] + 1, false);
				for (int yy = level + 1; yy < dam[i]; yy++)
					if (LineMaterials.ground(out.get(x, yy, z)))
						out.set(x, yy, z, stone);
			} else if (Grading.cuts(d, rock) && !capped) {
				open(i, x, z, level + 1, false);
				surface(i, x, level, z, true);
				snowFace(i, x, level - 1, z);
			} else if (!Grading.cuts(d, rock))
				snowFace(i, x, natural - 1, z);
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
		BlockState core = wing[i] ? stone(i).block() : LineMaterials.core(Cover.core(kind), cover[i], snow[i]);
		for (int yy = natural + 1; yy < low; yy++)
			out.set(x, yy, z, core);
		clearDrift(i, x, low, z);
		if (wing[i]) {
			out.set(x, low, z, core);
			clearPlants(x, low, z);
			snow(i, x, low, z);
		} else
			surface(i, x, low, z, false);
		fellBeside(i, x, z);
	}

	/**
	 * Under snow, the earth that the face of a cutting lays bare beside a column, from its top at {@code top} down to
	 * the column nearer the line, is packed snow, so the face shows white as the snow on it does.
	 */
	private void snowFace(int i, int x, int top, int z) {
		if (!snow[i])
			return;
		int below = trackY[i] - 1 + Grading.cutLevel(Math.max(0, dist[i] - 1 / slice[i]), false);
		for (int yy = top; yy > below; yy--) {
			BlockState state = out.get(x, yy, z);
			if (state.is(Blocks.DIRT) || state.is(Blocks.COARSE_DIRT))
				out.set(x, yy, z, LineMaterials.SNOW_BLOCK);
		}
	}

	/** Whether a block has ground over it and under it: water or lava there is a single block, as a spring is. */
	private boolean enclosed(int x, int y, int z) {
		return LineMaterials.ground(out.get(x, y + 1, z)) && LineMaterials.ground(out.get(x, y - 1, z));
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
		clearPlants(x, level, z);
		if (choice == Cover.Surface.OWN)
			out.set(x, level, z, LineMaterials.surface(cover[i], snowy));
		else if (choice == Cover.Surface.EARTH)
			out.set(x, level, z, drowned ? LineMaterials.DIRT : snowy ? LineMaterials.SNOW_BLOCK : LineMaterials.EARTH);
		if (snowy)
			snow(i, x, level, z);
	}

	/** What grows out of the ground under it and is no tree: grass, ferns, flowers and bushes. */
	static boolean plant(BlockState state) {
		return state.getBlock() instanceof BushBlock ? state.getFluidState().isEmpty()
			: ChunkWriter.isVegetation(state) && !ChunkWriter.isTree(state);
	}

	/** Whether a place holds only air or what grows, so that a light member of a bridge can take it. */
	boolean vacant(int x, int y, int z) {
		BlockState state = out.get(x, y, z);
		return state.isAir() || ChunkWriter.isTree(state) || plant(state);
	}

	/** Snow that lay on a column lies on its new top again. */
	private void snow(int i, int x, int level, int z) {
		if (snow[i] && LineMaterials.carriesSnow(out.get(x, level, z)) && out.get(x, level + 1, z).isAir())
			out.set(x, level + 1, z, LineMaterials.SNOW);
	}

	// ---- bridges ----------------------------------------------------------------------------------------------------

	/**
	 * A column of the deck or of the railing beside it: the gauge is opened, under a roof where the ground stands too
	 * high or holds water, and {@link Bridges} builds the bridge.
	 */
	private void bridgeColumn(int i, List<Integer> gauge) {
		int x = x(i);
		int z = z(i);
		int y = trackY[i];
		if (roofed(i)) {
			int roof = Math.max(y + CLEARANCE, gaugeTop(i)) + 1;
			for (int yy = Math.min(y, gaugeFloor(i)); yy < roof; yy++)
				out.set(x, yy, z, AIR);
			out.set(x, roof, z, stone(i).block());
			wallOff(i, x, z, sky[i]);
		} else
			open(i, x, z, Math.min(y, gaugeFloor(i)), false);
		if (dist[i] <= GAUGE)
			gauge.add(RailChunkData.gaugeColumn(x - baseX, z - baseZ, y, CLEARANCE));
		bridges.column(i, x, y, z);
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

	// ---- helpers ----------------------------------------------------------------------------------------------------

	/**
	 * Whether a piece reaching {@code half} from the centre of column i, in rows {@code from} to {@code to}, stays
	 * outside the gauge of every path near the column, not only of the track it is built for: at a junction or in a
	 * station another track can run within reach of it.
	 */
	boolean clear(int i, int from, int to, double half) {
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
	int gaugeFloor(int i) {
		int floor = Integer.MAX_VALUE;
		for (int p = 0; p < paths.size(); p++) {
			double[] s = pathPoint[p][i];
			if (s != null && !Grading.clears(Math.sqrt(pathDist[p][i]), Chainage.slice(s[4], s[5]), 0.5))
				floor = Math.min(floor, (int) Math.floor(s[1] + 1e-4) + 1);
		}
		return floor;
	}

	/**
	 * The highest row of the gauge of any path that a whole block in column i would reach into: under a roof a column
	 * is opened up to it even where a lower track lies nearer and decides the column, as where a line leaves a
	 * station down a ramp.
	 */
	int gaugeTop(int i) {
		int top = Integer.MIN_VALUE;
		for (int p = 0; p < paths.size(); p++) {
			double[] s = pathPoint[p][i];
			if (s != null && !Grading.clears(Math.sqrt(pathDist[p][i]), Chainage.slice(s[4], s[5]), 0.5))
				top = Math.max(top, (int) Math.floor(s[1] + 1e-4) + CLEARANCE);
		}
		return top;
	}

	/** Sets a whole block of a bed, a fill, a deck or a pier, unless it would stand in the gauge of another track. */
	void carry(int i, int x, int y, int z, BlockState state) {
		if (clear(i, y, y, 0.5))
			out.set(x, y, z, state);
	}

	void carryConnected(int i, int x, int y, int z, BlockState state) {
		if (clear(i, y, y, 0.5))
			out.setConnected(x, y, z, state);
	}

	/** Whether column i carries the railing of its bridge, which stands from the track up to row {@code top}. */
	boolean railing(int i, int top) {
		return Grading.railing(dist[i], slice[i]) && clear(i, trackY[i], top, Grading.POST);
	}

	/** Position within a repeating span along the path, in blocks of track from where the last one began. */
	double spanPosition(int i, int spacing) {
		return Chainage.within(arc[i], spacing);
	}

	/** The horizontal axis the track runs along here, or null on diagonals and curves. */
	Direction.Axis axisAlong(int i) {
		if (Math.abs(point[i][4]) > 0.98)
			return Direction.Axis.X;
		if (Math.abs(point[i][5]) > 0.98)
			return Direction.Axis.Z;
		return null;
	}

	static Direction.Axis across(Direction.Axis axis) {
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
				BlockState slab = LineMaterials.slabOn(out.get(x, y - 1, z), stone(i), timber(i));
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
