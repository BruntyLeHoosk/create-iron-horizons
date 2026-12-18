package cz.brunty.railgen.world;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.world.StationStyle.BannerLayer;
import cz.brunty.railgen.world.StationStyle.Dress;
import cz.brunty.railgen.world.StationStyle.Floors;
import cz.brunty.railgen.world.StationStyle.Garden;
import cz.brunty.railgen.world.StationStyle.Ground;
import cz.brunty.railgen.world.StationStyle.Lay;
import cz.brunty.railgen.world.StationStyle.Paint;
import cz.brunty.railgen.world.StationStyle.Roof;
import cz.brunty.railgen.world.StationStyle.Walls;
import cz.brunty.railgen.world.StationStyle.Wood;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CopperBulbBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.PinkPetalsBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.Tags;

/**
 * The fifteen styles stations are built in, and the style of each station: its biome decides first, so a station
 * belongs where it stands, and where the biome leaves a choice the station's seed makes it.
 */
public final class StationStyles {

	private static final Map<String, Supplier<StationStyle>> STYLES = styles();
	private static final Map<String, StationStyle> built = new ConcurrentHashMap<>();
	/** Styles the style show put onto the stations of cells, whatever their biome; empty in a game. */
	private static final Map<Long, String> shown = new ConcurrentHashMap<>();
	/** Salts of the seed's independent choices of a style. */
	private static final int AMONG = 1, VARIANT = 2;

	private StationStyles() {}

	public static List<String> names() {
		return List.copyOf(STYLES.keySet());
	}

	/** Builds the station of a cell in the style of this name, for the style show; chunks generated before keep theirs. */
	public static void show(int cellX, int cellZ, String style) {
		if (!STYLES.containsKey(style))
			throw new IllegalArgumentException("no station style called " + style + ": " + names());
		shown.put(ChunkPos.asLong(cellX, cellZ), style);
	}

	/** The name of the style the station gets from its biome and the world's seed. */
	public static String natural(ServerLevel level, Hub hub) {
		Holder<Biome> biome = Structures.biomes(level).at(hub.x(), hub.y(), hub.z());
		return choose(Climate.of(biome), hub.kind(), Structures.hubSeed(level.getSeed(), hub));
	}

	/** The style of a hub's station: the one shown on it or the one of its biome, under snow where snow falls. */
	static StationStyle of(Hub hub, Holder<Biome> biome, long hubSeed) {
		String style = shown.get(ChunkPos.asLong(hub.cellX(), hub.cellZ()));
		Climate climate = Climate.of(biome);
		return dressed(style != null ? style : choose(climate, hub.kind(), hubSeed), climate, snows(biome, hub.x(), hub
			.y(), hub.z()));
	}

	/** The style of a small building along a route, from the biome it stands in. */
	static StationStyle local(Holder<Biome> biome, long seed, int x, int y, int z) {
		Climate climate = Climate.of(biome);
		return dressed(choose(climate, Hub.Kind.HALT, seed), climate, snows(biome, x, y, z));
	}

	private static boolean snows(Holder<Biome> biome, int x, int y, int z) {
		return biome.value().getPrecipitationAt(new BlockPos(x, y, z)) == Biome.Precipitation.SNOW;
	}

	/** The style of this name as it is built in a climate: timber in birch among birches, roofs laid for snow. */
	private static StationStyle dressed(String name, Climate climate, boolean snows) {
		StationStyle style = style(name);
		if (climate == Climate.BIRCH && name.equals("timber"))
			style = style.in(Wood.of("birch"), create("birch_window"));
		return snows ? style.snowed() : style;
	}

	static StationStyle style(String name) {
		return built.computeIfAbsent(name, key -> STYLES.get(key).get());
	}

	/** What a biome asks of a station, in the order the rules are tried. */
	public enum Climate {
		MUSHROOM, BADLANDS, DESERT, SNOWY, SAVANNA, JUNGLE, SWAMP, CHERRY, MEADOW, SPOOKY, BEACH, TAIGA, MOUNTAIN, FLORAL,
		BIRCH, TEMPERATE;

		public static Climate of(Holder<Biome> biome) {
			if (biome.is(Tags.Biomes.IS_MUSHROOM))
				return MUSHROOM;
			if (biome.is(Tags.Biomes.IS_BADLANDS))
				return BADLANDS;
			if (biome.is(Tags.Biomes.IS_DESERT))
				return DESERT;
			if (biome.is(Tags.Biomes.IS_SNOWY) || biome.is(Tags.Biomes.IS_ICY))
				return SNOWY;
			if (biome.is(Tags.Biomes.IS_SAVANNA))
				return SAVANNA;
			if (biome.is(Tags.Biomes.IS_JUNGLE))
				return JUNGLE;
			if (biome.is(Tags.Biomes.IS_SWAMP))
				return SWAMP;
			if (biome.is(Biomes.CHERRY_GROVE))
				return CHERRY;
			if (biome.is(Biomes.MEADOW))
				return MEADOW;
			if (biome.is(Tags.Biomes.IS_SPOOKY))
				return SPOOKY;
			if (biome.is(Tags.Biomes.IS_BEACH))
				return BEACH;
			if (biome.is(Tags.Biomes.IS_TAIGA))
				return TAIGA;
			if (biome.is(Tags.Biomes.IS_MOUNTAIN) || biome.is(Tags.Biomes.IS_WINDSWEPT) || biome.is(Tags.Biomes.IS_HILL)
				|| biome.is(Tags.Biomes.IS_STONY_SHORES))
				return MOUNTAIN;
			if (biome.is(Tags.Biomes.IS_FLORAL))
				return FLORAL;
			if (biome.is(Tags.Biomes.IS_BIRCH_FOREST))
				return BIRCH;
			return biome.unwrapKey().map(key -> UNTAGGED.get(key.location().toString())).orElse(TEMPERATE);
		}

