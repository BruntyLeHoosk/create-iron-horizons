package cz.brunty.railgen.world;

import java.util.List;

import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CopperBulbBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.Tags;

/**
 * The materials of one station's buildings, picked from the station's seed and the biome it stands in. A new style is
 * one more factory below and a rule in {@link #pick}.
 */
record StationStyle(String name, Walls walls, Floors floors, Roof roof, Wood wood, Dress dress, Garden garden,
	Ground ground) {

	/**
	 * Outer walls: the wall, the masonry plinths and foundations are made of with a slab of it for steps, posts and
	 * string courses, a coloured band, and windows.
	 */
	record Walls(BlockState wall, BlockState base, Block step, BlockState trim, BlockState accent, BlockState window) {}

	/** Floors indoors in herringbone of two blocks; paving outdoors in the style's pattern, with a coloured edge. */
	record Floors(BlockState floorA, BlockState floorB, BlockState paveA, BlockState paveB, BlockState edge,
		Paving pattern) {}

	record Roof(Block stairs, Block slab, BlockState block) {}

	/** One wood for floors, doors, furniture and timber work; signs on dark wood get light text. */
	record Wood(Block planks, Block slab, Block stairs, Block fence, Block door, Block log, Block strippedLog,
		Block wallSign, Block pressurePlate, boolean lightText) {

		/** The vanilla wood family of this name, such as "spruce" or "dark_oak". */
		static Wood of(String name) {
			String id = "minecraft:" + name;
			return new Wood(Palette.block(id + "_planks", Blocks.OAK_PLANKS), Palette.block(id + "_slab", Blocks.OAK_SLAB),
				Palette.block(id + "_stairs", Blocks.OAK_STAIRS), Palette.block(id + "_fence", Blocks.OAK_FENCE),
				Palette.block(id + "_door", Blocks.OAK_DOOR), Palette.block(id + "_log", Blocks.OAK_LOG),
				Palette.block("minecraft:stripped_" + name + "_log", Blocks.STRIPPED_OAK_LOG),
				Palette.block(id + "_wall_sign", Blocks.OAK_WALL_SIGN),
				Palette.block(id + "_pressure_plate", Blocks.OAK_PRESSURE_PLATE),
				name.equals("dark_oak") || name.equals("mangrove"));
		}

		/** A roof all of this wood. */
		Roof roof() {
			return new Roof(stairs, slab, planks.defaultBlockState());
		}
	}

	/** A layer of a banner's design: a pattern id and a dye colour. */
	record BannerLayer(String pattern, String color) {}

	/** Seats, banners in the station's colours, and lamp posts: a post three blocks high with a lamp on top. */
	record Dress(Block seat, Block banner, List<BannerLayer> bannerLayers, BlockState lampPost, BlockState lampHead) {}

	/** Potted plants, flowers for the beds and the soil they grow in. */
	record Garden(List<Block> pots, List<Block> flowers, BlockState soil) {}

	/** The levelled ground around the station: its surface and what it is filled up with. */
	record Ground(BlockState surface, BlockState fill) {}

	/**
	 * Desert and badlands stations are sandstone, snowy ones timber or slate; elsewhere any style. Grand stations and
	 * terminals are never timber.
	 */
	static StationStyle pick(Holder<Biome> biome, long seed, boolean monumental) {
		if (biome.is(Tags.Biomes.IS_DESERT) || biome.is(BiomeTags.IS_BADLANDS))
			return sandstone();
		if (biome.is(Tags.Biomes.IS_SNOWY))
			return monumental || Math.floorMod(seed, 2) == 1 ? slate() : timber();
		return switch ((int) Math.floorMod(seed, monumental ? 4 : 5)) {
		case 0 -> brick();
		case 1 -> slate();
		case 2 -> industrial();
		case 3 -> gothic();
		default -> timber();
		};
	}

	/** Red brick on limestone, a copper roof, green and yellow paint. */
	static StationStyle brick() {
		return new StationStyle("brick",
			new Walls(Blocks.BRICKS.defaultBlockState(), create("cut_andesite_bricks", Blocks.STONE_BRICKS),
				Palette.block("create:cut_andesite_brick_slab", Blocks.STONE_BRICK_SLAB),
				create("polished_cut_limestone", Blocks.SMOOTH_SANDSTONE), Blocks.GREEN_TERRACOTTA.defaultBlockState(),
				create("industrial_iron_window", Blocks.GLASS)),
			new Floors(Blocks.OAK_PLANKS.defaultBlockState(), Blocks.STRIPPED_OAK_WOOD.defaultBlockState(),
				create("cut_andesite", Blocks.ANDESITE), create("polished_cut_andesite", Blocks.POLISHED_ANDESITE),
				Blocks.YELLOW_TERRACOTTA.defaultBlockState(), Paving.STRIPES),
			new Roof(Palette.block("create:copper_shingle_stairs", Blocks.CUT_COPPER_STAIRS),
				Palette.block("create:copper_shingle_slab", Blocks.CUT_COPPER_SLAB),
				create("copper_shingles", Blocks.CUT_COPPER)),
			Wood.of("spruce"),
			new Dress(Palette.block("create:green_seat", Blocks.OAK_SLAB), Blocks.RED_WALL_BANNER,
				List.of(new BannerLayer("minecraft:circle", "white"), new BannerLayer("minecraft:stripe_middle", "blue"),
					new BannerLayer("minecraft:border", "black")),
				create("andesite_bars", Blocks.IRON_BARS), Blocks.LANTERN.defaultBlockState()),
			new Garden(List.of(Blocks.POTTED_RED_TULIP, Blocks.POTTED_POPPY, Blocks.POTTED_FERN, Blocks.POTTED_AZALEA,
				Blocks.POTTED_FLOWERING_AZALEA), List.of(Blocks.POPPY, Blocks.RED_TULIP, Blocks.OXEYE_DAISY,
					Blocks.AZURE_BLUET, Blocks.CORNFLOWER, Blocks.DANDELION), Blocks.GRASS_BLOCK.defaultBlockState()),
			grass());
	}

	/** Stone and slate on cobbled plinths, dark oak, blue and white. */
	static StationStyle slate() {
		return new StationStyle("slate",
			new Walls(Blocks.STONE_BRICKS.defaultBlockState(), Blocks.COBBLESTONE.defaultBlockState(),
				Blocks.COBBLESTONE_SLAB, create("deepslate_pillar", Blocks.POLISHED_DEEPSLATE),
				Blocks.BLUE_TERRACOTTA.defaultBlockState(), create("ornate_iron_window", Blocks.GLASS)),
			new Floors(Blocks.SPRUCE_PLANKS.defaultBlockState(), Blocks.DARK_OAK_PLANKS.defaultBlockState(),
				Blocks.POLISHED_ANDESITE.defaultBlockState(), Blocks.ANDESITE.defaultBlockState(),
				Blocks.WHITE_CONCRETE.defaultBlockState(), Paving.SPECKLE),
			new Roof(Blocks.DEEPSLATE_TILE_STAIRS, Blocks.DEEPSLATE_TILE_SLAB, Blocks.DEEPSLATE_TILES.defaultBlockState()),
			Wood.of("dark_oak"),
			new Dress(Palette.block("create:blue_seat", Blocks.OAK_SLAB), Blocks.BLUE_WALL_BANNER,
				List.of(new BannerLayer("minecraft:stripe_middle", "white"), new BannerLayer("minecraft:border", "black")),
				Blocks.IRON_BARS.defaultBlockState(), Blocks.LANTERN.defaultBlockState()),
			new Garden(List.of(Blocks.POTTED_FERN, Blocks.POTTED_SPRUCE_SAPLING, Blocks.POTTED_BLUE_ORCHID,
				Blocks.POTTED_CORNFLOWER), List.of(Blocks.CORNFLOWER, Blocks.ALLIUM, Blocks.AZURE_BLUET,
					Blocks.LILY_OF_THE_VALLEY), Blocks.GRASS_BLOCK.defaultBlockState()),
			grass());
	}

	/** Andesite and iron under copper tiles, yellow and orange like the works it serves. */
	static StationStyle industrial() {
		return new StationStyle("industrial",
			new Walls(create("cut_andesite_bricks", Blocks.STONE_BRICKS), create("layered_andesite", Blocks.ANDESITE),
				Palette.block("create:cut_andesite_slab", Blocks.ANDESITE_SLAB),
				create("industrial_iron_block", Blocks.IRON_BLOCK), Blocks.ORANGE_TERRACOTTA.defaultBlockState(),
				create("industrial_iron_window", Blocks.GLASS)),
			new Floors(create("polished_cut_andesite", Blocks.POLISHED_ANDESITE), create("cut_andesite", Blocks.ANDESITE),
				create("small_andesite_bricks", Blocks.STONE_BRICKS), create("polished_cut_andesite",
					Blocks.POLISHED_ANDESITE), Blocks.YELLOW_CONCRETE.defaultBlockState(), Paving.CHECKER),
			new Roof(Palette.block("create:copper_tile_stairs", Blocks.CUT_COPPER_STAIRS),
				Palette.block("create:copper_tile_slab", Blocks.CUT_COPPER_SLAB), create("copper_tiles", Blocks.CUT_COPPER)),
			Wood.of("spruce"),
			new Dress(Palette.block("create:yellow_seat", Blocks.OAK_SLAB), Blocks.YELLOW_WALL_BANNER,
				List.of(new BannerLayer("minecraft:stripe_downright", "black"), new BannerLayer("minecraft:border",
					"black")),
				create("copper_bars", Blocks.IRON_BARS),
				Blocks.WAXED_COPPER_BULB.defaultBlockState().setValue(CopperBulbBlock.LIT, true)),
			new Garden(List.of(Blocks.POTTED_FERN, Blocks.POTTED_DEAD_BUSH, Blocks.POTTED_SPRUCE_SAPLING),
				List.of(Blocks.DANDELION, Blocks.POPPY), Blocks.COARSE_DIRT.defaultBlockState()),
			grass());
	}

	/** Spruce boarding and posts under dark oak, on cobbled plinths, with red and green paint. */
	static StationStyle timber() {
		return new StationStyle("timber",
			new Walls(Blocks.SPRUCE_PLANKS.defaultBlockState(), Blocks.COBBLESTONE.defaultBlockState(),
				Blocks.COBBLESTONE_SLAB, Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState(),
				Blocks.RED_TERRACOTTA.defaultBlockState(), Blocks.GLASS_PANE.defaultBlockState()),
			new Floors(Blocks.SPRUCE_PLANKS.defaultBlockState(), Blocks.STRIPPED_SPRUCE_WOOD.defaultBlockState(),
				Blocks.SPRUCE_PLANKS.defaultBlockState(), Blocks.DARK_OAK_PLANKS.defaultBlockState(),
				Blocks.YELLOW_TERRACOTTA.defaultBlockState(), Paving.STRIPES),
			new Roof(Blocks.DARK_OAK_STAIRS, Blocks.DARK_OAK_SLAB, Blocks.DARK_OAK_PLANKS.defaultBlockState()),
			Wood.of("spruce"),
			new Dress(Palette.block("create:red_seat", Blocks.OAK_SLAB), Blocks.GREEN_WALL_BANNER,
				List.of(new BannerLayer("minecraft:rhombus", "red"), new BannerLayer("minecraft:border", "white")),
				Blocks.SPRUCE_FENCE.defaultBlockState(), Blocks.LANTERN.defaultBlockState()),
			new Garden(List.of(Blocks.POTTED_SPRUCE_SAPLING, Blocks.POTTED_FERN, Blocks.POTTED_RED_MUSHROOM,
				Blocks.POTTED_LILY_OF_THE_VALLEY), List.of(Blocks.LILY_OF_THE_VALLEY, Blocks.CORNFLOWER, Blocks.ALLIUM),
				Blocks.PODZOL.defaultBlockState()),
			grass());
	}

	/** Deepslate on blackstone, dark oak, crimson and purple, lit by soul lanterns. */
	static StationStyle gothic() {
		return new StationStyle("gothic",
			new Walls(Blocks.DEEPSLATE_BRICKS.defaultBlockState(), Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState(),
				Blocks.POLISHED_BLACKSTONE_BRICK_SLAB, create("deepslate_pillar", Blocks.POLISHED_DEEPSLATE),
				create("cut_crimsite_bricks", Blocks.NETHER_BRICKS), create("ornate_iron_window", Blocks.GLASS)),
			new Floors(Blocks.DARK_OAK_PLANKS.defaultBlockState(), Blocks.POLISHED_DEEPSLATE.defaultBlockState(),
				Blocks.POLISHED_DEEPSLATE.defaultBlockState(), Blocks.DEEPSLATE_TILES.defaultBlockState(),
				create("polished_cut_calcite", Blocks.CALCITE), Paving.CHECKER),
			new Roof(Blocks.DEEPSLATE_TILE_STAIRS, Blocks.DEEPSLATE_TILE_SLAB, Blocks.DEEPSLATE_TILES.defaultBlockState()),
			Wood.of("dark_oak"),
			new Dress(Palette.block("create:purple_seat", Blocks.OAK_SLAB), Blocks.PURPLE_WALL_BANNER,
				List.of(new BannerLayer("minecraft:triangles_top", "black"), new BannerLayer("minecraft:curly_border",
					"black")),
				Blocks.IRON_BARS.defaultBlockState(), Blocks.SOUL_LANTERN.defaultBlockState()),
			new Garden(List.of(Blocks.POTTED_DARK_OAK_SAPLING, Blocks.POTTED_RED_MUSHROOM, Blocks.POTTED_BROWN_MUSHROOM,
				Blocks.POTTED_WITHER_ROSE), List.of(Blocks.LILY_OF_THE_VALLEY, Blocks.RED_MUSHROOM,
					Blocks.BROWN_MUSHROOM), Blocks.PODZOL.defaultBlockState()),
			grass());
	}

	/** Sandstone under a red roof, acacia, cyan and orange, on a sandy lot. */
	static StationStyle sandstone() {
		return new StationStyle("sandstone",
			new Walls(Blocks.CUT_SANDSTONE.defaultBlockState(), Blocks.SANDSTONE.defaultBlockState(), Blocks.SANDSTONE_SLAB,
				Blocks.CHISELED_SANDSTONE.defaultBlockState(), Blocks.CYAN_TERRACOTTA.defaultBlockState(),
				Blocks.GLASS_PANE.defaultBlockState()),
			new Floors(Blocks.SMOOTH_SANDSTONE.defaultBlockState(), Blocks.ORANGE_TERRACOTTA.defaultBlockState(),
				Blocks.SMOOTH_SANDSTONE.defaultBlockState(), Blocks.CUT_SANDSTONE.defaultBlockState(),
				Blocks.WHITE_TERRACOTTA.defaultBlockState(), Paving.SPECKLE),
			new Roof(Blocks.SMOOTH_RED_SANDSTONE_STAIRS, Blocks.SMOOTH_RED_SANDSTONE_SLAB,
				Blocks.SMOOTH_RED_SANDSTONE.defaultBlockState()),
			Wood.of("acacia"),
			new Dress(Palette.block("create:orange_seat", Blocks.OAK_SLAB), Blocks.ORANGE_WALL_BANNER,
				List.of(new BannerLayer("minecraft:rhombus", "cyan"), new BannerLayer("minecraft:border", "white")),
				create("brass_bars", Blocks.IRON_BARS), Blocks.LANTERN.defaultBlockState()),
			new Garden(List.of(Blocks.POTTED_CACTUS, Blocks.POTTED_DEAD_BUSH, Blocks.POTTED_ACACIA_SAPLING),
				List.of(Blocks.DEAD_BUSH), Blocks.SAND.defaultBlockState()),
			new Ground(Blocks.SAND.defaultBlockState(), Blocks.SANDSTONE.defaultBlockState()));
	}

	private static Ground grass() {
		return new Ground(Blocks.GRASS_BLOCK.defaultBlockState(), Blocks.DIRT.defaultBlockState());
	}

	private static BlockState create(String name, Block fallback) {
		return Palette.state("create:" + name, fallback);
	}
}
