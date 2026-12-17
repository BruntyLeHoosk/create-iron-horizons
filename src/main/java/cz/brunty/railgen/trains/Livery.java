package cz.brunty.railgen.trains;

import net.minecraft.world.item.DyeColor;

/**
 * The colours of a regional train. Its body is concrete in {@code main} below the windows; {@code upper} is the
 * body above them and {@code pillar} stands between them, both the names of blocks. {@code face}, the apron below
 * the headlights, and {@code roof} name a block that has stairs and slabs, as in {@code <name>_stairs}.
 * {@code mapColor} is the train's colour on the railway map.
 */
public record Livery(DyeColor main, int mapColor, String upper, String pillar, String face, String roof) {

	private static final String ANDESITE = "create:polished_cut_andesite";
	private static final String CALCITE = "create:polished_cut_calcite";
	private static final String DEEPSLATE = "create:polished_cut_deepslate";
	private static final String BLACKSTONE = "polished_blackstone";
	private static final String QUARTZ = "smooth_quartz";
	private static final String SANDSTONE = "smooth_sandstone";

	/** In the order the trains are numbered. */
	private static final Livery[] LIVERIES = {
		new Livery(DyeColor.RED, 0xFF5A4F, "red_concrete", "black_concrete", QUARTZ, DEEPSLATE),
		new Livery(DyeColor.BLUE, 0x5B8CFF, "white_concrete", "white_concrete", QUARTZ, ANDESITE),
		new Livery(DyeColor.GREEN, 0x4ED168, "green_concrete", "yellow_concrete", SANDSTONE, DEEPSLATE),
		new Livery(DyeColor.ORANGE, 0xFF9F43, "black_concrete", "black_concrete", BLACKSTONE, DEEPSLATE),
		new Livery(DyeColor.PURPLE, 0xB07CFF, "light_gray_concrete", "light_gray_concrete", CALCITE, ANDESITE),
		new Livery(DyeColor.CYAN, 0x3FD4E0, "cyan_concrete", "gray_concrete", DEEPSLATE, CALCITE),
		new Livery(DyeColor.YELLOW, 0xFFE14D, "blue_concrete", "blue_concrete", QUARTZ, ANDESITE),
		new Livery(DyeColor.MAGENTA, 0xFF6BD5, "magenta_concrete", "black_concrete", BLACKSTONE, DEEPSLATE),
		new Livery(DyeColor.LIME, 0xA3E635, "gray_concrete", "gray_concrete", ANDESITE, DEEPSLATE),
		new Livery(DyeColor.LIGHT_BLUE, 0x7CC8FF, "light_blue_concrete", "blue_concrete", QUARTZ, CALCITE),
		new Livery(DyeColor.PINK, 0xFF9EC8, "pink_concrete", "white_concrete", CALCITE, ANDESITE),
		new Livery(DyeColor.BROWN, 0xC08A5B, SANDSTONE, SANDSTONE, "smooth_red_sandstone", "waxed_cut_copper") };

	public static final int COUNT = LIVERIES.length;

	/** The livery of regional train {@code number}, counted from 1; beyond the last they begin again. */
	public static Livery of(int number) {
		return LIVERIES[Math.floorMod(number - 1, COUNT)];
	}
}
