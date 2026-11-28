package cz.brunty.railgen.debug;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.function.Predicate;

import com.simibubi.create.content.trains.track.ITrackBlock;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;

/** A plain isometric rendering of the blocks in a box, to look at generated buildings without a game client. */
final class Isometric {

	private static final int SIZE = 6;

	private Isometric() {}

	/** Renders the blocks of the box for which {@code include} holds, seen from the south-east and above. */
	static BufferedImage render(ServerLevel level, int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
		Predicate<BlockPos> include) {
		int w = (maxX - minX + 1 + maxZ - minZ + 1) * SIZE + 2 * SIZE;
		int h = (maxX - minX + 1 + maxZ - minZ + 1) * SIZE / 2 + (maxY - minY + 1) * SIZE + 2 * SIZE;
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
		g.setColor(new Color(0xE8EEF4));
		g.fillRect(0, 0, w, h);
		int originX = (maxZ - minZ + 1) * SIZE + SIZE;
		int originY = (maxY - minY + 1) * SIZE + SIZE;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		BlockPos.MutableBlockPos side = new BlockPos.MutableBlockPos();
		for (int x = minX; x <= maxX; x++)
			for (int z = minZ; z <= maxZ; z++)
				for (int y = minY; y <= maxY; y++) {
					pos.set(x, y, z);
					if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null || !include.test(pos))
						continue;
					BlockState state = level.getBlockState(pos);
					if (state.isAir())
						continue;
					int rgb = color(level, pos, state);
					int sx = originX + (x - minX - (z - minZ)) * SIZE;
					int sy = originY + (x - minX + z - minZ) * SIZE / 2 - (y - minY) * SIZE;
					boolean water = !state.getFluidState().isEmpty() && state.blocksMotion() == false;
					if (open(level, side.set(x, y + 1, z), include))
						face(g, rgb, 1.0, new int[] { sx, sx + SIZE, sx, sx - SIZE },
							new int[] { sy - SIZE / 2, sy, sy + SIZE / 2, sy });
					if (water)
						continue;
					if (open(level, side.set(x, y, z + 1), include))
						face(g, rgb, 0.78, new int[] { sx - SIZE, sx, sx, sx - SIZE },
							new int[] { sy, sy + SIZE / 2, sy + SIZE / 2 + SIZE, sy + SIZE });
					if (open(level, side.set(x + 1, y, z), include))
						face(g, rgb, 0.62, new int[] { sx, sx + SIZE, sx + SIZE, sx },
							new int[] { sy + SIZE / 2, sy, sy + SIZE, sy + SIZE / 2 + SIZE });
				}
		g.dispose();
		return img;
	}

	private static boolean open(ServerLevel level, BlockPos pos, Predicate<BlockPos> include) {
		if (!include.test(pos) || level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null)
			return true;
		BlockState state = level.getBlockState(pos);
		return state.isAir() || !state.canOcclude();
	}

	private static void face(Graphics2D g, int rgb, double shade, int[] xs, int[] ys) {
		int r = (int) Math.min(255, ((rgb >> 16) & 255) * shade);
		int gr = (int) Math.min(255, ((rgb >> 8) & 255) * shade);
		int b = (int) Math.min(255, (rgb & 255) * shade);
		g.setColor(new Color(r, gr, b));
		g.fillPolygon(xs, ys, 4);
	}

	private static int color(ServerLevel level, BlockPos pos, BlockState state) {
		if (state.getBlock() instanceof ITrackBlock)
			return 0xD02020;
		if (!state.getFluidState().isEmpty() && !state.blocksMotion())
			return 0x3B6FD6;
		MapColor map = state.getMapColor(level, pos);
		return map == MapColor.NONE ? 0xB0B0B0 : map.col;
	}
}