		/** The ballast of a line's bed in this climate. */
		public BlockState ballast() {
			return Tones.ballast(this) == Tones.Ballast.TUFF ? LineMaterials.TUFF : LineMaterials.BALLAST;
		}

		/**
		 * Biomes of other mods that carry none of the tags above but plainly ask for a climate of their own, by id. A
		 * biome that is not in the game is never asked for, so none of these mods is needed.
		 */
		private static final Map<String, Climate> UNTAGGED = Map.ofEntries(
			Map.entry("biomesoplenty:lavender_field", FLORAL),
			Map.entry("biomesoplenty:jacaranda_glade", FLORAL),
			Map.entry("biomesoplenty:orchard", FLORAL),
			Map.entry("biomesoplenty:mystic_grove", FLORAL),
			Map.entry("biomesoplenty:wasteland", BADLANDS),
			Map.entry("biomesoplenty:wasteland_steppe", BADLANDS),
			Map.entry("biomesoplenty:volcanic_plains", MOUNTAIN),
			Map.entry("biomesoplenty:rocky_shrubland", MOUNTAIN),
			Map.entry("biomesoplenty:wintry_origin_valley", SNOWY),
			Map.entry("biomesoplenty:redwood_forest", TAIGA),
			Map.entry("biomesoplenty:tropics", JUNGLE),
			Map.entry("biomesoplenty:mediterranean_forest", SAVANNA));
	}

	/**
	 * The name of the style for a station of this kind in this climate. Most climates have a style of their own; where
	 * one leaves a choice, the seed makes it, each choice from a salt of its own.
	 */
	static String choose(Climate climate, Hub.Kind kind, long seed) {
		boolean monumental = kind == Hub.Kind.GRAND || kind == Hub.Kind.MEGA;
		return switch (climate) {
		case MUSHROOM -> "mushroom";
		case BADLANDS -> "badlands";
		case DESERT -> "sandstone";
		case SNOWY -> monumental ? "slate" : among(seed, VARIANT, "alpine", "alpine", "timber");
		case SAVANNA -> "savanna";
		case JUNGLE -> "jungle";
		case SWAMP -> "swamp";
		case CHERRY -> "cherry";
		case MEADOW, BIRCH -> "timber";
		case SPOOKY -> "gothic";
		case BEACH -> "coastal";
		case TAIGA -> monumental ? "slate" : "timber";
		case MOUNTAIN -> "slate";
		case FLORAL -> among(seed, VARIANT, "brick", "cherry");
		case TEMPERATE -> monumental ? among(seed, AMONG, "brick", "slate", "industrial", "gothic", "deco")
			: kind == Hub.Kind.FREIGHT ? among(seed, AMONG, "industrial", "brick")
				: among(seed, AMONG, "brick", "slate", "industrial", "timber");
		};
	}

	private static String among(long seed, int salt, String... names) {
		return names[(int) Math.floorMod(Builder.mix(seed + salt * 0x9E3779B97F4A7C15L), (long) names.length)];
	}

	private static Map<String, Supplier<StationStyle>> styles() {
		Map<String, Supplier<StationStyle>> styles = new LinkedHashMap<>();
		styles.put("brick", StationStyles::brick);
		styles.put("slate", StationStyles::slate);
		styles.put("industrial", StationStyles::industrial);
		styles.put("timber", StationStyles::timber);
		styles.put("alpine", StationStyles::alpine);
		styles.put("gothic", StationStyles::gothic);
		styles.put("sandstone", StationStyles::sandstone);
		styles.put("badlands", StationStyles::badlands);
		styles.put("savanna", StationStyles::savanna);
		styles.put("jungle", StationStyles::jungle);
		styles.put("cherry", StationStyles::cherry);
		styles.put("swamp", StationStyles::swamp);
		styles.put("coastal", StationStyles::coastal);
		styles.put("mushroom", StationStyles::mushroom);
		styles.put("deco", StationStyles::deco);
		return styles;
	}

