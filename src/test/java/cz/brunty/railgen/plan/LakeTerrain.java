package cz.brunty.railgen.plan;

/** Level ground with rectangular lakes, for tests that need water in known places. */
public final class LakeTerrain implements Terrain {

	public static final int GROUND = 70;
	private static final int LAKE_BED = 50;

	private final int[][] lakes;

	/** Each lake is {minX, minZ, maxX, maxZ}, inclusive. */
	public LakeTerrain(int[]... lakes) {
		this.lakes = lakes;
	}

	@Override
	public int surface(int x, int z) {
		return Math.max(floor(x, z), seaLevel());
	}

	@Override
	public int floor(int x, int z) {
		for (int[] lake : lakes)
			if (x >= lake[0] && x <= lake[2] && z >= lake[1] && z <= lake[3])
				return LAKE_BED;
		return GROUND;
	}

	@Override
	public int seaLevel() {
		return 63;
	}

	@Override
	public int minY() {
		return -64;
	}

	@Override
	public int maxY() {
		return 320;
	}
}
