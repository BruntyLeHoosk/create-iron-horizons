package cz.brunty.railgen.world;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.simibubi.create.AllBlockEntityTypes;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllDisplaySources;
import com.simibubi.create.api.registry.CreateBuiltInRegistries;
import com.simibubi.create.content.contraptions.bearing.SailBlock;
import com.simibubi.create.content.decoration.girder.GirderBlock;
import com.simibubi.create.content.trains.display.FlapDisplayBlock;
import com.simibubi.create.content.trains.display.FlapDisplayLayout;

import net.createmod.catnip.nbt.NBTHelper;

import cz.brunty.railgen.CreateRailgen;
import cz.brunty.railgen.command.Chat;
import cz.brunty.railgen.plan.Dir;
import cz.brunty.railgen.plan.HubPlan;
import cz.brunty.railgen.world.StationStyle.Lay;
import cz.brunty.railgen.world.StationStyle.Paint;
import cz.brunty.railgen.world.StationStyle.Roof;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.AbstractBannerBlock;
import net.minecraft.world.level.block.BannerBlock;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.SupportType;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.neoforged.neoforge.common.Tags;

/**
 * What every builder of the network's buildings works with: placing blocks in the chunk being generated, weathered
 * where the place is abandoned; choices made from the seed and the position, the same in every chunk; and the walls,
 * roofs, awnings, boards and furnishings that stations and trackside buildings share, in the style of the place.
 */
abstract class Builder {

	static final ResourceLocation STATION_LOOT = CreateRailgen.id("chests/station");
	static final ResourceLocation FREIGHT_LOOT = CreateRailgen.id("chests/freight");
	static final ResourceLocation HUT_LOOT = CreateRailgen.id("chests/lineman_hut");
	static final ResourceLocation ABANDONED_LOOT = CreateRailgen.id("chests/abandoned");

	static final BlockState AIR = Blocks.AIR.defaultBlockState();
	/** Characters that fit on one line of a sign. */
	private static final int SIGN_LINE = 15;
	/** The share of glass, lamps, cloth and pots that goes missing from an abandoned place that still stands. */
	private static final double FRAGILE_LOSS = 0.7;

	final ChunkWriter out;
	final long seed;
	final Lots lots;
	/** Materials of the building being built, from its biome and seed. */
	StationStyle st = StationStyles.style("brick");
	/** How far abandonment has gone with what is being built; 0 builds everything intact. */
	double decay;
	/** The part of the abandoned building being built that has fallen in, if any has. */
	Collapse collapse;
	/** Seed of the hub being built, for its layout choices. */
	long hubSeed;

	Builder(ChunkWriter out, long seed, Lots lots) {
		this.out = out;
		this.seed = seed;
		this.lots = lots;
	}

	/** Takes over the style and the state of decay of another builder, to build a part of what that one builds. */
	void like(Builder other) {
		st = other.st;
		decay = other.decay;
		collapse = other.collapse;
		hubSeed = other.hubSeed;
	}

	// ---- placing ----------------------------------------------------------------------------------------------------

	/**
	 * Places a block, weathered when building something abandoned. Panes, bars, fences, walls and stairs take their
	 * shape from their neighbours when the chunk loads.
	 */
	void put(int x, int y, int z, BlockState state) {
		if (!out.contains(x, y, z))
			return;
		BlockState placed = decay > 0 ? weather(x, y, z, state) : state;
		Block block = placed.getBlock();
		if (block instanceof CrossCollisionBlock || block instanceof WallBlock || block instanceof StairBlock)
			out.setConnected(x, y, z, placed);
		else
			out.set(x, y, z, placed);
	}