	/** Red brick dressed in limestone under copper shingles, with green and white paint. */
	private static StationStyle brick() {
		return new StationStyle("brick",
			new Walls(state(Blocks.BRICKS), create("polished_cut_limestone"), create("cut_andesite_bricks"), createBlock(
				"cut_andesite_brick_slab"), create("polished_cut_limestone"), createBlock("polished_cut_limestone_stairs"),
				state(Blocks.GREEN_TERRACOTTA), create("industrial_iron_window")),
			new Floors(state(Blocks.OAK_PLANKS), state(Blocks.STRIPPED_OAK_WOOD), create("cut_andesite"), create(
				"polished_cut_andesite"), state(Blocks.YELLOW_TERRACOTTA), Paving.STRIPES),
			roof("create:copper_shingle"), roof("create:copper_shingle"), Wood.of("spruce"),
			Paint.of(DyeColor.GREEN, DyeColor.WHITE, DyeColor.YELLOW),
			new Dress(Blocks.GREEN_WALL_BANNER, layers("circle", DyeColor.WHITE, "border", DyeColor.YELLOW), create(
				"andesite_bars"), state(Blocks.LANTERN), Blocks.SPRUCE_DOOR, Blocks.SPRUCE_TRAPDOOR),
			new Garden(List.of(Blocks.POTTED_RED_TULIP, Blocks.POTTED_POPPY, Blocks.POTTED_FERN, Blocks.POTTED_AZALEA,
				Blocks.POTTED_FLOWERING_AZALEA), flowers(Blocks.POPPY, Blocks.RED_TULIP, Blocks.OXEYE_DAISY,
					Blocks.AZURE_BLUET, Blocks.CORNFLOWER, Blocks.DANDELION), state(Blocks.GRASS_BLOCK), leaves(
						Blocks.FLOWERING_AZALEA_LEAVES), null),
			grass());
	}

	/** Grey stone banded in pale diorite under slate, with green copper spires and blue and white paint. */
	private static StationStyle slate() {
		return new StationStyle("slate",
			new Walls(state(Blocks.STONE_BRICKS), create("polished_cut_diorite"), state(Blocks.COBBLESTONE),
				Blocks.COBBLESTONE_SLAB, create("deepslate_pillar"), Blocks.POLISHED_DEEPSLATE_STAIRS, state(
					Blocks.BLUE_TERRACOTTA), create("ornate_iron_window")),
			new Floors(state(Blocks.SPRUCE_PLANKS), state(Blocks.DARK_OAK_PLANKS), state(Blocks.POLISHED_ANDESITE), state(
				Blocks.ANDESITE), state(Blocks.WHITE_CONCRETE), Paving.SPECKLE),
			new Roof(Blocks.DEEPSLATE_TILE_STAIRS, Blocks.DEEPSLATE_TILE_SLAB, state(Blocks.DEEPSLATE_TILES)), roof(
				"create:waxed_oxidized_copper_shingle"), Wood.of("dark_oak"),
			Paint.of(DyeColor.BLUE, DyeColor.WHITE, DyeColor.LIGHT_BLUE),
			new Dress(Blocks.BLUE_WALL_BANNER, layers("stripe_middle", DyeColor.WHITE, "border", DyeColor.WHITE), state(
				Blocks.IRON_BARS), state(Blocks.LANTERN), Blocks.DARK_OAK_DOOR, Blocks.SPRUCE_TRAPDOOR),
			new Garden(List.of(Blocks.POTTED_FERN, Blocks.POTTED_SPRUCE_SAPLING, Blocks.POTTED_BLUE_ORCHID,
				Blocks.POTTED_CORNFLOWER), flowers(Blocks.CORNFLOWER, Blocks.ALLIUM, Blocks.AZURE_BLUET,
					Blocks.LILY_OF_THE_VALLEY), state(Blocks.GRASS_BLOCK), leaves(Blocks.SPRUCE_LEAVES), null),
			grass());
	}

	/** Andesite and iron under copper tiles, in the yellow and black of the works it serves. */
	private static StationStyle industrial() {
		return new StationStyle("industrial",
			new Walls(create("cut_andesite_bricks"), create("small_andesite_bricks"), create("layered_andesite"),
				createBlock("cut_andesite_slab"), create("industrial_iron_block"), createBlock("cut_andesite_stairs"),
				state(Blocks.ORANGE_TERRACOTTA), create("industrial_iron_window")),
			new Floors(create("polished_cut_andesite"), create("cut_andesite"), create("small_andesite_bricks"), create(
				"polished_cut_andesite"), state(Blocks.YELLOW_CONCRETE), Paving.CHECKER),
			roof("create:copper_tile"), roof("create:copper_tile"), Wood.of("spruce"),
			Paint.of(DyeColor.YELLOW, DyeColor.BLACK, DyeColor.ORANGE),
			new Dress(Blocks.YELLOW_WALL_BANNER, layers("stripe_downright", DyeColor.BLACK, "border", DyeColor.BLACK),
				create("copper_bars"), Blocks.WAXED_COPPER_BULB.defaultBlockState().setValue(CopperBulbBlock.LIT, true),
				Blocks.SPRUCE_DOOR, Blocks.IRON_TRAPDOOR),
			new Garden(List.of(Blocks.POTTED_FERN, Blocks.POTTED_DEAD_BUSH, Blocks.POTTED_SPRUCE_SAPLING), flowers(
				Blocks.DANDELION, Blocks.POPPY), state(Blocks.COARSE_DIRT), null, null),
			grass());
	}

