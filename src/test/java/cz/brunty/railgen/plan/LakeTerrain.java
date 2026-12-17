package cz.brunty.railgen.plan;

import java.util.Arrays;
import java.util.List;

/** Level ground with rectangular lakes and with villages, for tests that need water and villages in known places. */
public final class LakeTerrain implements Terrain {

	public static final int GROUND = 70;
	private static final int LAKE_BED = 50;

	private final int[][] lakes;
	private int[][] villages = {};

	/** Each lake is {minX, minZ, maxX, maxZ}, inclusive. */
	public LakeTerrain(int[]... lakes) {
		this.lakes = lakes;
	}

	/** The same terrain with a village at each {x, z}. */
	public LakeTerrain withVillages(int[]... centres) {
		LakeTerrain terrain = new LakeTerrain(lakes);
		terrain.villages = centres;
		return terrain;
	}

	@Override
	public List<int[]> villages(int minX, int minZ, int maxX, int maxZ) {
		return Arrays.stream(villages).filter(v -> v[0] >= minX && v[0] <= maxX && v[1] >= minZ && v[1] <= maxZ).toList();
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
