package cz.brunty.railgen.plan;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

class TerrainCacheTest {

	private static final int STEP = 32;

	/** Counts the columns asked of it. */
	private static final class Counted implements Terrain {

		private final Terrain terrain = new SyntheticTerrain(30);
		final AtomicInteger columns = new AtomicInteger();

		@Override
		public int[] column(int x, int z) {
			columns.incrementAndGet();
			return terrain.column(x, z);
		}

		@Override
		public int surface(int x, int z) {
			return terrain.surface(x, z);
		}

		@Override
		public int floor(int x, int z) {
			return terrain.floor(x, z);
		}

		@Override
		public int seaLevel() {
			return terrain.seaLevel();
		}

		@Override
		public int minY() {
			return terrain.minY();
		}

		@Override
		public int maxY() {
			return terrain.maxY();
		}
	}

	@Test
	void answersAsTheTerrainOnBothSidesOfZero() {
		Terrain terrain = new SyntheticTerrain(30);
		TerrainCache cache = new TerrainCache(terrain, STEP);
		Random random = new Random(7);
		int wet = 0;
		for (int i = 0; i < 4000; i++) {
			// the first points lie around the origin, where the lattice's tiles and cells change sign
			int range = i < 1000 ? 70 : 3000;
			double x = (random.nextDouble() * 2 - 1) * range;
			double z = (random.nextDouble() * 2 - 1) * range;
			int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
			assertArrayEquals(terrain.column(bx, bz), cache.column(bx, bz), "column " + bx + "," + bz);
			assertEquals(terrain.surface(bx, bz) - terrain.floor(bx, bz), cache.waterDepth(bx, bz));

			int x0 = Math.floorDiv(bx, STEP) * STEP, z0 = Math.floorDiv(bz, STEP) * STEP;
			double fx = (x - x0) / STEP, fz = (z - z0) / STEP;
			double north = terrain.surface(x0, z0) * (1 - fx) + terrain.surface(x0 + STEP, z0) * fx;
			double south = terrain.surface(x0, z0 + STEP) * (1 - fx) + terrain.surface(x0 + STEP, z0 + STEP) * fx;
			assertEquals(north * (1 - fz) + south * fz, cache.approxSurface(x, z), 1e-9, "surface at " + x + "," + z);

			int nx = (int) Math.round(x / STEP) * STEP, nz = (int) Math.round(z / STEP) * STEP;
			int depth = terrain.surface(nx, nz) - terrain.floor(nx, nz);
			assertEquals(depth, cache.approxWaterDepth(x, z), "water at " + x + "," + z);
			wet += depth > 0 ? 1 : 0;
		}
		assertEquals(true, wet > 100 && wet < 3900, "the terrain must have both land and water: " + wet);
	}

	@Test
	void samplesALatticeNodeOnceForAllWhoAsk() {
		Counted terrain = new Counted();
		Lattice lattice = new Lattice(terrain, STEP, 16);
		for (int round = 0; round < 3; round++) {
			TerrainCache cache = new TerrainCache(lattice);
			for (int x = -200; x <= 200; x += 5)
				for (int z = -200; z <= 200; z += 5)
					cache.approxSurface(x, z);
		}
		// the cells -7..6 both ways have the nodes -7..7
		assertEquals(15 * 15, terrain.columns.get());
		assertEquals(15 * 15, lattice.size());
	}

	@Test
	void aChequeredCacheSamplesEveryOtherNode() {
		Counted terrain = new Counted();
		Lattice lattice = new Lattice(terrain, STEP, 16);
		TerrainCache cache = new TerrainCache(lattice).chequered();
		// a square standing on its corner
		for (int x = -224; x <= 224; x += 4)
			for (int z = -224; z <= 224; z += 4)
				if (Math.abs(x) + Math.abs(z) <= 7 * STEP) {
					cache.approxSurface(x, z);
					cache.approxWaterDepth(x, z);
				}
		// its diagonal cells -4..3 both ways have the nodes -4..4
		assertEquals(9 * 9, terrain.columns.get());
		assertEquals(9 * 9, lattice.size());
	}

	@Test
	void aChequeredCacheAnswersFromTheNodesAround() {
		Terrain terrain = new SyntheticTerrain(30);
		TerrainCache cache = new TerrainCache(terrain, STEP).chequered();
		Random random = new Random(11);
		for (int i = 0; i < 2000; i++) {
			double x = (random.nextDouble() * 2 - 1) * (i < 500 ? 70 : 3000);
			double z = (random.nextDouble() * 2 - 1) * (i < 500 ? 70 : 3000);
			// its cells lie diagonally: p counts them along x + z, q along x - z
			double p = (x + z) / (2 * STEP), q = (x - z) / (2 * STEP);
			int p0 = (int) Math.floor(p), q0 = (int) Math.floor(q);
			double fp = p - p0, fq = q - q0;
			double near = surface(terrain, p0, q0) * (1 - fp) + surface(terrain, p0 + 1, q0) * fp;
			double far = surface(terrain, p0, q0 + 1) * (1 - fp) + surface(terrain, p0 + 1, q0 + 1) * fp;
			assertEquals(near * (1 - fq) + far * fq, cache.approxSurface(x, z), 1e-9, "surface at " + x + "," + z);

			int np = (int) Math.round(p), nq = (int) Math.round(q);
			assertEquals(terrain.surface((np + nq) * STEP, (np - nq) * STEP) - terrain.floor((np + nq) * STEP, (np - nq)
				* STEP), cache.approxWaterDepth(x, z), "water at " + x + "," + z);
		}
	}

	private static int surface(Terrain terrain, int p, int q) {
		return terrain.surface((p + q) * STEP, (p - q) * STEP);
	}

	@Test
	void keepsColumnsOffTheLatticeOnlyForOneComputation() {
		Counted terrain = new Counted();
		Lattice lattice = new Lattice(terrain, STEP, 16);
		TerrainCache cache = new TerrainCache(lattice);
		cache.column(5, 7);
		cache.column(5, 7);
		assertEquals(1, terrain.columns.get());
		new TerrainCache(lattice).column(5, 7);
		assertEquals(2, terrain.columns.get());
		assertEquals(0, lattice.size());
	}

	@Test
	void aLatticeThatForgetsTilesAnswersTheSame() {
		Counted terrain = new Counted();
		Lattice small = new Lattice(terrain, STEP, 2);
		TerrainCache forgetful = new TerrainCache(small);
		TerrainCache keeping = new TerrainCache(new SyntheticTerrain(30), STEP);
		Random random = new Random(3);
		for (int i = 0; i < 2000; i++) {
			// five tiles each way, far more than the lattice keeps
			double x = (random.nextDouble() * 2 - 1) * 2.5 * Lattice.TILE * STEP;
			double z = (random.nextDouble() * 2 - 1) * 2.5 * Lattice.TILE * STEP;
			assertEquals(keeping.approxSurface(x, z), forgetful.approxSurface(x, z));
			assertEquals(keeping.approxWaterDepth(x, z), forgetful.approxWaterDepth(x, z));
		}
		assertEquals(true, small.size() <= 2 * Lattice.TILE * Lattice.TILE);
	}
}