	/** White plaster in a frame of spruce on cobbled plinths under red tiles, with red and white paint. */
	private static StationStyle timber() {
		return new StationStyle("timber",
			new Walls(create("polished_cut_calcite"), state(Blocks.STRIPPED_SPRUCE_LOG), state(Blocks.COBBLESTONE),
				Blocks.COBBLESTONE_SLAB, state(Blocks.STRIPPED_SPRUCE_LOG), Blocks.SPRUCE_STAIRS, state(
					Blocks.RED_TERRACOTTA), create("spruce_window")),
			new Floors(state(Blocks.SPRUCE_PLANKS), state(Blocks.STRIPPED_SPRUCE_WOOD), state(Blocks.SPRUCE_PLANKS), state(
				Blocks.STRIPPED_SPRUCE_WOOD), state(Blocks.YELLOW_TERRACOTTA), Paving.STRIPES),
			new Roof(Blocks.BRICK_STAIRS, Blocks.BRICK_SLAB, state(Blocks.BRICKS)), Wood.of("dark_oak").roof(), Wood.of(
				"spruce"),
			Paint.of(DyeColor.RED, DyeColor.WHITE, DyeColor.LIME),
			new Dress(Blocks.GREEN_WALL_BANNER, layers("rhombus", DyeColor.RED, "border", DyeColor.WHITE), state(
				Blocks.SPRUCE_FENCE), state(Blocks.LANTERN), Blocks.SPRUCE_DOOR, Blocks.MANGROVE_TRAPDOOR),
			new Garden(List.of(Blocks.POTTED_SPRUCE_SAPLING, Blocks.POTTED_FERN, Blocks.POTTED_RED_MUSHROOM,
				Blocks.POTTED_LILY_OF_THE_VALLEY, Blocks.POTTED_RED_TULIP), flowers(Blocks.LILY_OF_THE_VALLEY,
					Blocks.CORNFLOWER, Blocks.ALLIUM, Blocks.POPPY), state(Blocks.PODZOL), leaves(Blocks.SPRUCE_LEAVES),
				null),
			grass());
	}

	/** Boards painted Falu red with white corner posts under slate, for the snow, with red and white paint. */
	private static StationStyle alpine() {
		return new StationStyle("alpine",
			new Walls(state(Blocks.MANGROVE_PLANKS), state(Blocks.BIRCH_PLANKS), state(Blocks.STONE_BRICKS),
				Blocks.STONE_BRICK_SLAB, state(Blocks.STRIPPED_BIRCH_LOG), Blocks.BIRCH_STAIRS, state(
					Blocks.WHITE_TERRACOTTA), create("birch_window")),
			new Floors(state(Blocks.SPRUCE_PLANKS), state(Blocks.STRIPPED_SPRUCE_WOOD), state(Blocks.POLISHED_ANDESITE),
				state(Blocks.ANDESITE), state(Blocks.YELLOW_TERRACOTTA), Paving.SPECKLE),
			new Roof(Blocks.DEEPSLATE_TILE_STAIRS, Blocks.DEEPSLATE_TILE_SLAB, state(Blocks.DEEPSLATE_TILES)), new Roof(
				Blocks.DEEPSLATE_TILE_STAIRS, Blocks.DEEPSLATE_TILE_SLAB, state(Blocks.DEEPSLATE_TILES)), Wood.of("spruce"),
			Paint.of(DyeColor.RED, DyeColor.WHITE, DyeColor.WHITE),
			new Dress(Blocks.RED_WALL_BANNER, layers("straight_cross", DyeColor.WHITE), create("copper_bars"), state(
				Blocks.LANTERN), Blocks.SPRUCE_DOOR, Blocks.BIRCH_TRAPDOOR),
			new Garden(List.of(Blocks.POTTED_SPRUCE_SAPLING, Blocks.POTTED_FERN, Blocks.POTTED_WHITE_TULIP), List.of(
				Blocks.SWEET_BERRY_BUSH.defaultBlockState().setValue(SweetBerryBushBlock.AGE, 1), state(Blocks.FERN)),
				state(Blocks.PODZOL), leaves(Blocks.SPRUCE_LEAVES), null),
			grass());
	}

