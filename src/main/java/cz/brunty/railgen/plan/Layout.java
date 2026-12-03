package cz.brunty.railgen.plan;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

/**
 * Track blocks of one path in order. Consecutive blocks are joined by a {@link Link}: neighbouring blocks, a flat
 * 45° curve, or a straight ramp curve between two blocks of the same heading at different heights.
 */
public final class Layout {

	public enum Link { ADJ, TURN, RAMP }

	public record Block(int x, int y, int z, Dir dir) {}

	public static int rampLength(int rise) {
		return Math.max(6, 5 * rise);
	}

	public static int maxRise(Dir dir) {
		// keeps a ramp curve within Create's 32 block placement length on diagonals too
		return dir.diagonal() ? 4 : 6;
	}

	/** Longest ramp in blocks of track: about 30 blocks of ground, inside Create's 32 block placement length. */
	public static int maxRampSteps(Dir dir) {
		return dir.diagonal() ? 21 : 30;
	}

	private final List<Block> blocks;
	private final List<Link> links;
	/** Planned terrain under each block: the generator's surface height and water depth, or null if not sampled. */
	private final int[] ground;
	private final int[] water;
	private final int minX, maxX, minY, maxY, minZ, maxZ;
	private Object attachment;

	public Layout(List<Block> blocks, List<Link> links) {
		this(blocks, links, null, null);
	}

	public Layout(List<Block> blocks, List<Link> links, int[] ground, int[] water) {
		if (ground != null && (ground.length != blocks.size() || water == null || water.length != blocks.size()))
			throw new IllegalArgumentException("planned terrain does not match the blocks");
		this.ground = ground;
		this.water = water;
		if (blocks.isEmpty() || links.size() != blocks.size() - 1)
			throw new IllegalArgumentException("blocks/links size mismatch: " + blocks.size() + "/" + links.size());
		this.blocks = Collections.unmodifiableList(new ArrayList<>(blocks));
		this.links = Collections.unmodifiableList(new ArrayList<>(links));
		int x0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y0 = Integer.MAX_VALUE, y1 = Integer.MIN_VALUE;
		int z0 = Integer.MAX_VALUE, z1 = Integer.MIN_VALUE;
		for (Block b : blocks) {
			x0 = Math.min(x0, b.x());
			x1 = Math.max(x1, b.x());
			y0 = Math.min(y0, b.y());
			y1 = Math.max(y1, b.y());
			z0 = Math.min(z0, b.z());
			z1 = Math.max(z1, b.z());
		}
		minX = x0;
		maxX = x1;
		minY = y0;
		maxY = y1;
		minZ = z0;
		maxZ = z1;
		validate();
	}

	public List<Block> blocks() {
		return blocks;
	}

	public List<Link> links() {
		return links;
	}

	public boolean hasGround() {
		return ground != null;
	}

	/** Planned surface height under block {@code i}: the first air above the ground or above sea-level water. */
	public int ground(int i) {
		return ground[i];
	}

	public int water(int i) {
		return water[i];
	}

	/** This layout with the planned terrain sampled every few blocks and interpolated in between. */
	public Layout withGround(TerrainCache terrain) {
		int n = blocks.size();
		int[] g = new int[n];
		int[] w = new int[n];
		int last = -1;
		for (int i = 0; i < n; i++) {
			if (i % 4 != 0 && i != n - 1)
				continue;
			int[] col = terrain.column(blocks.get(i).x(), blocks.get(i).z());
			g[i] = col[0];
			w[i] = col[0] - col[1];
			for (int k = last + 1; k < i && last >= 0; k++) {
				double f = (double) (k - last) / (i - last);
				g[k] = (int) Math.round(g[last] + (g[i] - g[last]) * f);
				w[k] = Math.max(w[last], w[i]);
			}
			last = i;
		}
		return new Layout(blocks, links, g, w);
	}

	public int minX() { return minX; }
	public int maxX() { return maxX; }
	public int minY() { return minY; }
	public int maxY() { return maxY; }
	public int minZ() { return minZ; }
	public int maxZ() { return maxZ; }

	/** Lazily attached world-side model of this layout; built once. */
	@SuppressWarnings("unchecked")
	public synchronized <T> T attachment(Supplier<T> factory) {
		if (attachment == null)
			attachment = factory.get();
		return (T) attachment;
	}

	/** A path that keeps one height: hub tracks. */
	public static Layout flat(Cursor start, List<Move> moves, int y) {
		List<Block> blocks = new ArrayList<>();
		List<Link> links = new ArrayList<>();
		Cursor c = start;
		blocks.add(new Block(c.x(), y, c.z(), c.dir()));
		for (Move m : moves) {
			if (m instanceof Move.Straight s) {
				for (int i = 0; i < s.steps(); i++) {
					c = c.advance(new Move.Straight(1));
					blocks.add(new Block(c.x(), y, c.z(), c.dir()));
					links.add(Link.ADJ);
				}
			} else {
				c = c.advance(m);
				blocks.add(new Block(c.x(), y, c.z(), c.dir()));
				links.add(Link.TURN);
			}
		}
		return new Layout(blocks, links);
	}

	private void validate() {
		for (int i = 0; i < links.size(); i++) {
			Block a = blocks.get(i);
			Block b = blocks.get(i + 1);
			int dx = b.x() - a.x();
			int dz = b.z() - a.z();
			int dy = b.y() - a.y();
			switch (links.get(i)) {
			case ADJ -> {
				if (a.dir() != b.dir() || dx != a.dir().dx || dz != a.dir().dz || dy != 0)
					throw invalid(i, "adjacent blocks do not line up");
			}
			case TURN -> {
				if (dy != 0)
					throw invalid(i, "curve is not flat");
				int side = a.dir().stepsTo(b.dir());
				if (side != 1 && side != -1)
					throw invalid(i, "curve does not turn by 45 degrees");
				boolean matches = false;
				for (Move.Radius r : Move.Radius.values()) {
					int[] off = Geometry.turnOffset(a.dir(), side, r);
					matches |= off[0] == dx && off[1] == dz;
				}
				if (!matches)
					throw invalid(i, "curve end is not at a known offset");
			}
			case RAMP -> {
				if (a.dir() != b.dir())
					throw invalid(i, "ramp changes heading");
				int steps = a.dir().dx != 0 ? dx / a.dir().dx : dz / a.dir().dz;
				if (steps <= 0 || dx != steps * a.dir().dx || dz != steps * a.dir().dz)
					throw invalid(i, "ramp ends are not in line");
				int rise = Math.abs(dy);
				if (rise == 0 || rise > maxRise(a.dir()) || steps < rampLength(rise))
					throw invalid(i, "ramp too steep: rise " + rise + " over " + steps);
				if (steps > maxRampSteps(a.dir()))
					throw invalid(i, "ramp too long: " + steps + " blocks");
			}
			}
		}
	}

	private IllegalStateException invalid(int i, String why) {
		return new IllegalStateException(why + " between " + blocks.get(i) + " and " + blocks.get(i + 1));
	}
}
