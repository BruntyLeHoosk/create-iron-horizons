package cz.brunty.railgen.world;

import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.Tags;

/** The materials of one station's buildings, picked from the station's seed and the biome it stands in. */
record StationStyle(String name, BlockState wall, BlockState trim, BlockState floor, Block roofStairs, Block roofSlab,
	BlockState roofBlock, BlockState window, Block seat, Block wallSign, Block banner) {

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

	static StationStyle brick() {
		return new StationStyle("brick", Blocks.BRICKS.defaultBlockState(),
			Palette.state("create:andesite_pillar", Blocks.POLISHED_ANDESITE), Blocks.POLISHED_ANDESITE.defaultBlockState(),
			Palette.block("create:copper_shingle_stairs", Blocks.CUT_COPPER_STAIRS),
			Palette.block("create:copper_shingle_slab", Blocks.CUT_COPPER_SLAB),
			Palette.state("create:copper_shingles", Blocks.CUT_COPPER),
			Palette.state("create:industrial_iron_window", Blocks.GLASS), Palette.block("create:red_seat", Blocks.OAK_SLAB),
			Blocks.SPRUCE_WALL_SIGN, Blocks.RED_WALL_BANNER);
	}

	static StationStyle slate() {
		return new StationStyle("slate", Blocks.STONE_BRICKS.defaultBlockState(),
			Palette.state("create:deepslate_pillar", Blocks.POLISHED_DEEPSLATE),
			Blocks.POLISHED_ANDESITE.defaultBlockState(), Blocks.DEEPSLATE_TILE_STAIRS, Blocks.DEEPSLATE_TILE_SLAB,
			Blocks.DEEPSLATE_TILES.defaultBlockState(), Palette.state("create:ornate_iron_window", Blocks.GLASS),
			Palette.block("create:black_seat", Blocks.OAK_SLAB), Blocks.DARK_OAK_WALL_SIGN, Blocks.BLUE_WALL_BANNER);
	}

	static StationStyle industrial() {
		return new StationStyle("industrial", Palette.state("create:cut_andesite_bricks", Blocks.STONE_BRICKS),
			Palette.state("create:polished_cut_andesite", Blocks.POLISHED_ANDESITE),
			Palette.state("create:polished_cut_andesite", Blocks.POLISHED_ANDESITE),
			Palette.block("create:copper_tile_stairs", Blocks.CUT_COPPER_STAIRS),
			Palette.block("create:copper_tile_slab", Blocks.CUT_COPPER_SLAB),
			Palette.state("create:copper_tiles", Blocks.CUT_COPPER),
			Palette.state("create:industrial_iron_window", Blocks.GLASS),
			Palette.block("create:yellow_seat", Blocks.OAK_SLAB), Blocks.SPRUCE_WALL_SIGN, Blocks.YELLOW_WALL_BANNER);
	}

	static StationStyle timber() {
		return new StationStyle("timber", Blocks.SPRUCE_PLANKS.defaultBlockState(),
			Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState(), Blocks.SPRUCE_PLANKS.defaultBlockState(),
			Blocks.DARK_OAK_STAIRS, Blocks.DARK_OAK_SLAB, Blocks.DARK_OAK_PLANKS.defaultBlockState(),
			Blocks.GLASS_PANE.defaultBlockState(), Palette.block("create:green_seat", Blocks.OAK_SLAB),
			Blocks.SPRUCE_WALL_SIGN, Blocks.GREEN_WALL_BANNER);
	}

	static StationStyle gothic() {
		return new StationStyle("gothic", Blocks.DEEPSLATE_BRICKS.defaultBlockState(),
			Blocks.POLISHED_DEEPSLATE.defaultBlockState(), Blocks.POLISHED_DEEPSLATE.defaultBlockState(),
			Blocks.DEEPSLATE_TILE_STAIRS, Blocks.DEEPSLATE_TILE_SLAB, Blocks.DEEPSLATE_TILES.defaultBlockState(),
			Palette.state("create:ornate_iron_window", Blocks.GLASS), Palette.block("create:purple_seat", Blocks.OAK_SLAB),
			Blocks.DARK_OAK_WALL_SIGN, Blocks.PURPLE_WALL_BANNER);
	}

	static StationStyle sandstone() {
		return new StationStyle("sandstone", Blocks.CUT_SANDSTONE.defaultBlockState(),
			Blocks.CHISELED_SANDSTONE.defaultBlockState(), Blocks.SMOOTH_SANDSTONE.defaultBlockState(),
			Blocks.SMOOTH_RED_SANDSTONE_STAIRS, Blocks.SMOOTH_RED_SANDSTONE_SLAB,
			Blocks.SMOOTH_RED_SANDSTONE.defaultBlockState(), Blocks.GLASS_PANE.defaultBlockState(),
			Palette.block("create:orange_seat", Blocks.OAK_SLAB), Blocks.ACACIA_WALL_SIGN, Blocks.ORANGE_WALL_BANNER);
	}
}