	/** Deepslate on blackstone under green copper, with crimson courses, purple cloth and soul lanterns. */
	private static StationStyle gothic() {
		return new StationStyle("gothic",
			new Walls(state(Blocks.DEEPSLATE_BRICKS), state(Blocks.POLISHED_DEEPSLATE), state(
				Blocks.POLISHED_BLACKSTONE_BRICKS), Blocks.POLISHED_BLACKSTONE_BRICK_SLAB, create("deepslate_pillar"),
				Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS, create("cut_crimsite_bricks"), create("ornate_iron_window")),
			new Floors(state(Blocks.DARK_OAK_PLANKS), state(Blocks.POLISHED_DEEPSLATE), state(Blocks.POLISHED_DEEPSLATE),
				state(Blocks.DEEPSLATE_TILES), create("polished_cut_calcite"), Paving.CHECKER),
			roof("create:waxed_oxidized_copper_shingle"), roof("create:waxed_oxidized_copper_shingle"), Wood.of(
				"dark_oak"),
			Paint.of(DyeColor.PURPLE, DyeColor.BLACK, DyeColor.PURPLE),
			new Dress(Blocks.PURPLE_WALL_BANNER, layers("triangles_top", DyeColor.BLACK, "curly_border", DyeColor.BLACK),
				state(Blocks.IRON_BARS), state(Blocks.SOUL_LANTERN), Blocks.DARK_OAK_DOOR, Blocks.CRIMSON_TRAPDOOR),
			new Garden(List.of(Blocks.POTTED_DARK_OAK_SAPLING, Blocks.POTTED_RED_MUSHROOM, Blocks.POTTED_BROWN_MUSHROOM,
				Blocks.POTTED_WITHER_ROSE), flowers(Blocks.LILY_OF_THE_VALLEY, Blocks.RED_MUSHROOM,
					Blocks.BROWN_MUSHROOM), state(Blocks.PODZOL), leaves(Blocks.DARK_OAK_LEAVES), null),
			grass());
	}

	/** Sandstone with carved friezes under red roofs, cyan courses and joinery, orange cloth, on a sandy lot. */
	private static StationStyle sandstone() {
		return new StationStyle("sandstone",
			new Walls(state(Blocks.CUT_SANDSTONE), state(Blocks.CHISELED_SANDSTONE), state(Blocks.SANDSTONE),
				Blocks.SANDSTONE_SLAB, state(Blocks.SMOOTH_SANDSTONE), Blocks.SMOOTH_SANDSTONE_STAIRS, state(
					Blocks.CYAN_TERRACOTTA), create("acacia_window")),
			new Floors(state(Blocks.SMOOTH_SANDSTONE), state(Blocks.ORANGE_TERRACOTTA), state(Blocks.SMOOTH_SANDSTONE),
				state(Blocks.CUT_SANDSTONE), state(Blocks.CYAN_TERRACOTTA), Paving.SPECKLE),
			new Roof(Blocks.SMOOTH_RED_SANDSTONE_STAIRS, Blocks.SMOOTH_RED_SANDSTONE_SLAB, state(
				Blocks.SMOOTH_RED_SANDSTONE)), new Roof(Blocks.SMOOTH_RED_SANDSTONE_STAIRS,
					Blocks.SMOOTH_RED_SANDSTONE_SLAB, state(Blocks.SMOOTH_RED_SANDSTONE)), Wood.of("acacia"),
			Paint.of(DyeColor.ORANGE, DyeColor.WHITE, DyeColor.CYAN),
			new Dress(Blocks.ORANGE_WALL_BANNER, layers("rhombus", DyeColor.CYAN, "border", DyeColor.WHITE), create(
				"brass_bars"), state(Blocks.LANTERN), Blocks.WARPED_DOOR, Blocks.WARPED_TRAPDOOR),
			new Garden(List.of(Blocks.POTTED_CACTUS, Blocks.POTTED_DEAD_BUSH, Blocks.POTTED_ACACIA_SAPLING), flowers(
				Blocks.DEAD_BUSH), state(Blocks.SAND), null, null),
			new Ground(state(Blocks.SAND), state(Blocks.SANDSTONE)));
	}

	/** Pale adobe banded in terracotta with dark beams under scoria tiles, in red and yellow, on red sand. */
	private static StationStyle badlands() {
		return new StationStyle("badlands",
			new Walls(state(Blocks.WHITE_TERRACOTTA), state(Blocks.TERRACOTTA), state(Blocks.CUT_RED_SANDSTONE),
				Blocks.CUT_RED_SANDSTONE_SLAB, state(Blocks.STRIPPED_DARK_OAK_LOG), Blocks.DARK_OAK_STAIRS, state(
					Blocks.RED_TERRACOTTA), create("dark_oak_window")),
			new Floors(state(Blocks.SMOOTH_RED_SANDSTONE), state(Blocks.TERRACOTTA), state(Blocks.SMOOTH_RED_SANDSTONE),
				state(Blocks.CUT_RED_SANDSTONE), state(Blocks.YELLOW_TERRACOTTA), Paving.SPECKLE),
			roof("create:cut_scoria_brick"), roof("create:cut_scoria_brick"), Wood.of("dark_oak"),
			Paint.of(DyeColor.RED, DyeColor.YELLOW, DyeColor.YELLOW),
			new Dress(Blocks.ORANGE_WALL_BANNER, layers("triangles_bottom", DyeColor.RED, "stripe_top", DyeColor.BROWN),
				state(Blocks.DARK_OAK_FENCE), state(Blocks.LANTERN), Blocks.DARK_OAK_DOOR, Blocks.SPRUCE_TRAPDOOR),
			new Garden(List.of(Blocks.POTTED_CACTUS, Blocks.POTTED_DEAD_BUSH), flowers(Blocks.DEAD_BUSH), state(
				Blocks.RED_SAND), null, null),
			new Ground(state(Blocks.RED_SAND), state(Blocks.RED_SANDSTONE)));
	}

