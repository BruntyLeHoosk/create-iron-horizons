package cz.brunty.railgen.debug;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import javax.imageio.ImageIO;

import com.simibubi.create.content.trains.track.ITrackBlock;

import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.plan.Layout;
import cz.brunty.railgen.plan.Route;
import cz.brunty.railgen.plan.Terrain;
import cz.brunty.railgen.world.PathModel;
import cz.brunty.railgen.world.Plans;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;

/** Debug images of a generated route: a top-down map of the world around it and its height profile. */
final class MapImages {

	private static final int MARGIN = 24;
	private static final int TRACK = 0xE01010;
	private static final int TRACK_HIDDEN = 0xFF00FF;
	private static final int BED = 0xB4B4BE;
	private static final int MASONRY = 0x7A4A44;
	private static final int FILL = 0x8C7A64;

	private MapImages() {}

	static void write(ServerLevel level, Route route, Hub[] ends, Path base) throws IOException {
		Layout layout = route.layout();
		int minX = Math.min(layout.minX(), Math.min(ends[0].x() - ends[0].halfX(), ends[1].x() - ends[1].halfX())) - MARGIN;
		int maxX = Math.max(layout.maxX(), Math.max(ends[0].x() + ends[0].halfX(), ends[1].x() + ends[1].halfX())) + MARGIN;
		int minZ = Math.min(layout.minZ(), Math.min(ends[0].z() - ends[0].halfZ(), ends[1].z() - ends[1].halfZ())) - MARGIN;
		int maxZ = Math.max(layout.maxZ(), Math.max(ends[0].z() + ends[0].halfZ(), ends[1].z() + ends[1].halfZ())) + MARGIN;
		ImageIO.write(topDown(level, minX, minZ, maxX, maxZ, layout), "png", base.resolveSibling(base.getFileName()
			+ "-map.png").toFile());
		ImageIO.write(profile(level, layout), "png", base.resolveSibling(base.getFileName() + "-profile.png").toFile());
		ImageIO.write(side(level, layout), "png", base.resolveSibling(base.getFileName() + "-side.png").toFile());
	}

	/** The world's blocks in the vertical slice along the track centre line, 1 pixel per block. */
	private static BufferedImage side(ServerLevel level, Layout layout) {
		List<Layout.Block> blocks = layout.blocks();
		int lo = layout.minY() - 24;
		int hi = layout.maxY() + 16;
		double[] arc = new double[blocks.size()];
		for (int i = 1; i < blocks.size(); i++)
			arc[i] = arc[i - 1] + Math.hypot(blocks.get(i).x() - blocks.get(i - 1).x(), blocks.get(i).z() - blocks.get(
				i - 1).z());
		int width = (int) Math.ceil(arc[arc.length - 1]) + 1;
		BufferedImage img = new BufferedImage(width, hi - lo + 1, BufferedImage.TYPE_INT_RGB);
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		int k = 0;
		for (int px = 0; px < width; px++) {
			while (k < blocks.size() - 2 && arc[k + 1] < px)
				k++;
			Layout.Block a = blocks.get(k);
			Layout.Block b = blocks.get(Math.min(k + 1, blocks.size() - 1));
			double span = Math.max(1e-6, arc[Math.min(k + 1, blocks.size() - 1)] - arc[k]);
			double f = Math.max(0, Math.min(1, (px - arc[k]) / span));
			int x = (int) Math.floor(a.x() + 0.5 + (b.x() - a.x()) * f);
			int z = (int) Math.floor(a.z() + 0.5 + (b.z() - a.z()) * f);
			boolean loaded = level.getChunkSource().getChunkNow(x >> 4, z >> 4) != null;
			for (int y = lo; y <= hi; y++) {
				int rgb = 0x303030;
				if (loaded) {
					BlockState state = level.getBlockState(pos.set(x, y, z));
					rgb = sideColor(level, pos, state);
				}
				img.setRGB(px, hi - y, rgb);
			}
		}
		return img;
	}

	private static int sideColor(ServerLevel level, BlockPos pos, BlockState state) {
		if (state.isAir())
			return 0xF4F4F4;
		if (!state.getFluidState().isEmpty())
			return 0x3B6FD6;
		if (state.getBlock() instanceof ITrackBlock)
			return TRACK;
		if (state.is(Blocks.POLISHED_ANDESITE))
			return BED;
		if (state.is(Blocks.STONE_BRICKS))
			return MASONRY;
		if (state.is(Blocks.COBBLESTONE))
			return FILL;
		MapColor map = state.getMapColor(level, pos);
		return map == MapColor.NONE ? 0xC8C8C8 : map.col;
	}

