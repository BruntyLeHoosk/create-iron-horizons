package cz.brunty.railgen.plan;

import java.util.ArrayList;
import java.util.Arrays;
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
	/** Arc length of every block along the path, measured on the ground: a ramp counts as long as it is flat. */
	private final double[] arc;
	/** Planned terrain under the path, or null if not sampled. */
	private final GroundLine ground;
	private final int minX, maxX, minY, maxY, minZ, maxZ;
	private List<Earthworks.Run> runs;
	private Object attachment;

	public Layout(List<Block> blocks, List<Link> links) {
		this(blocks, links, null, null, null);
	}

	/** A path with the planned terrain known under each of its blocks. */
	public Layout(List<Block> blocks, List<Link> links, int[] surface, int[] depth) {
		this(blocks, links, null, surface, depth);
	}

	public Layout(List<Block> blocks, List<Link> links, GroundLine ground) {
		this(blocks, links, ground, null, null);
	}

	private Layout(List<Block> blocks, List<Link> links, GroundLine ground, int[] surface, int[] depth) {
		if (blocks.isEmpty() || links.size() != blocks.size() - 1)
			throw new IllegalArgumentException("blocks/links size mismatch: " + blocks.size() + "/" + links.size());
		if (surface != null && (surface.length != blocks.size() || depth == null || depth.length != blocks.size()))
			throw new IllegalArgumentException("planned terrain does not match the blocks");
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
		arc = new double[blocks.size()];
		for (int i = 0; i < links.size(); i++) {
			Block a = blocks.get(i);
			Block b = blocks.get(i + 1);
			arc[i + 1] = arc[i];
			if (links.get(i) == Link.TURN)
				arc[i + 1] += Geometry.length(new Cursor(a.x(), a.z(), a.dir()), new Move.Turn(a.dir().stepsTo(b.dir()),
					radius(a, b)));
			else
				// block by block, as the profile measures a straight
				for (int steps = Math.max(Math.abs(b.x() - a.x()), Math.abs(b.z() - a.z())); steps > 0; steps--)
					arc[i + 1] += a.dir().stepLength();
		}
		this.ground = ground != null ? ground : surface != null ? new GroundLine(arc, surface, depth) : null;
	}

	public List<Block> blocks() {
		return blocks;
	}

	public List<Link> links() {
		return links;
	}

	/** Arc length along the path at block {@code i}. */
	public double arc(int i) {
		return arc[i];
	}

	/** Arc length of the whole path. */
	public double length() {
		return arc[arc.length - 1];
	}

	/** The link an arc length falls on, as the index of its first block. */
	public int linkAt(double at) {
		int lo = 0;
		int hi = Math.max(0, arc.length - 2);
		while (lo < hi) {
			int mid = (lo + hi + 1) >>> 1;
			if (arc[mid] <= at)
				lo = mid;
			else
				hi = mid - 1;
		}
		return lo;
	}

	/** Height of the bottom of the track at an arc length; a ramp is taken to rise evenly. */
	public double height(double at) {
		int i = linkAt(at);
		Block a = blocks.get(i);
		if (i == blocks.size() - 1 || blocks.get(i + 1).y() == a.y())
			return a.y();
		double f = Math.max(0, Math.min(1, (at - arc[i]) / (arc[i + 1] - arc[i])));
		return a.y() + (blocks.get(i + 1).y() - a.y()) * f;
	}

	public boolean hasGround() {
		return ground != null;
	}

	/** The planned terrain under the path, by arc length. */
	public GroundLine ground() {
		return ground;
	}

	/** The runs of ground, bridge and tunnel along the path, classified once. */
	public synchronized List<Earthworks.Run> runs() {
		if (runs == null)
			runs = Earthworks.runs(this);
		return runs;
	}

	/** This layout with the planned terrain sampled every few blocks. */
	public Layout withGround(TerrainCache terrain) {
		int n = blocks.size();
		int count = (n + 3) / 4 + 1;
		double[] at = new double[count];
		int[] surface = new int[count];
		int[] depth = new int[count];
		int k = 0;
		for (int i = 0; i < n; i++) {
			if (i % 4 != 0 && i != n - 1)
				continue;
			int[] col = terrain.column(blocks.get(i).x(), blocks.get(i).z());
			at[k] = arc[i];
			surface[k] = col[0];
			depth[k++] = col[0] - col[1];
		}
		return new Layout(blocks, links, new GroundLine(Arrays.copyOf(at, k), Arrays.copyOf(surface, k), Arrays.copyOf(
			depth, k)));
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

	/** The radius of the 45° curve from {@code a} to {@code b}, or null if none joins them. */
	public static Move.Radius radius(Block a, Block b) {
		int side = a.dir().stepsTo(b.dir());
		for (Move.Radius r : Move.Radius.values()) {
			int[] off = Geometry.turnOffset(a.dir(), side, r);
			if (a.x() + off[0] == b.x() && a.z() + off[1] == b.z())
				return r;
		}
		return null;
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
				if (radius(a, b) == null)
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