	/** Packed mud banded in ochre on mud brick, under acacia, with yellow and orange cloth. */
	private static StationStyle savanna() {
		return new StationStyle("savanna",
			new Walls(state(Blocks.PACKED_MUD), create("cut_ochrum_bricks"), state(Blocks.MUD_BRICKS),
				Blocks.MUD_BRICK_SLAB, state(Blocks.STRIPPED_ACACIA_LOG), Blocks.MUD_BRICK_STAIRS, state(
					Blocks.YELLOW_TERRACOTTA), create("acacia_window")),
			new Floors(state(Blocks.ACACIA_PLANKS), state(Blocks.PACKED_MUD), state(Blocks.MUD_BRICKS), state(
				Blocks.PACKED_MUD), state(Blocks.WHITE_TERRACOTTA), Paving.SPECKLE),
			Wood.of("acacia").roof(), Wood.of("acacia").roof(), Wood.of("acacia"),
			Paint.of(DyeColor.YELLOW, DyeColor.ORANGE, DyeColor.ORANGE),
			new Dress(Blocks.YELLOW_WALL_BANNER, layers("triangles_top", DyeColor.ORANGE, "triangles_bottom",
				DyeColor.ORANGE), state(Blocks.ACACIA_FENCE), state(Blocks.LANTERN), Blocks.ACACIA_DOOR,
				Blocks.ACACIA_TRAPDOOR),
			new Garden(List.of(Blocks.POTTED_ACACIA_SAPLING, Blocks.POTTED_DEAD_BUSH, Blocks.POTTED_ORANGE_TULIP), flowers(
				Blocks.ORANGE_TULIP, Blocks.DANDELION), state(Blocks.COARSE_DIRT), leaves(Blocks.ACACIA_LEAVES), null),
			grass());
	}

	/** Bamboo on mossy cobbles under a dark roof, hung with creepers, in lime and white. */
	private static StationStyle jungle() {
		return new StationStyle("jungle",
			new Walls(state(Blocks.BAMBOO_PLANKS), state(Blocks.BAMBOO_MOSAIC), state(Blocks.MOSSY_COBBLESTONE),
				Blocks.MOSSY_COBBLESTONE_SLAB, state(Blocks.STRIPPED_JUNGLE_LOG), Blocks.JUNGLE_STAIRS, state(
					Blocks.GREEN_TERRACOTTA), create("bamboo_window")),
			new Floors(state(Blocks.JUNGLE_PLANKS), state(Blocks.BAMBOO_MOSAIC), state(Blocks.MOSSY_STONE_BRICKS), state(
				Blocks.STONE_BRICKS), state(Blocks.YELLOW_TERRACOTTA), Paving.SPECKLE),
			Wood.of("dark_oak").roof(), Wood.of("dark_oak").roof(), Wood.of("jungle"),
			Paint.of(DyeColor.LIME, DyeColor.WHITE, DyeColor.LIME),
			new Dress(Blocks.LIME_WALL_BANNER, layers("flower", DyeColor.GREEN, "border", DyeColor.GREEN), state(
				Blocks.BAMBOO_FENCE), state(Blocks.LANTERN), Blocks.JUNGLE_DOOR, Blocks.BAMBOO_TRAPDOOR),
			new Garden(List.of(Blocks.POTTED_BAMBOO, Blocks.POTTED_JUNGLE_SAPLING, Blocks.POTTED_BLUE_ORCHID,
				Blocks.POTTED_FLOWERING_AZALEA), flowers(Blocks.BLUE_ORCHID, Blocks.POPPY, Blocks.ALLIUM), state(
					Blocks.GRASS_BLOCK), leaves(Blocks.JUNGLE_LEAVES), Blocks.VINE.defaultBlockState().setValue(
						VineBlock.UP, true)),
			grass());
	}

	/** White calcite framed in cherry wood under dark tiles, with pink paint and petals. */
	private static StationStyle cherry() {
		List<BlockState> flowers = new java.util.ArrayList<>(flowers(Blocks.PINK_TULIP, Blocks.ALLIUM));
		for (int petals = 2; petals <= 4; petals++)
			flowers.add(Blocks.PINK_PETALS.defaultBlockState().setValue(PinkPetalsBlock.AMOUNT, petals));
		return new StationStyle("cherry",
			new Walls(create("cut_calcite_bricks"), state(Blocks.CHERRY_PLANKS), state(Blocks.STONE_BRICKS),
				Blocks.STONE_BRICK_SLAB, state(Blocks.STRIPPED_CHERRY_LOG), Blocks.CHERRY_STAIRS, state(
					Blocks.PINK_TERRACOTTA), create("cherry_window")),
			new Floors(state(Blocks.CHERRY_PLANKS), state(Blocks.BIRCH_PLANKS), create("cut_calcite"), create(
				"polished_cut_calcite"), state(Blocks.PINK_TERRACOTTA), Paving.CHECKER),
			new Roof(Blocks.DEEPSLATE_TILE_STAIRS, Blocks.DEEPSLATE_TILE_SLAB, state(Blocks.DEEPSLATE_TILES)), Wood.of(
				"cherry").roof(), Wood.of("cherry"),
			Paint.of(DyeColor.PINK, DyeColor.WHITE, DyeColor.PINK),
			new Dress(Blocks.PINK_WALL_BANNER, layers("flower", DyeColor.WHITE, "border", DyeColor.WHITE), state(
				Blocks.CHERRY_FENCE), state(Blocks.LANTERN), Blocks.CHERRY_DOOR, Blocks.CHERRY_TRAPDOOR),
			new Garden(List.of(Blocks.POTTED_CHERRY_SAPLING, Blocks.POTTED_PINK_TULIP, Blocks.POTTED_ALLIUM,
				Blocks.POTTED_AZURE_BLUET), List.copyOf(flowers), state(Blocks.GRASS_BLOCK), leaves(Blocks.CHERRY_LEAVES),
				null),
			grass());
	}