	/** The hub in 3D, with the terrain above its buildings cut away. */
	static void writeHub3d(ServerLevel level, Hub hub, Path file) throws IOException {
		BufferedImage img = Isometric.render(level, hub.x() - hub.halfX() - 4, hub.y() - 14, hub.z() - hub.halfZ() - 4,
			hub.x() + hub.halfX() + 4, hub.y() + 34, hub.z() + hub.halfZ() + 4, p -> true);
		ImageIO.write(img, "png", file.toFile());
	}

	/**
	 * 3D views of the first bridge and the first tunnel of a route: the track and everything within a few blocks of
	 * it, with the ground above the track cut away so tunnels show their inside.
	 */
	static void writeSections(ServerLevel level, Route route, Path base) throws IOException {
		PathModel model = PathModel.of(route.layout());
		int bridge = -1;
		int tunnel = -1;
		for (int i = 0; i < model.sampleCount(); i++) {
			double[] s = model.sample(i);
			int x = (int) Math.floor(s[0]);
			int y = (int) Math.floor(s[1] + 1e-4);
			int z = (int) Math.floor(s[2]);
			if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null)
				continue;
			if (bridge < 0 && !level.getBlockState(new BlockPos(x, y - 1, z)).is(Blocks.GRAVEL)
				&& level.getBlockState(new BlockPos(x, y - 3, z)).isAir()
				&& level.getBlockState(new BlockPos(x, y - 5, z)).isAir()
				&& level.getBlockState(new BlockPos(x, y - 7, z)).isAir())
				bridge = i;
			if (tunnel < 0 && !level.getBlockState(new BlockPos(x, y + 7, z)).isAir()
				&& !level.getBlockState(new BlockPos(x, y + 10, z)).isAir())
				tunnel = i;
		}
		if (bridge >= 0)
			ImageIO.write(section(level, model, bridge, 9), "png", base.resolveSibling(base.getFileName()
				+ "-bridge.png").toFile());
		if (tunnel >= 0)
			ImageIO.write(section(level, model, tunnel, 5), "png", base.resolveSibling(base.getFileName()
				+ "-tunnel.png").toFile());
	}

	private static BufferedImage section(ServerLevel level, PathModel model, int around, int cutAbove) {
		double[] centre = model.sample(around);
		java.util.Map<Long, Integer> tops = new java.util.HashMap<>();
		int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
		int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
		for (int i = 0; i < model.sampleCount(); i++) {
			double[] s = model.sample(i);
			if (Math.abs(s[3] - centre[3]) > 40)
				continue;
			int bx = (int) Math.floor(s[0]);
			int bz = (int) Math.floor(s[2]);
			int by = (int) Math.floor(s[1] + 1e-4);
			for (int dx = -7; dx <= 7; dx++)
				for (int dz = -7; dz <= 7; dz++)
					if (dx * dx + dz * dz <= 49)
						tops.merge(ChunkPosKey.of(bx + dx, bz + dz), by + cutAbove, Math::max);
			minX = Math.min(minX, bx - 7);
			maxX = Math.max(maxX, bx + 7);
			minZ = Math.min(minZ, bz - 7);
			maxZ = Math.max(maxZ, bz + 7);
			minY = Math.min(minY, by - 24);
			maxY = Math.max(maxY, by + cutAbove);
		}
		return Isometric.render(level, minX, minY, minZ, maxX, maxY, maxZ, p -> {
			Integer top = tops.get(ChunkPosKey.of(p.getX(), p.getZ()));
			return top != null && p.getY() <= top;
		});
	}

	private static final class ChunkPosKey {
		static long of(int x, int z) {
			return ((long) x << 32) ^ (z & 0xFFFFFFFFL);
		}
	}

	/** Top-down view of a hub, 3 pixels per block. */
	static void writeHub(ServerLevel level, Hub hub, Path file) throws IOException {
		int scale = 3;
		BufferedImage small = topDown(level, hub.x() - hub.halfX() - 8, hub.z() - hub.halfZ() - 8, hub.x() + hub.halfX() + 8,
			hub.z() + hub.halfZ() + 8, null);
		BufferedImage img = new BufferedImage(small.getWidth() * scale, small.getHeight() * scale,
			BufferedImage.TYPE_INT_RGB);
		for (int x = 0; x < img.getWidth(); x++)
			for (int y = 0; y < img.getHeight(); y++)
				img.setRGB(x, y, small.getRGB(x / scale, y / scale));
		ImageIO.write(img, "png", file.toFile());
	}

	private static BufferedImage topDown(ServerLevel level, int minX, int minZ, int maxX, int maxZ, Layout layout) {
		BufferedImage img = new BufferedImage(maxX - minX + 1, maxZ - minZ + 1, BufferedImage.TYPE_INT_RGB);
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int x = minX; x <= maxX; x++)
			for (int z = minZ; z <= maxZ; z++) {
				int rgb = 0;
				if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) != null) {
					int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
					BlockState state = level.getBlockState(pos.set(x, top, z));
					rgb = color(level, pos, state, top);
				}
				img.setRGB(x - minX, z - minZ, rgb);
			}
		for (Layout.Block b : layout == null ? List.<Layout.Block>of() : layout.blocks()) {
			int px = b.x() - minX;
			int pz = b.z() - minZ;
			if (level.getChunkSource().getChunkNow(b.x() >> 4, b.z() >> 4) == null)
				continue;
			boolean visible = level.getHeight(Heightmap.Types.WORLD_SURFACE, b.x(), b.z()) - 1 <= b.y();
			img.setRGB(px, pz, visible ? TRACK : TRACK_HIDDEN);
		}
		return img;
	}

	private static int color(ServerLevel level, BlockPos pos, BlockState state, int y) {
		if (state.getBlock() instanceof ITrackBlock)
			return TRACK;
		if (state.is(Blocks.POLISHED_ANDESITE))
			return BED;
		if (state.is(Blocks.STONE_BRICKS))
			return MASONRY;
		if (state.is(Blocks.COBBLESTONE))
			return FILL;
		MapColor map = state.getMapColor(level, pos);
		int col = map == MapColor.NONE ? 0x202020 : map.col;
		double shade = Math.max(0.45, Math.min(1.25, 0.75 + (y - 64) / 120.0));
		int r = (int) Math.min(255, ((col >> 16) & 255) * shade);
		int g = (int) Math.min(255, ((col >> 8) & 255) * shade);
		int b = (int) Math.min(255, (col & 255) * shade);
		return (r << 16) | (g << 8) | b;
	}

	/** Height along the route: original terrain (green, water blue) and the track (black), 2 pixels per block. */
	private static BufferedImage profile(ServerLevel level, Layout layout) {
		Terrain terrain = Plans.get(level).terrain();
		List<Layout.Block> blocks = layout.blocks();
		double[] arc = new double[blocks.size()];
		for (int i = 1; i < blocks.size(); i++)
			arc[i] = arc[i - 1] + Math.hypot(blocks.get(i).x() - blocks.get(i - 1).x(), blocks.get(i).z() - blocks.get(
				i - 1).z());
		int width = (int) Math.ceil(arc[arc.length - 1]) + 1;
		int[] ground = new int[width];
		int[] water = new int[width];
		int[] track = new int[width];
		int lo = Integer.MAX_VALUE;
		int hi = Integer.MIN_VALUE;
		int k = 0;
		for (int px = 0; px < width; px++) {
			while (k < blocks.size() - 2 && arc[k + 1] < px)
				k++;
			Layout.Block a = blocks.get(k);
			Layout.Block b = blocks.get(Math.min(k + 1, blocks.size() - 1));
			double span = Math.max(1e-6, arc[Math.min(k + 1, blocks.size() - 1)] - arc[k]);
			double f = Math.max(0, Math.min(1, (px - arc[k]) / span));
			int x = (int) Math.round(a.x() + (b.x() - a.x()) * f);
			int z = (int) Math.round(a.z() + (b.z() - a.z()) * f);
			track[px] = (int) Math.round(a.y() + (b.y() - a.y()) * f);
			water[px] = terrain.surface(x, z);
			ground[px] = terrain.floor(x, z);
			lo = Math.min(lo, Math.min(ground[px], track[px]));
			hi = Math.max(hi, Math.max(water[px], track[px]));
		}
		lo -= 4;
		hi += 8;
		int scale = 2;
		BufferedImage img = new BufferedImage(width, (hi - lo) * scale, BufferedImage.TYPE_INT_RGB);
		for (int px = 0; px < width; px++)
			for (int py = 0; py < img.getHeight(); py++) {
				int y = hi - py / scale;
				int rgb = 0xF4F4F4;
				if (y < ground[px])
					rgb = 0x5E9A4A;
				else if (y < water[px])
					rgb = 0x3B6FD6;
				if (y == track[px] || y == track[px] - 1)
					rgb = 0x101010;
				img.setRGB(px, py, rgb);
			}
		return img;
	}
}
