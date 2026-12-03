package cz.brunty.railgen.client;

import org.joml.Matrix4f;

import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;

/**
 * Shapes for the map that {@link GuiGraphics} lacks: lines of any angle and width, diamonds and triangles, all with
 * sub-pixel positions. They are batched with the rest of the GUI, so the caller flushes before changing the scissor.
 */
final class MapDraw {

	private MapDraw() {}

	/**
	 * A filled quadrilateral. The GUI culls back faces, so the corners are put in the winding order
	 * {@link GuiGraphics#fill} uses whichever way round they come.
	 */
	static void quad(GuiGraphics g, float x0, float y0, float x1, float y1, float x2, float y2, float x3, float y3,
		int color) {
		VertexConsumer vc = g.bufferSource().getBuffer(RenderType.gui());
		Matrix4f m = g.pose().last().pose();
		float cross = (x1 - x0) * (y2 - y0) - (y1 - y0) * (x2 - x0);
		if (cross > 0) {
			vc.addVertex(m, x0, y0, 0).setColor(color);
			vc.addVertex(m, x3, y3, 0).setColor(color);
			vc.addVertex(m, x2, y2, 0).setColor(color);
			vc.addVertex(m, x1, y1, 0).setColor(color);
		} else {
			vc.addVertex(m, x0, y0, 0).setColor(color);
			vc.addVertex(m, x1, y1, 0).setColor(color);
			vc.addVertex(m, x2, y2, 0).setColor(color);
			vc.addVertex(m, x3, y3, 0).setColor(color);
		}
	}

	static void rect(GuiGraphics g, float x0, float y0, float x1, float y1, int color) {
		quad(g, x0, y0, x0, y1, x1, y1, x1, y0, color);
	}

	static void frame(GuiGraphics g, float x0, float y0, float x1, float y1, float t, int color) {
		rect(g, x0, y0, x1, y0 + t, color);
		rect(g, x0, y1 - t, x1, y1, color);
		rect(g, x0, y0 + t, x0 + t, y1 - t, color);
		rect(g, x1 - t, y0 + t, x1, y1 - t, color);
	}

	static void square(GuiGraphics g, float cx, float cy, float r, int color) {
		rect(g, cx - r, cy - r, cx + r, cy + r, color);
	}

	static void diamond(GuiGraphics g, float cx, float cy, float r, int color) {
		quad(g, cx, cy - r, cx - r, cy, cx, cy + r, cx + r, cy, color);
	}

	static void diamondFrame(GuiGraphics g, float cx, float cy, float r, float t, int color) {
		line(g, cx, cy - r, cx + r, cy, t, color);
		line(g, cx + r, cy, cx, cy + r, t, color);
		line(g, cx, cy + r, cx - r, cy, t, color);
		line(g, cx - r, cy, cx, cy - r, t, color);
	}

	static void triangle(GuiGraphics g, float ax, float ay, float bx, float by, float cx, float cy, int color) {
		quad(g, ax, ay, bx, by, cx, cy, cx, cy, color);
	}

	/** A straight band {@code width} wide from (x1, y1) to (x2, y2). */
	static void line(GuiGraphics g, float x1, float y1, float x2, float y2, float width, int color) {
		float dx = x2 - x1;
		float dy = y2 - y1;
		float len = (float) Math.sqrt(dx * dx + dy * dy);
		if (len < 1e-3f)
			return;
		float nx = -dy / len * width / 2;
		float ny = dx / len * width / 2;
		quad(g, x1 + nx, y1 + ny, x2 + nx, y2 + ny, x2 - nx, y2 - ny, x1 - nx, y1 - ny, color);
	}

	/** A dashed band; {@code phase} shifts the dashes along it, for a line that seems to move. */
	static void dashed(GuiGraphics g, float x1, float y1, float x2, float y2, float width, int color, float dash,
		float gap, float phase) {
		float dx = x2 - x1;
		float dy = y2 - y1;
		float len = (float) Math.sqrt(dx * dx + dy * dy);
		if (len < 1e-3f)
			return;
		float ux = dx / len;
		float uy = dy / len;
		for (float t = -(phase % (dash + gap)); t < len; t += dash + gap) {
			float a = Math.max(0, t);
			float b = Math.min(len, t + dash);
			if (b > a)
				line(g, x1 + ux * a, y1 + uy * a, x1 + ux * b, y1 + uy * b, width, color);
		}
	}
}
