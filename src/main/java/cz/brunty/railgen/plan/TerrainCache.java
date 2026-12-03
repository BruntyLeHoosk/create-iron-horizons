package cz.brunty.railgen.plan;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe memo over {@link Terrain}, shared by all planning of one world: sampling the generator costs about
 * a millisecond per column. Approximate heights come from a coarse lattice, so a search can ask for many points
 * while the generator is sampled only once per lattice node.
 */
public final class TerrainCache {

	private static final int MAX_ENTRIES = 400_000;

	private final Terrain terrain;
	private final int step;
	private final ConcurrentHashMap<Long, int[]> exact = new ConcurrentHashMap<>();

	public TerrainCache(Terrain terrain, int step) {
		this.terrain = terrain;
		this.step = step;
	}

	public Terrain terrain() {
		return terrain;
	}

	/** {surface, floor} at an exact block column. */
	public int[] column(int x, int z) {
		long key = ((long) x << 32) ^ (z & 0xFFFFFFFFL);
		int[] cached = exact.get(key);
		if (cached != null)
			return cached;
		int surface = terrain.surface(x, z);
		int floor = surface > terrain.seaLevel() ? surface : terrain.floor(x, z);
		int[] value = { surface, floor };
		if (exact.size() > MAX_ENTRIES)
			exact.clear();
		exact.put(key, value);
		return value;
	}

	/** Block columns sampled and kept. */
	public int size() {
		return exact.size();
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
		double gx = x / step;
		double gz = z / step;
		int x0 = (int) Math.floor(gx);
		int z0 = (int) Math.floor(gz);
		double fx = gx - x0;
		double fz = gz - z0;
		double a = surface(x0 * step, z0 * step);
		double b = surface((x0 + 1) * step, z0 * step);
		double c = surface(x0 * step, (z0 + 1) * step);
		double d = surface((x0 + 1) * step, (z0 + 1) * step);
		return (a * (1 - fx) + b * fx) * (1 - fz) + (c * (1 - fx) + d * fx) * fz;
	}

	public int approxWaterDepth(double x, double z) {
		int lx = (int) Math.round(x / step) * step;
		int lz = (int) Math.round(z / step) * step;
		return waterDepth(lx, lz);
	}
}
