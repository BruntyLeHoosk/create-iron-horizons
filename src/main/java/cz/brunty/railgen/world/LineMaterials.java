package cz.brunty.railgen.world;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.decoration.girder.GirderBlock;

import java.util.Locale;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;

/** The blocks of the line and its earthworks, looked up once, and how they follow from the terrain they replace. */
final class LineMaterials {

	static final BlockState AIR = Blocks.AIR.defaultBlockState();
	static final BlockState BALLAST = Blocks.GRAVEL.defaultBlockState();
	static final BlockState BED_SLAB = Blocks.ANDESITE_SLAB.defaultBlockState();
	static final BlockState TUFF = Blocks.TUFF.defaultBlockState();
	static final BlockState TUFF_SLAB = Blocks.TUFF_SLAB.defaultBlockState();
	static final BlockState EARTH = Blocks.COARSE_DIRT.defaultBlockState();
	static final BlockState DIRT = Blocks.DIRT.defaultBlockState();
	static final BlockState PATH = Blocks.DIRT_PATH.defaultBlockState();
	static final BlockState RUBBLE = Blocks.COBBLESTONE.defaultBlockState();
	static final BlockState SANDSTONE = Blocks.SANDSTONE.defaultBlockState();
	static final BlockState RED_SANDSTONE = Blocks.RED_SANDSTONE.defaultBlockState();
	static final BlockState SNOW = Blocks.SNOW.defaultBlockState();
	static final BlockState SNOW_BLOCK = Blocks.SNOW_BLOCK.defaultBlockState();

