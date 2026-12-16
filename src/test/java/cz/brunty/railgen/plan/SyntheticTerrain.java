package cz.brunty.railgen.plan;

import java.util.ArrayList;
import java.util.List;

/**
 * Rolling hills with valleys below sea level, so routes meet slopes, ridges and water, and a village on the dry
 * ground of every third square of the villages' grid.
 */
public final class SyntheticTerrain implements Terrain {

	/** The side of a square of the grid that holds at most one village, as in the game. */
	static final int VILLAGE_SPACING = 544;

	private final double amplitude;

	public SyntheticTerrain(double amplitude) {
		this.amplitude = amplitude;
	}

	private int ground(int x, int z) {
		double h = 72 + amplitude * Math.sin(x / 150.0) * Math.cos(z / 170.0) + amplitude * 0.4 * Math.sin(x / 37.0 + z
			/ 53.0) + amplitude * 0.3 * Math.cos(z / 29.0 - x / 61.0);
		return (int) Math.floor(h);
	}

	@Override
	public int surface(int x, int z) {
		return Math.max(ground(x, z), seaLevel());
	}

	@Override
	public int floor(int x, int z) {
		return ground(x, z);
	}

	@Override
	public List<int[]> villages(int minX, int minZ, int maxX, int maxZ) {
		List<int[]> villages = new ArrayList<>();
		for (int i = Math.floorDiv(minX, VILLAGE_SPACING); i <= Math.floorDiv(maxX, VILLAGE_SPACING); i++)
			for (int j = Math.floorDiv(minZ, VILLAGE_SPACING); j <= Math.floorDiv(maxZ, VILLAGE_SPACING); j++) {
				long hash = (i * 0x9E3779B97F4A7C15L ^ j * 0xC2B2AE3D27D4EB4FL) * 0xBF58476D1CE4E5B9L;
				hash ^= hash >>> 31;
				int x = i * VILLAGE_SPACING + (int) Long.remainderUnsigned(hash >>> 8, 416);
				int z = j * VILLAGE_SPACING + (int) Long.remainderUnsigned(hash >>> 24, 416);
				if (Long.remainderUnsigned(hash, 3) == 0 && x >= minX && x <= maxX && z >= minZ && z <= maxZ && ground(x,
					z) > seaLevel())
					villages.add(new int[] { x, z });
			}
		return villages;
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