	/** Mud brick and dark oak on mossy plinths under weathered copper, hung with roots, in cyan and white. */
	private static StationStyle swamp() {
		return new StationStyle("swamp",
			new Walls(state(Blocks.MUD_BRICKS), state(Blocks.PACKED_MUD), state(Blocks.MOSSY_STONE_BRICKS),
				Blocks.MOSSY_STONE_BRICK_SLAB, state(Blocks.STRIPPED_DARK_OAK_LOG), Blocks.MUD_BRICK_STAIRS, create(
					"cut_veridium_bricks"), create("dark_oak_window")),
			new Floors(state(Blocks.MANGROVE_PLANKS), state(Blocks.DARK_OAK_PLANKS), state(Blocks.MUD_BRICKS), state(
				Blocks.PACKED_MUD), state(Blocks.LIME_TERRACOTTA), Paving.SPECKLE),
			roof("create:waxed_weathered_copper_shingle"), roof("create:waxed_weathered_copper_shingle"), Wood.of(
				"mangrove"),
			Paint.of(DyeColor.CYAN, DyeColor.WHITE, DyeColor.LIME),
			new Dress(Blocks.GREEN_WALL_BANNER, layers("stripe_bottom", DyeColor.BROWN, "border", DyeColor.LIME), state(
				Blocks.MANGROVE_FENCE), state(Blocks.LANTERN), Blocks.MANGROVE_DOOR, Blocks.MANGROVE_TRAPDOOR),
			new Garden(List.of(Blocks.POTTED_MANGROVE_PROPAGULE, Blocks.POTTED_BLUE_ORCHID, Blocks.POTTED_BROWN_MUSHROOM),
				flowers(Blocks.BLUE_ORCHID, Blocks.FERN), state(Blocks.GRASS_BLOCK), leaves(Blocks.MANGROVE_LEAVES), state(
					Blocks.HANGING_ROOTS)),
			grass());
	}

	/** Whitewash with blue courses under a blue roof, birch joinery and sea lanterns, on sand. */
	private static StationStyle coastal() {
		return new StationStyle("coastal",
			new Walls(state(Blocks.WHITE_CONCRETE), create("polished_cut_asurine"), state(Blocks.SANDSTONE),
				Blocks.SANDSTONE_SLAB, create("calcite_pillar"), createBlock("polished_cut_calcite_stairs"), state(
					Blocks.LIGHT_BLUE_TERRACOTTA), create("birch_window")),
			new Floors(state(Blocks.BIRCH_PLANKS), state(Blocks.STRIPPED_BIRCH_WOOD), state(Blocks.SMOOTH_SANDSTONE),
				state(Blocks.CUT_SANDSTONE), state(Blocks.LIGHT_BLUE_CONCRETE), Paving.STRIPES),
			roof("create:cut_asurine_brick"), roof("create:cut_asurine_brick"), Wood.of("birch"),
			Paint.of(DyeColor.BLUE, DyeColor.WHITE, DyeColor.LIGHT_BLUE),
			new Dress(Blocks.LIGHT_BLUE_WALL_BANNER, layers("stripe_middle", DyeColor.WHITE, "stripe_bottom",
				DyeColor.BLUE), state(Blocks.BIRCH_FENCE), state(Blocks.SEA_LANTERN), Blocks.BIRCH_DOOR,
				Blocks.BIRCH_TRAPDOOR),
			new Garden(List.of(Blocks.POTTED_AZURE_BLUET, Blocks.POTTED_CORNFLOWER, Blocks.POTTED_WHITE_TULIP), flowers(
				Blocks.AZURE_BLUET, Blocks.CORNFLOWER, Blocks.OXEYE_DAISY), state(Blocks.GRASS_BLOCK), leaves(
					Blocks.BIRCH_LEAVES), null),
			new Ground(state(Blocks.SAND), state(Blocks.SANDSTONE)));
	}

