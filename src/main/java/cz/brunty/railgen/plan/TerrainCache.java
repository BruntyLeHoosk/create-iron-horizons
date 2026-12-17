package cz.brunty.railgen.plan;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicIntegerArray;

/**
 * Terrain heights for one piece of planning, a hub or a route, which samples no column twice: the generator costs
 * about two milliseconds per column. Approximate heights come from the world's {@link Lattice}, so a search can ask for
 * many points while the generator is sampled once per node, whoever asked first. Columns off the lattice are
 * remembered here only, until the planning that asked for them is done: nothing else asks for them again.
 *
 * <p>Not thread safe: every computation takes its own.
 */
public final class TerrainCache {

	private final Lattice lattice;
	private final int step;
	/** Whether approximate heights come from every other node only. */
	private final boolean chequered;
	private final Map<Long, int[]> columns = new HashMap<>();
	/** The tiles used last, by the parity of their coordinates: a route stays within a few neighbouring tiles. */
	private final AtomicIntegerArray[] tiles = new AtomicIntegerArray[4];
	private final int[] tileX = new int[4];
	private final int[] tileZ = new int[4];
	/**
	 * The lattice cell asked for last and its four corners: neighbouring samples of a search share it. The cells of
	 * the chequered nodes lie diagonally: theirs are counted along x + z and along x - z.
	 */
	private int cellX = Integer.MAX_VALUE;
	private int cellZ;
	private final int[] corners = new int[4];

	/** A cache with a lattice of its own, for planning apart from a network. */
	public TerrainCache(Terrain terrain, int step) {
		this(new Lattice(terrain, step, Lattice.MAX_TILES));
	}

	TerrainCache(Lattice lattice) {
		this(lattice, false);
	}

	private TerrainCache(Lattice lattice, boolean chequered) {
		this.lattice = lattice;
		this.step = lattice.step();
		this.chequered = chequered;
	}

	/**
	 * A cache of the same lattice whose approximate heights come from every other node only, as the black squares of
	 * a chessboard lie: nearly the same picture of the ground for half the columns.
	 */
	TerrainCache chequered() {
		return new TerrainCache(lattice, true);
	}

	public Terrain terrain() {
		return lattice.terrain();
	}

	/** {surface, floor} at an exact block column. */
	public int[] column(int x, int z) {
		if (Math.floorMod(x, step) == 0 && Math.floorMod(z, step) == 0) {
			int packed = node(Math.floorDiv(x, step), Math.floorDiv(z, step));
			return new int[] { Lattice.surface(packed), Lattice.floor(packed) };
		}
		return columns.computeIfAbsent(((long) x << 32) ^ (z & 0xFFFFFFFFL), k -> lattice.terrain().column(x, z));
	}

	private int node(int nx, int nz) {
		int tx = Math.floorDiv(nx, Lattice.TILE);
		int tz = Math.floorDiv(nz, Lattice.TILE);
		int slot = (tx & 1) | (tz & 1) << 1;
		if (tiles[slot] == null || tileX[slot] != tx || tileZ[slot] != tz) {
			tiles[slot] = lattice.tile(tx, tz);
			tileX[slot] = tx;
			tileZ[slot] = tz;
		}
		return lattice.node(tiles[slot], nx, nz);
	}

	/** The node at a corner of the cells that approximate heights are taken from. */
	private int cellNode(int cx, int cz) {
		return chequered ? node(cx + cz, cx - cz) : node(cx, cz);
	}

	public int surface(int x, int z) {
		return column(x, z)[0];
	}

	public boolean water(int x, int z) {
		int[] c = column(x, z);
		return c[0] > c[1];
	}

	public int waterDepth(int x, int z) {
		int[] c = column(x, z);
		return c[0] - c[1];
	}

	public double approxSurface(double x, double z) {
		double gx = chequered ? (x + z) / (2 * step) : x / step;
		double gz = chequered ? (x - z) / (2 * step) : z / step;
		int x0 = (int) Math.floor(gx);
		int z0 = (int) Math.floor(gz);
		double fx = gx - x0;
		double fz = gz - z0;
		if (x0 != cellX || z0 != cellZ) {
			corners[0] = cellNode(x0, z0);
			corners[1] = cellNode(x0 + 1, z0);
			corners[2] = cellNode(x0, z0 + 1);
			corners[3] = cellNode(x0 + 1, z0 + 1);
			cellX = x0;
			cellZ = z0;
		}
		double a = Lattice.surface(corners[0]);
		double b = Lattice.surface(corners[1]);
		double c = Lattice.surface(corners[2]);
		double d = Lattice.surface(corners[3]);
		return (a * (1 - fx) + b * fx) * (1 - fz) + (c * (1 - fx) + d * fx) * fz;
	}

	public int approxWaterDepth(double x, double z) {
		int nx = (int) Math.round(chequered ? (x + z) / (2 * step) : x / step);
		int nz = (int) Math.round(chequered ? (x - z) / (2 * step) : z / step);
		boolean corner = (nx == cellX || nx == cellX + 1) && (nz == cellZ || nz == cellZ + 1);
		int packed = corner ? corners[nx - cellX + 2 * (nz - cellZ)] : cellNode(nx, nz);
		return Lattice.surface(packed) - Lattice.floor(packed);
	}
}
