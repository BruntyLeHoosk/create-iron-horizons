package cz.brunty.railgen.plan;

/** Rolling hills with valleys below sea level, so routes meet slopes, ridges and water. */
public final class SyntheticTerrain implements Terrain {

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