	/** Mushroom stem under a roof of red cap, with dark beams and shroomlights, on mycelium. */
	private static StationStyle mushroom() {
		Roof cap = new Roof(Blocks.RED_NETHER_BRICK_STAIRS, Blocks.RED_NETHER_BRICK_SLAB, state(
			Blocks.RED_MUSHROOM_BLOCK), Lay.STEPPED);
		return new StationStyle("mushroom",
			new Walls(state(Blocks.MUSHROOM_STEM), state(Blocks.BROWN_MUSHROOM_BLOCK), state(Blocks.COBBLESTONE),
				Blocks.COBBLESTONE_SLAB, state(Blocks.STRIPPED_DARK_OAK_LOG), Blocks.DARK_OAK_STAIRS, state(
					Blocks.RED_MUSHROOM_BLOCK), create("dark_oak_window")),
			new Floors(state(Blocks.SPRUCE_PLANKS), state(Blocks.BROWN_MUSHROOM_BLOCK), create("cut_scoria"), create(
				"polished_cut_scoria"), state(Blocks.WHITE_TERRACOTTA), Paving.SPECKLE),
			cap, cap, Wood.of("dark_oak"),
			Paint.of(DyeColor.RED, DyeColor.WHITE, DyeColor.PURPLE),
			new Dress(Blocks.RED_WALL_BANNER, layers("circle", DyeColor.WHITE, "curly_border", DyeColor.WHITE), state(
				Blocks.DARK_OAK_FENCE), state(Blocks.SHROOMLIGHT), Blocks.CRIMSON_DOOR, Blocks.CRIMSON_TRAPDOOR),
			new Garden(List.of(Blocks.POTTED_RED_MUSHROOM, Blocks.POTTED_BROWN_MUSHROOM), flowers(Blocks.RED_MUSHROOM,
				Blocks.BROWN_MUSHROOM), state(Blocks.MYCELIUM), null, null),
			new Ground(state(Blocks.MYCELIUM), state(Blocks.DIRT)));
	}

	/** White quartz on black stone with brass under green copper, in red and black, for great stations only. */
	private static StationStyle deco() {
		return new StationStyle("deco",
			new Walls(state(Blocks.QUARTZ_BRICKS), state(Blocks.POLISHED_BLACKSTONE), state(Blocks.POLISHED_BLACKSTONE),
				Blocks.POLISHED_BLACKSTONE_SLAB, state(Blocks.QUARTZ_PILLAR), Blocks.SMOOTH_QUARTZ_STAIRS, create(
					"brass_block"), create("horizontal_framed_glass")),
			new Floors(state(Blocks.SMOOTH_QUARTZ), state(Blocks.POLISHED_BLACKSTONE), state(Blocks.SMOOTH_STONE), create(
				"polished_cut_calcite"), state(Blocks.YELLOW_CONCRETE), Paving.CHECKER),
			roof("create:waxed_oxidized_copper_tile"), roof("create:waxed_oxidized_copper_tile"), Wood.of("dark_oak"),
			Paint.of(DyeColor.RED, DyeColor.BLACK, DyeColor.YELLOW),
			new Dress(Blocks.BLACK_WALL_BANNER, layers("rhombus", DyeColor.YELLOW, "stripe_center", DyeColor.YELLOW,
				"border", DyeColor.YELLOW), create("brass_bars"), state(Blocks.LANTERN), Blocks.DARK_OAK_DOOR, null),
			new Garden(List.of(Blocks.POTTED_BAMBOO, Blocks.POTTED_WHITE_TULIP, Blocks.POTTED_LILY_OF_THE_VALLEY), flowers(
				Blocks.WHITE_TULIP, Blocks.LILY_OF_THE_VALLEY), state(Blocks.GRASS_BLOCK), leaves(Blocks.OAK_LEAVES), null),
			grass());
	}

	private static Ground grass() {
		return new Ground(state(Blocks.GRASS_BLOCK), state(Blocks.DIRT));
	}

	private static BlockState state(Block block) {
		return block.defaultBlockState();
	}

	private static BlockState create(String name) {
		return createBlock(name).defaultBlockState();
	}

	private static Block createBlock(String name) {
		return Materials.create(name, Blocks.STONE_BRICKS);
	}

	/** A roof of the stairs, slabs and blocks of one material: "create:copper_shingle" has "…_stairs", "…_slab", "…s". */
	private static Roof roof(String material) {
		return new Roof(Materials.block(material + "_stairs", Blocks.STONE_BRICK_STAIRS), Materials.block(material
			+ "_slab", Blocks.STONE_BRICK_SLAB), Materials.state(material + "s", Blocks.STONE_BRICKS));
	}

	/** Leaves for hedges, which stay without a tree. */
	private static BlockState leaves(Block leaves) {
		return leaves.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
	}

	private static List<BlockState> flowers(Block... flowers) {
		return Arrays.stream(flowers).map(Block::defaultBlockState).toList();
	}

	/** Banner layers from pairs of a vanilla pattern's name and a colour. */
	private static List<BannerLayer> layers(Object... pairs) {
		BannerLayer[] layers = new BannerLayer[pairs.length / 2];
		for (int i = 0; i < layers.length; i++)
			layers[i] = new BannerLayer("minecraft:" + pairs[2 * i], (DyeColor) pairs[2 * i + 1]);
		return List.of(layers);
	}
}
