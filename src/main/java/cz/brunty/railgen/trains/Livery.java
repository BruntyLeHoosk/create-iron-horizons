package cz.brunty.railgen.trains;

import net.minecraft.world.item.DyeColor;

/**
 * The colours of a regional train: its body of concrete in {@code main}, the band below its windows, which the
 * benches inside are cut from, and its roof. {@code band} and {@code roof} name a family of blocks that has stairs
 * and slabs, as in {@code <family>_stairs}. {@code mapColor} is the train's colour on the railway map.
 */
public record Livery(DyeColor main, int mapColor, String band, String roof) {

	private static final String QUARTZ = "smooth_quartz";
	private static final String SANDSTONE = "smooth_sandstone";
	private static final String BLACKSTONE = "polished_blackstone";
	private static final String DEEPSLATE = "polished_deepslate";
	private static final String ANDESITE = "polished_andesite";
	private static final String TILE = "deepslate_tile";
	private static final String PRISMARINE = "dark_prismarine";
	private static final String COPPER = "waxed_cut_copper";

	/** In the order the trains are numbered. */
	private static final Livery[] LIVERIES = {
		new Livery(DyeColor.RED, 0xFF5A4F, QUARTZ, TILE),
		new Livery(DyeColor.BLUE, 0x5B8CFF, QUARTZ, ANDESITE),
		new Livery(DyeColor.GREEN, 0x4ED168, SANDSTONE, DEEPSLATE),
		new Livery(DyeColor.ORANGE, 0xFF9F43, BLACKSTONE, ANDESITE),
		new Livery(DyeColor.PURPLE, 0xB07CFF, QUARTZ, BLACKSTONE),
		new Livery(DyeColor.CYAN, 0x3FD4E0, QUARTZ, PRISMARINE),
		new Livery(DyeColor.YELLOW, 0xFFE14D, BLACKSTONE, TILE),
		new Livery(DyeColor.MAGENTA, 0xFF6BD5, QUARTZ, DEEPSLATE),
		new Livery(DyeColor.LIME, 0xA3E635, DEEPSLATE, ANDESITE),
		new Livery(DyeColor.LIGHT_BLUE, 0x7CC8FF, QUARTZ, PRISMARINE),
		new Livery(DyeColor.PINK, 0xFF9EC8, QUARTZ, TILE),
		new Livery(DyeColor.BROWN, 0xC08A5B, SANDSTONE, COPPER) };

	public static final int COUNT = LIVERIES.length;

	/** The livery of regional train {@code number}, counted from 1; beyond the last they begin again. */
	public static Livery of(int number) {
		return LIVERIES[Math.floorMod(number - 1, COUNT)];
	}

	/** The seats' colour: grey, or light grey on a band as dark as the grey. */
	public DyeColor seats() {
		return band.equals(QUARTZ) || band.equals(SANDSTONE) ? DyeColor.GRAY : DyeColor.LIGHT_GRAY;
	}
}
