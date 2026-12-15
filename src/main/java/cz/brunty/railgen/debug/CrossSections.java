package cz.brunty.railgen.debug;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import javax.imageio.ImageIO;

import com.simibubi.create.content.trains.track.FakeTrackBlock;
import com.simibubi.create.content.trains.track.ITrackBlock;

import cz.brunty.railgen.plan.Route;
import cz.brunty.railgen.world.PathModel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;

/**
 * Contact sheets of slices across a generated route, each perpendicular to the track with the loading gauge
 * outlined: the deepest cutting, the highest embankment, both sides of every change between ground, bridge and
 * tunnel, and the piers. One look shows how the line sits in the terrain at every kind of place.
 */
final class CrossSections {

	private static final int HALF_WIDTH = 12;
	private static final int BELOW = 12;
	private static final int ABOVE = 17;
	private static final int SCALE = 8;
	private static final int LABEL = 14;
	private static final int GAP = 6;
	private static final int PER_ROW = 6;
	private static final int ROWS = 4;
	/** Blocks of track between a change of mode and the slices on either side of it. */
	private static final int BESIDE_CHANGE = 2;
	/** Piers nearer to the last one drawn than this are skipped; a viaduct is solid for blocks around a pier. */
	private static final int PIER_SPACING = 6;
	private static final int SKY = 0xDCEBFA;
	private static final int FRAME = 0x303030;
	private static final int GAUGE = 0xD01010;
	private static final int TRACK = 0xE01010;

	private static final String GLYPHS = "0123456789-CFGBTP>";
	/** Three by five pixels each, row by row from the top. */
	private static final int[] BITS = { 0b111101101101111, 0b010110010010111, 0b111001111100111, 0b111001111001111,
		0b101101111001001, 0b111100111001111, 0b111100111101111, 0b111001010010010, 0b111101111101111,
		0b111101111001111, 0b000000111000000, 0b111100100100111, 0b111100110100100, 0b111100101101111,
		0b110101110101110, 0b111010010010010, 0b111101111100100, 0b100010001010100 };

	private record Slice(int sample, String label) {}

	private CrossSections() {}

	/** Writes {@code <base>-cross-<page>.png} and returns how many slices were drawn. */
	static int write(ServerLevel level, Route route, Path base) throws IOException {
		PathModel model = PathModel.of(route.layout());
		List<Slice> slices = choose(level, model);
		int perPage = PER_ROW * ROWS;
		for (int page = 0; page * perPage < slices.size(); page++) {
			List<Slice> shown = slices.subList(page * perPage, Math.min(slices.size(), (page + 1) * perPage));
			ImageIO.write(sheet(level, model, shown), "png", base.resolveSibling(base.getFileName() + "-cross-"
				+ (page + 1) + ".png").toFile());
		}
		return slices.size();
	}

	/** The slices worth looking at, in the order of a journey along the route. */
	private static List<Slice> choose(ServerLevel level, PathModel model) {
		List<Slice> slices = new ArrayList<>();
		int deepestCut = -1;
		int highestFill = -1;
		double cut = 0.5;
		double fill = 0.5;
		List<Integer> stations = new ArrayList<>();
		int last = Integer.MIN_VALUE;
		for (int i = 0; i < model.sampleCount(); i++) {
			double[] s = model.sample(i);
			if ((int) Math.floor(s[3]) == last || !loaded(level, s))
				continue;
			last = (int) Math.floor(s[3]);
			stations.add(i);
			if (EarthworkMetrics.mode(s) != EarthworkMetrics.Mode.GROUND || Double.isNaN(s[6]))
				continue;
			double above = s[6] - (EarthworkMetrics.trackY(s) - 1);
			if (above > cut) {
				cut = above;
				deepestCut = i;
			}
			if (-above > fill) {
				fill = -above;
				highestFill = i;
			}
		}
		int lastPier = Integer.MIN_VALUE;
		for (int k = 0; k < stations.size(); k++) {
			int i = stations.get(k);
			double[] s = model.sample(i);
			EarthworkMetrics.Mode mode = EarthworkMetrics.mode(s);
			if (i == deepestCut)
				slices.add(new Slice(i, "C" + Math.round(cut)));
			if (i == highestFill)
				slices.add(new Slice(i, "F" + Math.round(fill)));
			if (k + 1 < stations.size()) {
				EarthworkMetrics.Mode next = EarthworkMetrics.mode(model.sample(stations.get(k + 1)));
				if (next != mode) {
					String label = letter(mode) + ">" + letter(next);
					slices.add(new Slice(stations.get(Math.max(0, k + 1 - BESIDE_CHANGE)), label));
					slices.add(new Slice(stations.get(Math.min(stations.size() - 1, k + BESIDE_CHANGE)), label));
				}
			}
			if (mode == EarthworkMetrics.Mode.BRIDGE && k - lastPier >= PIER_SPACING && pier(level, s)) {
				slices.add(new Slice(i, "P"));
				lastPier = k;
			}
		}
		slices.sort((a, b) -> Integer.compare(a.sample(), b.sample()));
		return slices;
	}