	static final BlockState DECK = Palette.state("create:polished_cut_andesite", Blocks.POLISHED_ANDESITE);
	static final BlockState DECK_SLAB = Palette.state("create:polished_cut_andesite_slab", Blocks.SMOOTH_STONE_SLAB);
	static final BlockState DECK_EDGE = DECK_SLAB.setValue(SlabBlock.TYPE, SlabType.TOP);
	static final BlockState DECK_WALL = Palette.state("create:polished_cut_andesite_wall", Blocks.ANDESITE_WALL);
	static final BlockState BARS = Palette.state("create:andesite_bars", Blocks.IRON_BARS);
	static final BlockState CASING = AllBlocks.ANDESITE_CASING.getDefaultState();
	static final BlockState IRON = Palette.state("create:industrial_iron_block", Blocks.IRON_BLOCK);
	static final BlockState LAMP = Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true);
	static final BlockState LAMP_STANDING = Blocks.LANTERN.defaultBlockState();
	static final BlockState SIGNAL = Blocks.WAXED_OXIDIZED_COPPER_BULB.defaultBlockState()
		.setValue(BlockStateProperties.LIT, true);
	static final BlockState SIGNAL_POST = Blocks.ANDESITE_WALL.defaultBlockState();
	static final BlockState MILE_CAP = Blocks.SMOOTH_QUARTZ_SLAB.defaultBlockState();

	/**
	 * Masonry of a stretch of line: its tunnels, viaducts and walls share it. The accent draws arch rings and
	 * copings, the varied block breaks up large faces.
	 */
	record Stone(BlockState block, BlockState wall, BlockState slab, BlockState stairs, BlockState accent,
		BlockState varied) {
	}

	/** Timber of a stretch of line: a trestle and the fences along the line share it. */
	record Timber(BlockState planks, BlockState slab, BlockState log, BlockState fence) {

		/** The log lying along a horizontal axis, or standing for null; masonry in its place lies every way alike. */
		BlockState beam(Direction.Axis axis) {
			return log.hasProperty(RotatedPillarBlock.AXIS)
				? log.setValue(RotatedPillarBlock.AXIS, axis == null ? Direction.Axis.Y : axis) : log;
		}
	}

	/**
	 * The dressed stone of the bridges of a masonry: their string courses, the rings of their arches and the caps of
	 * their piers, lighter than the masonry or set off against it.
	 */
	record Dressing(BlockState block, BlockState stairs) {
	}

	private static final Stone[] STONE = new Stone[Tones.Masonry.values().length];
	private static final Dressing[] DRESSING = new Dressing[Tones.Masonry.values().length];
	private static final Timber[] TIMBER = new Timber[Tones.Wood.values().length];

	static {
		for (Tones.Masonry masonry : Tones.Masonry.values())
			STONE[masonry.ordinal()] = switch (masonry) {
			case STONE_BRICK -> vanilla("stone_brick", "stone_bricks", "chiseled_stone_bricks", "cracked_stone_bricks");
			case MOSSY -> vanilla("mossy_stone_brick", "mossy_stone_bricks", "chiseled_stone_bricks", "stone_bricks");
			case BRICK -> vanilla("brick", "bricks", "smooth_stone", "bricks");
			case MUD -> vanilla("mud_brick", "mud_bricks", "packed_mud", "mud_bricks");
			case SANDSTONE -> new Stone(Blocks.CUT_SANDSTONE.defaultBlockState(), Blocks.SANDSTONE_WALL.defaultBlockState(),
				Blocks.CUT_SANDSTONE_SLAB.defaultBlockState(), Blocks.SANDSTONE_STAIRS.defaultBlockState(),
				Blocks.CHISELED_SANDSTONE.defaultBlockState(), Blocks.SMOOTH_SANDSTONE.defaultBlockState());
			case RED_SANDSTONE -> new Stone(Blocks.CUT_RED_SANDSTONE.defaultBlockState(),
				Blocks.RED_SANDSTONE_WALL.defaultBlockState(), Blocks.CUT_RED_SANDSTONE_SLAB.defaultBlockState(),
				Blocks.RED_SANDSTONE_STAIRS.defaultBlockState(), Blocks.CHISELED_RED_SANDSTONE.defaultBlockState(),
				Blocks.SMOOTH_RED_SANDSTONE.defaultBlockState());
			default -> cut(masonry.name().toLowerCase(Locale.ROOT));
			};
		for (Tones.Masonry masonry : Tones.Masonry.values())
			DRESSING[masonry.ordinal()] = switch (masonry) {
			case SANDSTONE, MUD -> dressing("minecraft:smooth_sandstone");
			case RED_SANDSTONE -> dressing("minecraft:smooth_red_sandstone");
			case STONE_BRICK, BRICK, ANDESITE, GRANITE, CRIMSITE -> dressing("create:polished_cut_limestone");
			case OCHRUM -> dressing("create:polished_cut_ochrum");
			case MOSSY, DEEPSLATE, TUFF, DIORITE, VERIDIUM, CALCITE, LIMESTONE -> dressing("create:polished_cut_andesite");
			};
		for (Tones.Wood wood : Tones.Wood.values()) {
			String name = "minecraft:" + wood.name().toLowerCase(Locale.ROOT);
			TIMBER[wood.ordinal()] = new Timber(Palette.state(name + "_planks", Blocks.SPRUCE_PLANKS),
				Palette.state(name + "_slab", Blocks.SPRUCE_SLAB),
				Palette.state("minecraft:stripped_" + wood.name().toLowerCase(Locale.ROOT) + "_log",
					Blocks.STRIPPED_SPRUCE_LOG),
				Palette.state(name + "_fence", Blocks.SPRUCE_FENCE));
		}
	}

	private static final BlockState[] GIRDER = new BlockState[6];

	static {
		for (Direction.Axis axis : Direction.Axis.values())
			for (int wet = 0; wet < 2; wet++) {
				BlockState state = AllBlocks.METAL_GIRDER.getDefaultState().setValue(GirderBlock.AXIS, axis)
					.setValue(BlockStateProperties.WATERLOGGED, wet == 1);
				GIRDER[axis.ordinal() * 2 + wet] = switch (axis) {
				case X -> state.setValue(GirderBlock.X, true);
				case Z -> state.setValue(GirderBlock.Z, true);
				case Y -> state.setValue(GirderBlock.TOP, true).setValue(GirderBlock.BOTTOM, true);
				};
			}
	}

	private LineMaterials() {}

	/** A vanilla family named like its slab, with the full block, the accent and the varied block given by id. */
	private static Stone vanilla(String name, String block, String accent, String varied) {
		return new Stone(vanilla(block), vanilla(name + "_wall"), vanilla(name + "_slab"), vanilla(name + "_stairs"),
			vanilla(accent), vanilla(varied));
	}

	private static BlockState vanilla(String id) {
		return Palette.state("minecraft:" + id, Blocks.STONE_BRICKS);
	}

	/** One of Create's families of cut stone. */
	private static Stone cut(String name) {
		return new Stone(Palette.state("create:cut_" + name + "_bricks", Blocks.STONE_BRICKS),
			Palette.state("create:cut_" + name + "_brick_wall", Blocks.STONE_BRICK_WALL),
			Palette.state("create:cut_" + name + "_brick_slab", Blocks.STONE_BRICK_SLAB),
			Palette.state("create:cut_" + name + "_brick_stairs", Blocks.STONE_BRICK_STAIRS),
			Palette.state("create:polished_cut_" + name, Blocks.CHISELED_STONE_BRICKS),
			Palette.state("create:small_" + name + "_bricks", Blocks.CRACKED_STONE_BRICKS));
	}

	/** A family of smooth stone named like its stairs. */
	private static Dressing dressing(String name) {
		return new Dressing(Palette.state(name, Blocks.SMOOTH_STONE),
			Palette.state(name + "_stairs", Blocks.STONE_BRICK_STAIRS));
	}

	static Dressing dressing(Tones tones) {
		return DRESSING[tones.masonry().ordinal()];
	}

	static Stone stone(Tones tones) {
		return STONE[tones.masonry().ordinal()];
	}

	static Timber timber(Tones tones) {
		return TIMBER[tones.wood().ordinal()];
	}

	/** Masonry in the place of timber, where timber would burn. */
	static Timber fireproof(Stone stone) {
		return new Timber(stone.block(), stone.slab(), stone.block(), stone.wall());
	}

	/** A Create girder along {@code axis}; one standing in water holds the water, so no dry hole is left around it. */
	static BlockState girder(Direction.Axis axis, boolean inWater) {
		return GIRDER[axis.ordinal() * 2 + (inWater ? 1 : 0)];
	}

	/** Ground the earthworks treat as terrain: not the plants that pass for it, which stand on the real ground. */
	static boolean ground(BlockState state) {
		return ChunkWriter.isGround(state) && !state.is(Blocks.CACTUS) && !state.is(Blocks.AZALEA)
			&& !state.is(Blocks.FLOWERING_AZALEA) && !state.is(Blocks.PUMPKIN) && !state.is(Blocks.MELON);
	}

	/** Soil stands at a gentler slope than rock and is covered again once cut. */
	static boolean soil(BlockState state) {
		return state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(Blocks.GRAVEL) || state.is(Blocks.CLAY)
			|| state.is(Blocks.SNOW_BLOCK) || state.is(Blocks.POWDER_SNOW);
	}

	/** Ground that falls when nothing carries it. */
	static boolean falls(BlockState state) {
		return state.getBlock() instanceof Fallable;
	}

	/** Powder snow, which nothing stands on: the earthworks clear it like anything else above their surface. */
	static boolean drift(BlockState state) {
		return state.is(Blocks.POWDER_SNOW);
	}

	static Cover.Kind kind(BlockState top) {
		if (top.is(Blocks.GRASS_BLOCK) || top.is(Blocks.PODZOL) || top.is(Blocks.MYCELIUM))
			return Cover.Kind.TURF;
		if (top.is(Blocks.SAND) || top.is(Blocks.SANDSTONE))
			return Cover.Kind.SAND;
		if (top.is(Blocks.RED_SAND) || top.is(Blocks.RED_SANDSTONE))
			return Cover.Kind.RED_SAND;
		if (top.is(Blocks.GRAVEL))
			return Cover.Kind.GRAVEL;
		if (top.is(Blocks.SNOW_BLOCK))
			return Cover.Kind.SNOW;
		if (top.is(BlockTags.TERRACOTTA))
			return Cover.Kind.TERRACOTTA;
		if (top.is(Blocks.DIRT) || top.is(Blocks.COARSE_DIRT) || top.is(Blocks.ROOTED_DIRT) || top.is(Blocks.MUD)
			|| top.is(Blocks.MOSS_BLOCK) || top.is(Blocks.CLAY))
			return Cover.Kind.EARTH;
		return Cover.Kind.ROCK;
	}

	/** The column's own top block as the new surface; turf shows snow only where snow lies on it. */
	static BlockState surface(BlockState top, boolean underSnow) {
		return top.hasProperty(BlockStateProperties.SNOWY) ? top.setValue(BlockStateProperties.SNOWY, underSnow) : top;
	}

	/** What a fill is made of; earth under snow is packed snow, so the faces of a fill in the snow show white. */
	static BlockState core(Cover.Core core, BlockState top, boolean underSnow) {
		return switch (core) {
		case DIRT -> underSnow ? SNOW_BLOCK : DIRT;
		case SANDSTONE -> SANDSTONE;
		case RED_SANDSTONE -> RED_SANDSTONE;
		case RUBBLE -> RUBBLE;
		case OWN -> top;
		};
	}

	/**
	 * The cess beside a bed of {@code ballast} on a column whose top was {@code top}: where it is of stone it is of
	 * the same stone, where it keeps the top it shows snow only under snow.
	 */
	static BlockState cess(Cover.Cess cess, BlockState ballast, BlockState top, boolean underSnow) {
		return switch (cess) {
		case OWN -> surface(top, underSnow);
		case EARTH -> EARTH;
		case GRAVEL -> ballast;
		case PATH -> PATH;
		};
	}

	static BlockState ballast(Tones tones) {
		return tones.ballast() == Tones.Ballast.TUFF ? TUFF : BALLAST;
	}

	/** The slab that raises a bed of {@code bed} half a block under a climbing track, or null for no such bed. */
	static BlockState slabOn(BlockState bed, Stone stone, Timber timber) {
		if (bed == BALLAST)
			return BED_SLAB;
		if (bed == TUFF)
			return TUFF_SLAB;
		if (bed == stone.block())
			return stone.slab();
		if (bed == DECK || bed == DECK_EDGE)
			return DECK_SLAB;
		return bed == timber.planks() ? timber.slab() : null;
	}

	/** Whether a layer of snow stays on top of this block. */
	static boolean carriesSnow(BlockState state) {
		if (state.is(BlockTags.SNOW_LAYER_CANNOT_SURVIVE_ON))
			return false;
		return state.is(BlockTags.SNOW_LAYER_CAN_SURVIVE_ON)
			|| Block.isFaceFull(state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO), Direction.UP);
	}
}