	/** Fills the box with a block. */
	void box(int x0, int x1, int y0, int y1, int z0, int z1, BlockState state) {
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++)
				for (int yy = y0; yy <= y1; yy++)
					put(x, yy, z, state);
	}

	/** Whether the position is in this chunk and nothing is there. */
	boolean isFree(int x, int y, int z) {
		return out.contains(x, y, z) && out.get(x, y, z).isAir();
	}

	/** Places a block where nothing is yet, on something solid. */
	void putOnGround(int x, int y, int z, BlockState state) {
		if (isFree(x, y, z) && ChunkWriter.isGround(out.get(x, y - 1, z)))
			put(x, y, z, state);
	}

	/**
	 * What abandonment leaves of a block: nothing where the building has fallen in, most glass, lamps and cloth gone,
	 * and stone and metal aged, all decided per position from the world seed so every chunk agrees.
	 */
	private BlockState weather(int x, int y, int z, BlockState state) {
		if (state.isAir())
			return state;
		if (gone(x, y, z) || isFragile(state) && lostIfFragile(x, y, z))
			return AIR;
		Aging aging = Aging.TABLE.get(state.getBlock());
		if (aging == null || !chance(x, y, z, 2, aging.share() * decay))
			return state;
		return pick(x, y, z, 3, aging.into()).withPropertiesOf(state);
	}

	/** Whether the roll at a position takes away a fragile block there. */
	private boolean lostIfFragile(int x, int y, int z) {
		return chance(x, y, z, 1, FRAGILE_LOSS * decay);
	}

	/** Whether the building being built has fallen in at a position. */
	boolean gone(int x, int y, int z) {
		return collapse != null && collapse.gone(x, y, z);
	}

	/** What breaks or blows away long before a wall falls. */
	private static boolean isFragile(BlockState state) {
		Block block = state.getBlock();
		return block instanceof LanternBlock || block instanceof TransparentBlock || state.is(Tags.Blocks.GLASS_PANES)
			|| state.is(BlockTags.WOOL) || state.is(BlockTags.WOOL_CARPETS) || block instanceof SailBlock
			|| block instanceof FlowerPotBlock || block instanceof TrapDoorBlock;
	}

	/**
	 * Whether something to hang from is there. Intact buildings always have it. In an abandoned one a support in this
	 * chunk is looked at; one in the next chunk is told from the rolls that take blocks away there, the same in every
	 * chunk: where the building has fallen in, or where the roll would take a fragile block, nothing hangs.
	 */
	boolean supported(int x, int y, int z, Direction towards) {
		if (decay <= 0)
			return true;
		int sx = x + towards.getStepX(), sy = y + towards.getStepY(), sz = z + towards.getStepZ();
		if (gone(sx, sy, sz))
			return false;
		if (out.contains(sx, sy, sz))
			return !out.get(sx, sy, sz).isAir();
		return !lostIfFragile(sx, sy, sz);
	}

	/** How weathering ages a block: this share of them turn into one of {@code into}, keeping their shape. */
	private record Aging(double share, List<Block> into) {

		static final Map<Block, Aging> TABLE = table();

		private static Map<Block, Aging> table() {
			Map<Block, Aging> table = new HashMap<>();
			table.put(Blocks.STONE_BRICKS, new Aging(0.6, List.of(Blocks.MOSSY_STONE_BRICKS, Blocks.CRACKED_STONE_BRICKS)));
			table.put(Blocks.STONE_BRICK_SLAB, new Aging(0.4, List.of(Blocks.MOSSY_STONE_BRICK_SLAB)));
			table.put(Blocks.STONE_BRICK_STAIRS, new Aging(0.4, List.of(Blocks.MOSSY_STONE_BRICK_STAIRS)));
			table.put(Blocks.STONE_BRICK_WALL, new Aging(0.4, List.of(Blocks.MOSSY_STONE_BRICK_WALL)));
			table.put(Blocks.COBBLESTONE, new Aging(0.4, List.of(Blocks.MOSSY_COBBLESTONE)));
			table.put(Blocks.COBBLESTONE_SLAB, new Aging(0.4, List.of(Blocks.MOSSY_COBBLESTONE_SLAB)));
			table.put(Blocks.COBBLESTONE_STAIRS, new Aging(0.4, List.of(Blocks.MOSSY_COBBLESTONE_STAIRS)));
			table.put(Blocks.COBBLESTONE_WALL, new Aging(0.4, List.of(Blocks.MOSSY_COBBLESTONE_WALL)));
			table.put(Blocks.POLISHED_ANDESITE, new Aging(0.3, List.of(Blocks.ANDESITE)));
			table.put(Blocks.SMOOTH_STONE, new Aging(0.3, List.of(Blocks.COBBLESTONE)));
			table.put(Blocks.DEEPSLATE_BRICKS, new Aging(0.3, List.of(Blocks.CRACKED_DEEPSLATE_BRICKS)));
			table.put(Blocks.DEEPSLATE_TILES, new Aging(0.3, List.of(Blocks.CRACKED_DEEPSLATE_TILES)));
			table.put(Blocks.POLISHED_BLACKSTONE_BRICKS, new Aging(0.3,
				List.of(Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS)));
			table.put(Blocks.BRICKS, new Aging(0.2, List.of(Blocks.MUD_BRICKS)));
			table.put(Blocks.MUD_BRICKS, new Aging(0.25, List.of(Blocks.PACKED_MUD)));
			table.put(Blocks.SMOOTH_SANDSTONE, new Aging(0.3, List.of(Blocks.SANDSTONE)));
			table.put(Blocks.CUT_SANDSTONE, new Aging(0.3, List.of(Blocks.SANDSTONE)));
			table.put(Blocks.SMOOTH_RED_SANDSTONE, new Aging(0.3, List.of(Blocks.RED_SANDSTONE)));
			table.put(Blocks.WHITE_CONCRETE, new Aging(0.3, List.of(Blocks.WHITE_TERRACOTTA, Blocks.CALCITE)));
			table.put(Blocks.QUARTZ_BRICKS, new Aging(0.3, List.of(Blocks.CALCITE, Blocks.DIORITE)));
			table.put(Materials.create("cut_andesite_bricks", Blocks.STONE_BRICKS), new Aging(0.4, List.of(
				Blocks.MOSSY_STONE_BRICKS, Blocks.CRACKED_STONE_BRICKS)));
			table.put(Materials.create("polished_cut_calcite", Blocks.CALCITE), new Aging(0.3, List.of(Blocks.CALCITE)));
			table.put(Materials.create("cut_calcite_bricks", Blocks.CALCITE), new Aging(0.3, List.of(Blocks.CALCITE)));
			Block rusted = Materials.create("weathered_iron_block", Blocks.IRON_BLOCK);
			table.put(Blocks.IRON_BLOCK, new Aging(0.7, List.of(rusted)));
			table.put(Materials.create("industrial_iron_block", Blocks.IRON_BLOCK), new Aging(0.7, List.of(rusted)));
			for (String window : new String[] { "window", "window_pane" })
				table.put(Materials.create("industrial_iron_" + window, Blocks.GLASS), new Aging(0.6, List.of(Materials
					.create("weathered_iron_" + window, Blocks.GLASS))));
			for (String copper : new String[] { "copper_shingles", "copper_shingle_slab", "copper_shingle_stairs",
				"copper_tiles", "copper_tile_slab", "copper_tile_stairs" })
				table.put(Materials.create(copper, Blocks.COPPER_BLOCK), new Aging(0.8, List.of(Materials.create(
					"weathered_" + copper, Blocks.WEATHERED_COPPER), Materials.create("oxidized_" + copper,
						Blocks.OXIDIZED_COPPER))));
			return Map.copyOf(table);
		}
	}

	// ---- choices ----------------------------------------------------------------------------------------------------

	/** One of {@code options}, picked per position. */
	<T> T pick(int x, int y, int z, int salt, List<T> options) {
		return options.get((int) (hash(x, y, z, salt) * options.size()));
	}

	boolean chance(int x, int y, int z, int salt, double share) {
		return hash(x, y, z, salt) < share;
	}

	/** One of {@code n} layouts for the hub being built; every salt chooses independently of the others. */
	int choose(int salt, int n) {
		return (int) Math.floorMod(mix(hubSeed + salt * 0x9E3779B97F4A7C15L), (long) n);
	}

	double hash(int x, int y, int z, int salt) {
		return hash(seed, x, y, z, salt);
	}

	/** A number in [0, 1) from the world seed and a position, the same in every chunk. */
	static double hash(long seed, int x, int y, int z, int salt) {
		long h = mix(seed * 0x9E3779B97F4A7C15L + BlockPos.asLong(x, y, z) + salt * 0xC2B2AE3D27D4EB4FL);
		return (h >>> 11) * 0x1.0p-53;
	}

	static long mix(long h) {
		h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
		h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
		return h ^ (h >>> 31);
	}

	// ---- block states -----------------------------------------------------------------------------------------------

	static BlockState slab(Block block) {
		return block.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
	}

	static BlockState topSlab(Block block) {
		return block.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);
	}

	static BlockState stairs(Block block, Direction facing) {
		return block.defaultBlockState().setValue(StairBlock.FACING, facing);
	}

	/** Stairs upside down, their back towards {@code facing}: a bracket under an eave, or a step that carries snow. */
	static BlockState bracket(Block block, Direction facing) {
		return stairs(block, facing).setValue(StairBlock.HALF, Half.TOP);
	}

	static BlockState log(Block block) {
		return log(block, Direction.Axis.Y);
	}

	static BlockState log(Block block, Direction.Axis axis) {
		BlockState state = block.defaultBlockState();
		return state.hasProperty(RotatedPillarBlock.AXIS) ? state.setValue(RotatedPillarBlock.AXIS, axis) : state;
	}

	/** A trapdoor standing open against the block behind it, on the side {@code facing} looks away from. */
	static BlockState panel(Block trapdoor, Direction facing) {
		return trapdoor.defaultBlockState().setValue(TrapDoorBlock.FACING, facing).setValue(TrapDoorBlock.OPEN, true);
	}

	/** A sheet of awning cloth lying flat, in the stripe's colour. */
	BlockState cloth(int stripe) {
		BlockState sail = Paint.stripe(st.paint().sails(), stripe);
		return sail.hasProperty(BlockStateProperties.FACING) ? sail.setValue(BlockStateProperties.FACING, Direction.UP)
			: sail;
	}

	static BlockState girder(Direction.Axis axis) {
		BlockState state = AllBlocks.METAL_GIRDER.getDefaultState().setValue(GirderBlock.AXIS, axis)
			.setValue(BlockStateProperties.WATERLOGGED, false);
		return switch (axis) {
		case X -> state.setValue(GirderBlock.X, true);
		case Z -> state.setValue(GirderBlock.Z, true);
		case Y -> state.setValue(GirderBlock.TOP, true).setValue(GirderBlock.BOTTOM, true);
		};
	}

	static Direction direction(Dir d) {
		return switch (d) {
		case E -> Direction.EAST;
		case W -> Direction.WEST;
		case N -> Direction.NORTH;
		case S -> Direction.SOUTH;
		default -> throw new IllegalArgumentException("structures face straight track only: " + d);
		};
	}

	// ---- ground and paving ------------------------------------------------------------------------------------------

	/** Fills the column below {@code top} down to the ground, so buildings do not float. */
	void foundation(int x, int top, int z, BlockState state, int maxDepth) {
		if (!out.contains(x, z))
			return;
		for (int yy = top; yy >= Math.max(out.minY, top - maxDepth); yy--) {
			if (ChunkWriter.isGround(out.get(x, yy, z)))
				return;
			out.set(x, yy, z, state);
		}
	}

	/**
	 * Platform paving at {@code y} with a coloured edge along {@code edgeZ}, or both long sides if none given, and
	 * steps down at the ends of the rows behind the edge.
	 */
	void platform(int x0, int x1, int z0, int z1, int y, int edgeZ) {
		for (int z = z0; z <= z1; z++) {
			boolean edge = edgeZ == Integer.MIN_VALUE ? z == z0 || z == z1 : z == edgeZ;
			for (int x = x0; x <= x1; x++)
				put(x, y, z, edge ? st.floors().edge() : pave(x, y, z));
			if (!edge) {
				steps(x0 - 1, x0 - 1, z, z, y);
				steps(x1 + 1, x1 + 1, z, z, y);
			}
		}
	}

	/** Steps down from {@code y} to the lot: slabs round the box wherever nothing stands on the ground. */
	void steps(int x0, int x1, int z0, int z1, int y) {
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++)
				if (x == x0 || x == x1 || z == z0 || z == z1)
					putOnGround(x, y, z, slab(st.walls().step()));
	}

	/** The style's paving at a position. */
	BlockState pave(int x, int y, int z) {
		StationStyle.Floors floors = st.floors();
		return floors.pattern().second(x, z, hash(x, y, z, 41)) ? floors.paveB() : floors.paveA();
	}

	/** The style's floor at a position, laid in herringbone. */
	BlockState floor(int x, int y, int z) {
		StationStyle.Floors floors = st.floors();
		return Paving.HERRINGBONE.second(x, z, 0) ? floors.floorB() : floors.floorA();
	}

	// ---- walls ------------------------------------------------------------------------------------------------------

	/** Plain walls from {@code y + 1} to {@code y1} with corner posts, a floor at {@code y} and air inside. */
	void shell(int x0, int x1, int y, int y1, int z0, int z1) {
		facade(x0, x1, y, y1, z0, z1, 0);
	}

	/**
	 * The walls of a building dressed as the style has it: where they are at least four blocks high a plinth course
	 * of its masonry and a top course in its colour, piers every {@code bay} blocks along x about the middle of the
	 * long sides (none if 0), the listed courses in its banding; a floor at {@code y} and air inside. Windows and
	 * doors are cut in afterwards.
	 */
	void facade(int x0, int x1, int y, int y1, int z0, int z1, int bay, int... bands) {
		if (!out.overlaps(x0, z0, x1, z1))
			return;
		int mid = (x0 + x1) / 2;
		boolean tall = y1 - y >= 4;
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++) {
				boolean side = x == x0 || x == x1 || z == z0 || z == z1;
				boolean corner = (x == x0 || x == x1) && (z == z0 || z == z1);
				boolean pier = corner || bay > 0 && (z == z0 || z == z1) && isPier(x, mid, bay);
				put(x, y, z, side ? st.walls().base() : floor(x, y, z));
				for (int yy = y + 1; yy <= y1; yy++) {
					BlockState state = AIR;
					if (side && yy == y + 1 && tall)
						state = st.walls().base();
					else if (pier)
						state = st.walls().trim();
					else if (side && yy == y1 && tall)
						state = st.walls().accent();
					else if (side)
						state = contains(bands, yy) ? st.walls().band() : st.walls().wall();
					put(x, yy, z, state);
				}
			}
	}

	/** Whether a pier stands at {@code a} along a wall whose bays of {@code bay} blocks are centred on {@code mid}. */
	static boolean isPier(int a, int mid, int bay) {
		return Math.floorMod(a - mid - bay / 2, bay) == 0;
	}

	private static boolean contains(int[] values, int value) {
		for (int v : values)
			if (v == value)
				return true;
		return false;
	}

	/** A band of {@code state} round the walls of a box at {@code y}, between its corner posts. */
	void course(int x0, int x1, int z0, int z1, int y, BlockState state) {
		for (int x = x0 + 1; x < x1; x++) {
			put(x, y, z0, state);
			put(x, y, z1, state);
		}
		for (int z = z0 + 1; z < z1; z++) {
			put(x0, y, z, state);
			put(x1, y, z, state);
		}
	}

	/** A cornice round the box of a building's walls at {@code y}: brackets of the style's stone a block out. */
	void cornice(int x0, int x1, int z0, int z1, int y) {
		Block stone = st.walls().cornice();
		for (int x = x0 - 1; x <= x1 + 1; x++) {
			put(x, y, z0 - 1, bracket(stone, Direction.SOUTH));
			put(x, y, z1 + 1, bracket(stone, Direction.NORTH));
		}
		for (int z = z0; z <= z1; z++) {
			put(x0 - 1, y, z, bracket(stone, Direction.EAST));
			put(x1 + 1, y, z, bracket(stone, Direction.WEST));
		}
	}

	/**
	 * Windows in the wall along x at {@code z}: every position from x0 to x1 that is not a pier of the bays centred
	 * on {@code mid}.
	 */
	void glazeX(int x0, int x1, int z, int y0, int y1, int mid, int bay) {
		for (int x = x0; x <= x1; x++)
			if (!isPier(x, mid, bay))
				for (int yy = y0; yy <= y1; yy++)
					put(x, yy, z, st.walls().window());
	}

	/** Windows set into a wall along x at {@code z}, every {@code step} blocks. */
	void windowsX(int x0, int x1, int z, int y0, int y1, int step, BlockState pane) {
		for (int x = x0; x <= x1; x += step)
			for (int yy = y0; yy <= y1; yy++)
				put(x, yy, z, pane);
	}

	/**
	 * A window one block wide in a wall whose outside is towards {@code outward}, with the style's shutters open on
	 * the wall beside it; {@code (x, z)} is the wall block.
	 */
	void window(int x, int y0, int y1, int z, Direction outward) {
		Direction along = outward.getClockWise();
		for (int yy = y0; yy <= y1; yy++) {
			put(x, yy, z, st.walls().window());
			if (st.dress().shutter() != null)
				for (int side : new int[] { -1, 1 })
					put(x + outward.getStepX() + side * along.getStepX(), yy, z + outward.getStepZ() + side * along
						.getStepZ(), panel(st.dress().shutter(), outward));
		}
	}

	/**
	 * A box of flowers under a window: a shelf on the wall with a potted plant on it, at (x, y, z) in front of the
	 * window's lowest block; dry and frozen places put none.
	 */
	void windowBox(int x, int y, int z, Direction outward, int k) {
		if (decay > 0 || st.garden().hedge() == null)
			return;
		put(x, y - 1, z, st.wood().trapdoor().defaultBlockState().setValue(TrapDoorBlock.FACING, outward).setValue(
			TrapDoorBlock.HALF, Half.TOP));
		pot(x, y, z, k);
	}

	/**
	 * A chimney stack of the style's masonry from y0 to y1, with a fire in its pot that smokes while people live
	 * there.
	 */
	void chimney(int x, int y0, int y1, int z) {
		for (int yy = y0; yy <= y1; yy++)
			put(x, yy, z, st.walls().base());
		if (decay > 0)
			return;
		put(x, y1 + 1, z, Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, true));
		for (Direction side : Direction.Plane.HORIZONTAL)
			if (isFree(x + side.getStepX(), y1 + 1, z + side.getStepZ()))
				put(x + side.getStepX(), y1 + 1, z + side.getStepZ(), panel(Blocks.IRON_TRAPDOOR, side));
	}

	// ---- roofs ------------------------------------------------------------------------------------------------------

	/** The roof's covering on a slope that climbs towards {@code ascent}. */
	static BlockState tile(Roof roof, Direction ascent) {
		return switch (roof.lay()) {
		case SLOPED -> stairs(roof.stairs(), ascent);
		case SNOWED -> bracket(roof.stairs(), ascent);
		case STEPPED -> roof.block();
		};
	}

	/** The roof's covering along a ridge or on a flat. */
	static BlockState ridge(Roof roof) {
		return roof.lay() == Lay.SLOPED ? slab(roof.slab()) : roof.block();
	}

	/**
	 * A pitched roof over the box from {@code y}: it climbs from the two long sides to a ridge, and the two short
	 * ends are closed with {@code gableFill}.
	 */
	void gable(int x0, int x1, int z0, int z1, int y, Roof roof, BlockState gableFill) {
		boolean ridgeAlongX = x1 - x0 >= z1 - z0;
		int width = ridgeAlongX ? z1 - z0 : x1 - x0;
		for (int k = 0; k <= width / 2; k++) {
			int yy = y + k;
			boolean middle = 2 * k == width;
			if (ridgeAlongX) {
				for (int x = x0; x <= x1; x++) {
					put(x, yy, z0 + k, middle ? ridge(roof) : tile(roof, Direction.SOUTH));
					if (!middle)
						put(x, yy, z1 - k, tile(roof, Direction.NORTH));
				}
				for (int z = z0 + k + 1; z <= z1 - k - 1; z++) {
					put(x0 + 1, yy, z, gableFill);
					put(x1 - 1, yy, z, gableFill);
				}
			} else {
				for (int z = z0; z <= z1; z++) {
					put(x0 + k, yy, z, middle ? ridge(roof) : tile(roof, Direction.EAST));
					if (!middle)
						put(x1 - k, yy, z, tile(roof, Direction.WEST));
				}
				for (int x = x0 + k + 1; x <= x1 - k - 1; x++) {
					put(x, yy, z0 + 1, gableFill);
					put(x, yy, z1 - 1, gableFill);
				}
			}
		}
	}

	/** The height of a gable roof over the box above its eaves, at its ridge. */
	static int gableRise(int x0, int x1, int z0, int z1) {
		return (x1 - x0 >= z1 - z0 ? z1 - z0 : x1 - x0) / 2;
	}

	/**
	 * A hipped roof climbing from all four sides, at most {@code courses} high; what is left open at the top is
	 * covered flat with {@code cap}.
	 */
	void hip(int x0, int x1, int z0, int z1, int y, Roof roof, BlockState cap, int courses) {
		for (int k = 0; x0 + k <= x1 - k && z0 + k <= z1 - k; k++) {
			int yy = y + k;
			if (k == courses || x1 - x0 - 2 * k <= 1 || z1 - z0 - 2 * k <= 1) {
				for (int x = x0 + k; x <= x1 - k; x++)
					for (int z = z0 + k; z <= z1 - k; z++)
						put(x, yy, z, cap);
				return;
			}
			for (int x = x0 + k; x <= x1 - k; x++) {
				put(x, yy, z0 + k, tile(roof, Direction.SOUTH));
				put(x, yy, z1 - k, tile(roof, Direction.NORTH));
			}
			for (int z = z0 + k + 1; z <= z1 - k - 1; z++) {
				put(x0 + k, yy, z, tile(roof, Direction.EAST));
				put(x1 - k, yy, z, tile(roof, Direction.WEST));
			}
		}
	}

	/** A hipped roof to its top, where the roof's own covering closes it. */
	void hip(int x0, int x1, int z0, int z1, int y, Roof roof) {
		hip(x0, x1, z0, z1, y, roof, roof.block(), Integer.MAX_VALUE);
	}

	/** A hipped roof capped with the roof's ridge. */
	void pyramid(int x0, int x1, int z0, int z1, int y, Roof roof) {
		hip(x0, x1, z0, z1, y, roof, ridge(roof), Integer.MAX_VALUE);
	}

	/**
	 * A dormer standing on a roof's course at (x, y, z), where the roof climbs towards {@code ascent}: a window between
	 * two posts under a little flat roof that runs back into the slope.
	 */
	void dormer(int x, int y, int z, Direction ascent, Roof roof) {
		Direction along = ascent.getClockWise();
		for (int side = -1; side <= 1; side++) {
			int sx = x + side * along.getStepX(), sz = z + side * along.getStepZ();
			for (int yy = y + 1; yy <= y + 2; yy++)
				put(sx, yy, sz, side == 0 ? st.walls().window() : st.walls().trim());
			for (int back = 0; back <= 2; back++)
				put(sx + back * ascent.getStepX(), y + 3, sz + back * ascent.getStepZ(), ridge(roof));
			if (side != 0)
				put(sx + ascent.getStepX(), y + 2, sz + ascent.getStepZ(), st.walls().trim());
		}
		put(x + ascent.getStepX(), y + 1, z + ascent.getStepZ(), AIR);
		put(x + ascent.getStepX(), y + 2, z + ascent.getStepZ(), AIR);
		put(x + 2 * ascent.getStepX(), y + 2, z + 2 * ascent.getStepZ(), AIR);
	}

	/**
	 * A square tower from {@code y} up {@code height} blocks with a band of the style's colour, windows near the top
	 * and a spire of the style's spire roof. One standing on the ground walls off a part of the rooms beside it, which
	 * is lit so monsters do not spawn there.
	 */
	void tower(int x0, int x1, int z0, int z1, int y, int height, boolean onGround) {
		int top = y + height;
		if (onGround)
			for (int x = x0; x <= x1; x++)
				for (int z = z0; z <= z1; z++)
					put(x, y, z, x == x0 || x == x1 || z == z0 || z == z1 ? st.walls().base() : floor(x, y, z));
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++) {
				boolean side = x == x0 || x == x1 || z == z0 || z == z1;
				boolean corner = (x == x0 || x == x1) && (z == z0 || z == z1);
				if (side)
					for (int yy = y + 1; yy <= top; yy++)
						put(x, yy, z, corner ? st.walls().trim() : yy == top ? st.walls().accent() : yy == top - 5
							? st.walls().band() : st.walls().wall());
			}
		int mx = (x0 + x1) / 2;
		int mz = (z0 + z1) / 2;
		for (int yy = top - 4; yy <= top - 2; yy++) {
			put(mx, yy, z0, st.walls().window());
			put(mx, yy, z1, st.walls().window());
			put(x0, yy, mz, st.walls().window());
			put(x1, yy, mz, st.walls().window());
		}
		cornice(x0, x1, z0, z1, top + 1);
		hip(x0, x1, z0, z1, top + 1, st.spire());
		put(mx, top + 1 + (x1 - x0) / 2 + 1, mz, Blocks.LIGHTNING_ROD.defaultBlockState());
		if (onGround)
			for (int yy = y + 1; yy < top; yy += 6)
				for (int[] spot : new int[][] { { x0 + 1, z0 + 1 }, { x1 - 1, z0 + 1 }, { x0 + 1, z1 - 1 },
					{ x1 - 1, z1 - 1 }, { mx, mz } })
					light(spot[0], yy, spot[1]);
	}

	// ---- cloth ------------------------------------------------------------------------------------------------------

	/**
	 * An awning in the station's two colours over the wall blocks from {@code from} to {@code to} along the wall, at
	 * {@code y}, reaching {@code depth} blocks out from the wall block row at {@code line}; its stripes run outwards.
	 * {@code outward} is the way the wall looks.
	 */
	void awning(int from, int to, int y, int line, Direction outward, int depth) {
		boolean alongX = outward.getAxis() == Direction.Axis.Z;
		for (int a = from; a <= to; a++)
			for (int d = 1; d <= depth; d++) {
				int x = alongX ? a : line + d * outward.getStepX();
				int z = alongX ? line + d * outward.getStepZ() : a;
				put(x, y, z, cloth(a - from));
			}
	}

	/**
	 * A market stall three blocks wide and two deep under a striped awning, its counter towards {@code front}: fruit,
	 * hay and barrels, books, or flowers and a composter, by {@code goods}.
	 */
	void stall(int x, int y, int z, Direction front, int goods) {
		Direction along = front.getClockWise();
		Direction back = front.getOpposite();
		BlockState[][] wares = { { Blocks.MELON.defaultBlockState(), Blocks.PUMPKIN.defaultBlockState() }, {
			Blocks.HAY_BLOCK.defaultBlockState(), Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING,
				Direction.UP) }, { Blocks.BOOKSHELF.defaultBlockState(), Blocks.BOOKSHELF.defaultBlockState() }, {
					Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, front), Blocks.COMPOSTER
						.defaultBlockState() } };
		BlockState[] ware = wares[Math.floorMod(goods, wares.length)];
		for (int side = -1; side <= 1; side++) {
			int sx = x + side * along.getStepX(), sz = z + side * along.getStepZ();
			if (side == 0) {
				put(sx, y + 1, sz, st.wood().planks().defaultBlockState());
				put(sx, y + 2, sz, decay > 0 ? AIR : Blocks.LANTERN.defaultBlockState());
			} else
				for (int yy = y + 1; yy <= y + 2; yy++)
					put(sx, yy, sz, st.wood().fence().defaultBlockState());
			int bx = sx + back.getStepX(), bz = sz + back.getStepZ();
			put(bx, y + 1, bz, ware[Math.floorMod(side, 2)]);
			if (side != 0)
				put(bx, y + 2, bz, ware[Math.floorMod(side + goods, 2)]);
			else
				pot(bx, y + 2, bz, goods);
			for (int d = -1; d <= 1; d++)
				put(sx + d * front.getStepX(), y + 3, sz + d * front.getStepZ(), cloth(side));
		}
	}

	// ---- boards and clocks ------------------------------------------------------------------------------------------

	/** A Create station on the track, born with its name. */
	void station(HubPlan.StationSpot spot) {
		BlockPos pos = Structures.pos(spot);
		out.set(pos.getX(), pos.getY(), pos.getZ(), AllBlocks.TRACK_STATION.getDefaultState()
			.setValue(BlockStateProperties.WATERLOGGED, false));
		CompoundTag tag = new CompoundTag();
		tag.putString("id", BlockEntityType.getKey(AllBlockEntityTypes.TRACK_STATION.get()).toString());
		tag.put("TargetTrack", NbtUtils.writeBlockPos(new BlockPos(0, 0, spot.targetDz())));
		tag.putBoolean("TargetDirection", !spot.reversed());
		// Create reads this when it first puts the station on the graph, so the station is born with its name
		CompoundTag migrate = new CompoundTag();
		migrate.putString("Name", spot.name());
		tag.put("Migrate", migrate);
		out.setBlockEntity(pos, tag);
	}

	/**
	 * A Create display board facing {@code facing}, {@code width} by {@code height} blocks, whose top left block as a
	 * reader sees it is {@code topLeft}. Its first line shows {@code title} in glowing orange and display links fill
	 * the rest. It runs on the station's power, without rotation.
	 */
	void board(BlockPos topLeft, Direction facing, int width, int height, Component title) {
		Direction along = facing.getCounterClockWise();
		String id = BlockEntityType.getKey(AllBlockEntityTypes.FLAP_DISPLAY.get()).toString();
		for (int col = 0; col < width; col++)
			for (int row = 0; row < height; row++) {
				BlockPos pos = topLeft.relative(along, col).below(row);
				if (!out.contains(pos.getX(), pos.getY(), pos.getZ()))
					continue;
				out.set(pos.getX(), pos.getY(), pos.getZ(), AllBlocks.DISPLAY_BOARD.getDefaultState()
					.setValue(BlockStateProperties.HORIZONTAL_FACING, facing)
					.setValue(FlapDisplayBlock.UP, row > 0)
					.setValue(FlapDisplayBlock.DOWN, row < height - 1)
					.setValue(BlockStateProperties.WATERLOGGED, false));
				CompoundTag tag = new CompoundTag();
				tag.putString("id", id);
				tag.putBoolean(CreateRailgen.STATION_POWERED_BOARD, true);
				if (col == 0 && row == 0)
					boardController(tag, width, height, title);
				out.setBlockEntity(pos, tag);
			}
	}

	/** What a board's controller saves once it has found its size: the size and the lines, the first a title. */
	private void boardController(CompoundTag tag, int width, int height, Component title) {
		tag.putBoolean("Controller", true);
		tag.putInt("XSize", width);
		tag.putInt("YSize", height);
		// FlapDisplayBlockEntity.getMaxCharCount
		int chars = (int) ((width * 16f - 2f) / 3.5f);
		for (int line = 0; line < 2 * height; line++) {
			FlapDisplayLayout layout = new FlapDisplayLayout(chars);
			if (line == 0)
				layout.getSections().getFirst().setText(title);
			tag.put("Display" + line, layout.write(out.level.registryAccess()));
		}
		NBTHelper.putMarker(tag, "CustomLine0");
		NBTHelper.putMarker(tag, "GlowingLine0");
		NBTHelper.writeEnum(tag, "Dye0", DyeColor.ORANGE);
	}

	/**
	 * A display link on the top or bottom face of a station block, listing the trains due at the stations matching
	 * {@code filter} on the board whose top left block is {@code board}, below its title. A filter ending in " *"
	 * covers all tracks of a station and adds a platform column.
	 */
	void displayLink(HubPlan.StationSpot spot, boolean below, BlockPos board, String filter) {
		BlockPos link = below ? Structures.pos(spot).below() : Structures.pos(spot).above();
		if (!out.contains(link.getX(), link.getY(), link.getZ()))
			return;
		out.set(link.getX(), link.getY(), link.getZ(), AllBlocks.DISPLAY_LINK.getDefaultState()
			.setValue(BlockStateProperties.FACING, below ? Direction.DOWN : Direction.UP));
		ResourceLocation summary = CreateBuiltInRegistries.DISPLAY_SOURCE.getKey(AllDisplaySources.STATION_SUMMARY.get());
		CompoundTag source = new CompoundTag();
		source.putString("Id", summary.toString());
		source.putString("Filter", filter);
		source.putInt("NameColumn", 50);
		source.putInt("PlatformColumn", 3);
		CompoundTag tag = new CompoundTag();
		tag.putString("id", BlockEntityType.getKey(AllBlockEntityTypes.DISPLAY_LINK.get()).toString());
		tag.put("TargetOffset", NbtUtils.writeBlockPos(board.subtract(link)));
		tag.putInt("TargetLine", 1);
		tag.put("Source", source);
		out.setBlockEntity(link, tag);
	}

	/** A clock in an item frame on the wall behind (x, y, z), facing {@code facing}; it shows the time of day. */
	void clock(int x, int y, int z, Direction facing) {
		if (decay > 0 || !isFree(x, y, z))
			return;
		ItemFrame frame = new ItemFrame(out.level.getLevel(), new BlockPos(x, y, z), facing);
		frame.setSilent(true);
		frame.setItem(new ItemStack(Items.CLOCK), false);
		frame.setSilent(false);
		out.level.addFreshEntity(frame);
	}

	// ---- signs and banners ------------------------------------------------------------------------------------------

	/** A text every player reads in their own language, with the English for those whose game does not know it. */
	static Component text(String key, Object... args) {
		return Chat.tr(key, args);
	}

	static Component plain(String text) {
		return Component.literal(text);
	}

	/** A sign with one line of text in the middle. */
	void label(int x, int y, int z, Direction facing, Component line) {
		sign(x, y, z, facing, plain(""), line);
	}

	/** A board naming the station, with an optional line below such as the tracks beside a platform. */
	void nameBoard(int x, int y, int z, Direction facing, String name, Component extra) {
		List<String> lines = wrap(name);
		Component none = plain("");
		Component first = plain(lines.get(0));
		if (extra == null)
			sign(x, y, z, facing, none, first, lines.size() > 1 ? plain(lines.get(1)) : none, none);
		else if (lines.size() == 1)
			sign(x, y, z, facing, none, first, extra, none);
		else
			sign(x, y, z, facing, first, plain(lines.get(1)), none, extra);
	}

	/** Splits text at spaces into at most two lines that fit on a sign. */
	static List<String> wrap(String text) {
		List<String> lines = new ArrayList<>();
		StringBuilder line = new StringBuilder();
		for (String word : text.split(" ")) {
			if (line.length() > 0 && line.length() + 1 + word.length() > SIGN_LINE) {
				lines.add(line.toString());
				line.setLength(0);
			}
			if (line.length() > 0)
				line.append(' ');
			line.append(word);
		}
		lines.add(line.toString());
		if (lines.size() > 2)
			return List.of(lines.get(0), String.join(" ", lines.subList(1, lines.size())));
		return lines;
	}

	/** A waxed wall sign in the station's wood, attached to the block behind it; light text on dark wood. */
	void sign(int x, int y, int z, Direction facing, Component... lines) {
		if (!supported(x, y, z, facing.getOpposite()))
			return;
		Block block = st.wood().wallSign();
		put(x, y, z, block.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, facing));
		if (!out.contains(x, y, z) || !out.get(x, y, z).is(block))
			return;
		boolean light = st.wood().lightText();
		CompoundTag tag = new CompoundTag();
		tag.putString("id", "minecraft:sign");
		tag.put("front_text", signText(lines, light));
		tag.put("back_text", signText(new Component[0], light));
		tag.putBoolean("is_waxed", true);
		out.setBlockEntity(new BlockPos(x, y, z), tag);
	}

	private CompoundTag signText(Component[] lines, boolean light) {
		ListTag messages = new ListTag();
		for (int i = 0; i < 4; i++)
			messages.add(StringTag.valueOf(Component.Serializer.toJson(i < lines.length ? lines[i] : plain(""), out.level
				.registryAccess())));
		CompoundTag text = new CompoundTag();
		text.put("messages", messages);
		text.putString("color", light ? "white" : "black");
		text.putBoolean("has_glowing_text", light);
		return text;
	}

	/** A wall banner in the station's colours and design. */
	void banner(int x, int y, int z, Direction facing) {
		if (!supported(x, y, z, facing.getOpposite()))
			return;
		Block block = st.dress().banner();
		put(x, y, z, block.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, facing));
		bannerDesign(x, y, z, block);
	}

	/** The station's banner flying from a staff on top of the block below. */
	void flag(int x, int y, int z) {
		if (decay > 0)
			return;
		Block block = BannerBlock.byColor(((AbstractBannerBlock) st.dress().banner()).getColor());
		put(x, y, z, block.defaultBlockState().setValue(BannerBlock.ROTATION, (int) (hash(x, y, z, 53) * 16)));
		bannerDesign(x, y, z, block);
	}

	private void bannerDesign(int x, int y, int z, Block block) {
		if (!out.contains(x, y, z) || !out.get(x, y, z).is(block))
			return;
		ListTag patterns = new ListTag();
		for (StationStyle.BannerLayer layer : st.dress().bannerLayers()) {
			CompoundTag tag = new CompoundTag();
			tag.putString("pattern", layer.pattern());
			tag.putString("color", layer.color().getName());
			patterns.add(tag);
		}
		CompoundTag tag = new CompoundTag();
		tag.putString("id", "minecraft:banner");
		tag.put("patterns", patterns);
		out.setBlockEntity(new BlockPos(x, y, z), tag);
	}

	// ---- furnishings ------------------------------------------------------------------------------------------------

	/** A lamp post in the style: a three-block post with a lamp on top; a weathered one ends where it broke. */
	void lamp(int x, int y, int z) {
		boolean broken = decay > 0 && chance(x, y, z, 51, 0.5 * decay);
		for (int yy = y; yy <= y + 2; yy++) {
			if (broken && yy > y + (int) (hash(x, y, z, 52) * 3))
				return;
			put(x, yy, z, st.dress().lampPost());
		}
		put(x, y + 3, z, st.dress().lampHead());
	}

	/** A ladder on the block behind it; left out where that block has fallen. */
	void ladder(int x, int y, int z, Direction facing) {
		if (supported(x, y, z, facing.getOpposite()))
			put(x, y, z, Blocks.LADDER.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, facing));
	}

	/** An invisible light source in an empty space. */
	void light(int x, int y, int z) {
		if (isFree(x, y, z))
			out.set(x, y, z, Blocks.LIGHT.defaultBlockState());
	}

	void seat(int x, int y, int z) {
		put(x, y, z, st.paint().seat().defaultBlockState());
	}

	void bin(int x, int y, int z) {
		put(x, y, z, Blocks.CAULDRON.defaultBlockState());
	}

	/** A potted plant of the style; an abandoned place keeps the pot and a dead bush at most. */
	void pot(int x, int y, int z, int k) {
		List<Block> pots = st.garden().pots();
		Block pot = decay > 0 ? Blocks.POTTED_DEAD_BUSH : pots.get(Math.floorMod(k, pots.size()));
		put(x, y, z, pot.defaultBlockState());
	}

	/** A raised bed of the style's soil and flowers along x at {@code z}; no flower where the soil has gone. */
	void flowerBed(int x0, int x1, int z, int y) {
		for (int x = x0; x <= x1; x++) {
			put(x, y, z, st.garden().soil());
			if (out.contains(x, y, z) && !out.get(x, y, z).isAir())
				put(x, y + 1, z, pick(x, y, z, 13, st.garden().flowers()));
		}
	}

	/** A planter on the paving: a block of the style's hedge, or a potted plant where no hedge grows. */
	void planter(int x, int y, int z, int k) {
		if (st.garden().hedge() != null && decay <= 0)
			put(x, y, z, st.garden().hedge());
		else
			pot(x, y, z, k);
	}

	/** A clipped hedge along the box's outline at {@code y}, or a fence where no hedge grows; gaps where it died. */
	void hedge(int x0, int x1, int z0, int z1, int y) {
		BlockState hedge = st.garden().hedge() != null ? st.garden().hedge() : st.wood().fence().defaultBlockState();
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++)
				if ((x == x0 || x == x1 || z == z0 || z == z1) && !(decay > 0 && chance(x, y, z, 54, 0.4 * decay)))
					putOnGround(x, y, z, hedge);
	}

	/** A small tree in the style's wood and leaves, or a lamp where none grows: a trunk with a round crown. */
	void tree(int x, int y, int z) {
		BlockState leaves = st.garden().hedge();
		if (leaves == null) {
			lamp(x, y, z);
			return;
		}
		int height = 3 + (int) (hash(x, y, z, 55) * 2);
		for (int dx = -2; dx <= 2; dx++)
			for (int dz = -2; dz <= 2; dz++)
				for (int dy = -1; dy <= 2; dy++) {
					int round = dx * dx + dz * dz + (dy > 0 ? 2 * dy * dy : 0);
					if (round <= 4 + (int) (hash(x + dx, y + dy, z + dz, 56) * 2)
						&& isFree(x + dx, y + height + dy, z + dz))
						put(x + dx, y + height + dy, z + dz, leaves);
				}
		for (int yy = y; yy <= y + height; yy++)
			put(x, yy, z, log(st.wood().log()));
	}

	/** A lantern hanging on a chain of {@code length} blocks from {@code top} down. */
	void chandelier(int x, int top, int z, int length) {
		if (decay > 0)
			return;
		for (int k = 0; k < length; k++)
			put(x, top - k, z, Blocks.CHAIN.defaultBlockState());
		lantern(x, top - length, z);
	}

	void table(int x, int y, int z) {
		put(x, y, z, st.wood().fence().defaultBlockState());
		put(x, y + 1, z, st.wood().pressurePlate().defaultBlockState());
	}

	/** A chair beside a table: stairs with their back away from it. */
	void chair(int x, int y, int z, Direction toTable) {
		put(x, y, z, stairs(st.wood().stairs(), toTable.getOpposite()));
	}

	/** A counter along x at {@code z} with glazed ticket windows and a sign, served from the far side. */
	void ticketCounter(int x0, int x1, int z, int y, Direction facing) {
		for (int x = x0; x <= x1; x++) {
			put(x, y + 1, z, st.wood().planks().defaultBlockState());
			put(x, y + 2, z, (x - x0) % 2 == 0 ? Blocks.GLASS_PANE.defaultBlockState() : AIR);
			put(x, y + 3, z, st.walls().trim());
		}
		if (decay <= 0)
			put(x0 + 1, y + 2, z, Materials.create("desk_bell", Blocks.AIR).defaultBlockState());
		label((x0 + x1) / 2, y + 3, z + facing.getStepZ(), facing, text("railgen.sign.tickets"));
	}

	/** A door in the style's joinery; a weathered doorway may have lost it, and has where its sill is gone. */
	void door(int x, int y, int z, Direction facing) {
		if (decay > 0 && (chance(x, y, z, 5, 0.5 * decay) || gone(x, y, z) || gone(x, y + 1, z) || out.contains(x, y, z)
			&& out.get(x, y - 1, z).isAir())) {
			put(x, y, z, AIR);
			put(x, y + 1, z, AIR);
			return;
		}
		BlockState lower = st.dress().door().defaultBlockState().setValue(DoorBlock.FACING, facing);
		out.set(x, y, z, lower.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
		out.set(x, y + 1, z, lower.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
	}

	void lantern(int x, int y, int z) {
		if (supported(x, y, z, Direction.UP))
			put(x, y, z, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
	}

	/** Whether a lantern can hang under the block: its underside holds the lantern's middle. */
	static boolean holdsLantern(BlockState above) {
		return above.isFaceSturdy(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, Direction.DOWN, SupportType.CENTER);
	}

	void chest(int x, int y, int z, Direction facing, ResourceLocation loot) {
		out.set(x, y, z, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, facing));
		lootTag(x, y, z, "minecraft:chest", loot);
	}

	void barrel(int x, int y, int z, ResourceLocation loot) {
		barrel(x, y, z);
		lootTag(x, y, z, "minecraft:barrel", loot);
	}

	/** An empty barrel, for stock that is only for show. */
	void barrel(int x, int y, int z) {
		out.set(x, y, z, Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.UP));
	}

	private void lootTag(int x, int y, int z, String type, ResourceLocation loot) {
		CompoundTag tag = new CompoundTag();
		tag.putString("id", type);
		tag.putString("LootTable", loot.toString());
		tag.putLong("LootTableSeed", seed ^ BlockPos.asLong(x, y, z) * 0x9E3779B97F4A7C15L);
		out.setBlockEntity(new BlockPos(x, y, z), tag);
	}

	// ---- abandonment ------------------------------------------------------------------------------------------------

	/**
	 * What lies and grows in an abandoned building over the box with its floor at {@code floor}: rubble of its own
	 * masonry where the walls came down, moss and weeds on floors open to the sky, cobwebs in the corners that still
	 * have a roof, and creepers down the outside of walls that stand, except where it is too dry for them.
	 */
	void overgrow(int x0, int x1, int z0, int z1, int floor, int top) {
		if (collapse == null)
			return;
		boolean dry = st.garden().dry();
		List<BlockState> rubble = List.of(st.walls().wall(), st.walls().base(), slab(st.walls().step()), slab(st.roof()
			.slab()), Blocks.COBBLESTONE.defaultBlockState(), Blocks.COARSE_DIRT.defaultBlockState());
		for (int x = x0 - 1; x <= x1 + 1; x++)
			for (int z = z0 - 1; z <= z1 + 1; z++) {
				if (!isFree(x, floor + 1, z) || !ChunkWriter.isGround(out.get(x, floor, z)))
					continue;
				double keep = collapse.keep(x, z);
				boolean inside = x > x0 && x < x1 && z > z0 && z < z1;
				if (keep < 1 && chance(x, floor, z, 61, 0.55 * (1.2 - keep))) {
					out.set(x, floor + 1, z, pick(x, floor, z, 62, rubble));
					if (keep < 0.5 && chance(x, floor, z, 63, 0.3) && isFree(x, floor + 2, z))
						out.set(x, floor + 2, z, slab(st.walls().step()));
				} else if (keep < 1 && !dry && chance(x, floor, z, 64, 0.35)) {
					BlockState weed = (chance(x, floor, z, 65, 0.6) ? Blocks.MOSS_CARPET : Blocks.SHORT_GRASS)
						.defaultBlockState();
					// moss grows on any floor, grass only on soil
					if (weed.canSurvive(out.level, new BlockPos(x, floor + 1, z)))
						out.set(x, floor + 1, z, weed);
				} else if (inside && keep >= 1 && (x == x0 + 1 || x == x1 - 1) && (z == z0 + 1 || z == z1 - 1))
					out.set(x, top - 1 > floor + 1 && isFree(x, top - 1, z) ? top - 1 : floor + 1, z, Blocks.COBWEB
						.defaultBlockState());
			}
		if (dry)
			return;
		for (int x = x0; x <= x1; x++) {
			creeper(x, z0 - 1, floor, top, Direction.SOUTH);
			creeper(x, z1 + 1, floor, top, Direction.NORTH);
		}
		for (int z = z0; z <= z1; z++) {
			creeper(x0 - 1, z, floor, top, Direction.EAST);
			creeper(x1 + 1, z, floor, top, Direction.WEST);
		}
	}

	/**
	 * A creeper down the face of the wall that stands towards {@code toWall} of the column, from as high as that wall
	 * still stands; a creeper grows only where its wall is in the same chunk.
	 */
	private void creeper(int x, int z, int floor, int top, Direction toWall) {
		int wx = x + toWall.getStepX(), wz = z + toWall.getStepZ();
		if (!chance(x, floor, z, 66, 0.22) || !out.contains(wx, wz))
			return;
		int yy = top;
		while (yy > floor + 1 && !isSturdy(wx, yy, wz, toWall.getOpposite()))
			yy--;
		BlockState vine = Blocks.VINE.defaultBlockState().setValue(VineBlock.getPropertyForFace(toWall), true);
		for (int end = yy - 2 - (int) (hash(x, floor, z, 67) * (top - floor)); yy > Math.max(floor + 1, end)
			&& isFree(x, yy, z) && isSturdy(wx, yy, wz, toWall.getOpposite()); yy--)
			out.set(x, yy, z, vine);
	}

	private boolean isSturdy(int x, int y, int z, Direction face) {
		return out.get(x, y, z).isFaceSturdy(out.level, new BlockPos(x, y, z), face);
	}
}