	private static String letter(EarthworkMetrics.Mode mode) {
		return mode.name().substring(0, 1);
	}

	/** Whether something built carries the deck here: a block two beside the centre line, well below the deck. */
	private static boolean pier(ServerLevel level, double[] s) {
		int y = EarthworkMetrics.trackY(s);
		BlockPos leg = BlockPos.containing(s[0] - 2 * s[5], y - 5, s[2] + 2 * s[4]);
		BlockState state = level.getBlockState(leg);
		return !state.isAir() && state.getFluidState().isEmpty() && !EarthworkMetrics.natural(state)
			&& !state.canBeReplaced();
	}

	private static boolean loaded(ServerLevel level, double[] s) {
		return level.getChunkSource().getChunkNow((int) Math.floor(s[0]) >> 4, (int) Math.floor(s[2]) >> 4) != null;
	}

	private static BufferedImage sheet(ServerLevel level, PathModel model, List<Slice> slices) {
		int tileWidth = (2 * HALF_WIDTH + 1) * SCALE;
		int tileHeight = (BELOW + ABOVE + 1) * SCALE + LABEL;
		int rows = (slices.size() + PER_ROW - 1) / PER_ROW;
		BufferedImage img = new BufferedImage(GAP + PER_ROW * (tileWidth + GAP), GAP + rows * (tileHeight + GAP),
			BufferedImage.TYPE_INT_RGB);
		for (int x = 0; x < img.getWidth(); x++)
			for (int y = 0; y < img.getHeight(); y++)
				img.setRGB(x, y, FRAME);
		for (int k = 0; k < slices.size(); k++) {
			int left = GAP + (k % PER_ROW) * (tileWidth + GAP);
			int topEdge = GAP + (k / PER_ROW) * (tileHeight + GAP);
			double[] s = model.sample(slices.get(k).sample());
			text(img, left + 2, topEdge + 2, slices.get(k).label() + " " + (int) Math.floor(s[3]));
			tile(level, img, left, topEdge + LABEL, s);
		}
		return img;
	}

	/** One slice: left of the track on the left when looking along the route. */
	private static void tile(ServerLevel level, BufferedImage img, int left, int topEdge, double[] s) {
		int y = EarthworkMetrics.trackY(s);
		BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
		for (int across = -HALF_WIDTH; across <= HALF_WIDTH; across++) {
			int x = (int) Math.floor(s[0] - across * s[5]);
			int z = (int) Math.floor(s[2] + across * s[4]);
			boolean known = level.getChunkSource().getChunkNow(x >> 4, z >> 4) != null;
			for (int up = -BELOW; up <= ABOVE; up++) {
				int color = FRAME;
				if (known) {
					BlockState state = level.getBlockState(at.set(x, y + up, z));
					color = color(level, at, state);
				}
				fill(img, left + (across + HALF_WIDTH) * SCALE, topEdge + (ABOVE - up) * SCALE, SCALE, SCALE, color);
			}
		}
		int clearance = EarthworkMetrics.mode(s) == EarthworkMetrics.Mode.TUNNEL ? 6 : 5;
		int x0 = left + (HALF_WIDTH - 2) * SCALE;
		int x1 = left + (HALF_WIDTH + 3) * SCALE - 1;
		int y0 = topEdge + (ABOVE - clearance) * SCALE;
		int y1 = topEdge + (ABOVE + 1) * SCALE - 1;
		fill(img, x0, y0, x1 - x0 + 1, 1, GAUGE);
		fill(img, x0, y1, x1 - x0 + 1, 1, GAUGE);
		fill(img, x0, y0, 1, y1 - y0 + 1, GAUGE);
		fill(img, x1, y0, 1, y1 - y0 + 1, GAUGE);
	}

	private static int color(ServerLevel level, BlockPos pos, BlockState state) {
		if (state.isAir())
			return SKY;
		if (state.getBlock() instanceof ITrackBlock || state.getBlock() instanceof FakeTrackBlock)
			return TRACK;
		MapColor map = state.getMapColor(level, pos);
		return map == MapColor.NONE ? 0xB0B0B0 : map.col;
	}

	private static void fill(BufferedImage img, int x, int y, int width, int height, int color) {
		for (int px = x; px < x + width; px++)
			for (int py = y; py < y + height; py++)
				img.setRGB(px, py, color);
	}

	private static void text(BufferedImage img, int x, int y, String text) {
		for (int k = 0; k < text.length(); k++) {
			int glyph = GLYPHS.indexOf(text.charAt(k));
			if (glyph < 0)
				continue;
			for (int bit = 0; bit < 15; bit++)
				if ((BITS[glyph] >> (14 - bit) & 1) != 0)
					fill(img, x + k * 8 + (bit % 3) * 2, y + (bit / 3) * 2, 2, 2, 0xFFFFFF);
		}
	}
}
