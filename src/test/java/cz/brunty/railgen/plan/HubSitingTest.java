package cz.brunty.railgen.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HubSitingTest {

	private static final int STEP = 32;

	private static int[] site(Terrain terrain, Hub.Kind kind) {
		return HubSiting.site(384, 384, 256, kind, new TerrainCache(terrain, STEP), STEP);
	}

	private static int wetColumns(Terrain terrain, int[] site, Hub.Kind kind) {
		int wet = 0;
		for (int x = site[0] - kind.halfX(); x <= site[0] + kind.halfX(); x++)
			for (int z = site[2] - kind.halfZ(); z <= site[2] + kind.halfZ(); z++)
				if (terrain.surface(x, z) > terrain.floor(x, z))
					wet++;
		return wet;
	}

	@Test
	void aStationStandsBesideALakeNotInIt() {
		// water over the west of the window, over its south, over two opposite corners, and a pond in its middle
		int[][][] waters = {
			{ { 200, 200, 480, 900 } },
			{ { 200, 560, 900, 900 } },
			{ { 560, 200, 900, 440 }, { 200, 600, 460, 900 } },
			{ { 500, 500, 530, 530 } },
		};
		for (int[][] lakes : waters) {
			Terrain terrain = new LakeTerrain(lakes);
			for (Hub.Kind kind : Hub.Kind.values()) {
				int[] site = site(terrain, kind);
				assertNotNull(site, kind + " station finds no site");
				assertTrue(site[0] >= 384 && site[0] <= 640 && site[2] >= 384 && site[2] <= 640, "outside its window");
				assertEquals(LakeTerrain.GROUND, site[1]);
				assertEquals(0, wetColumns(terrain, site, kind), kind + " station at " + site[0] + "," + site[2]
					+ " stands in water");
			}
		}
	}

	/** Land north-west of a straight shore running from south-west to north-east. */
	private static Terrain shore(int reach) {
		return new Terrain() {

			@Override
			public int surface(int x, int z) {
				return x + z < reach ? 70 : 63;
			}

			@Override
			public int floor(int x, int z) {
				return x + z < reach ? 70 : 50;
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
		};
	}

	@Test
	void aCellWithoutDryGroundForAStationGetsNone() {
		assertNull(site(new LakeTerrain(new int[] { 0, 0, 1024, 1024 }), Hub.Kind.HALT));
		// the shore reaches the middle rows of even the best place, the north-west corner of the window
		assertNull(site(shore(800), Hub.Kind.HALT));
		// a strip of land narrower than a station
		assertNull(site(new LakeTerrain(new int[] { 0, 0, 1024, 470 }, new int[] { 0, 580, 1024, 1024 }), Hub.Kind.HALT));
		int[] site = site(shore(1000), Hub.Kind.HALT);
		assertNotNull(site, "the corner of the window is dry");
		assertEquals(0, wetColumns(shore(1000), site, Hub.Kind.HALT));
	}

	/** With no dry ground for a whole footprint, a station stands on a shore that touches only its outer edge. */
	@Test
	void aStationStandsOnAShoreRatherThanNowhere() {
		for (Hub.Kind kind : Hub.Kind.values()) {
			int reach = kind.halfZ() - kind.halfZ() % STEP;
			// a lake north of the window, reaching under the outermost row of nodes of the southernmost places
			Terrain terrain = new LakeTerrain(new int[] { 0, 0, 1024, 640 - reach + 10 });
			int[] site = site(terrain, kind);
			assertNotNull(site, kind + " station finds no site");
			assertEquals(640, site[2]);
			assertTrue(wetColumns(terrain, site, kind) > 0, kind + " station should stand on the shore");
			for (int x = site[0] - kind.halfX(); x <= site[0] + kind.halfX(); x++)
				for (int z = site[2] - reach + STEP / 2; z <= site[2] + kind.halfZ(); z++)
					assertEquals(terrain.surface(x, z), terrain.floor(x, z), kind + " station at " + site[0] + ","
						+ site[2] + " has water at " + x + "," + z);
		}
		// the shore cuts the corner of even the best place, the north-west corner of the window
		int[] site = site(shore(880), Hub.Kind.HALT);
		assertNotNull(site);
		assertEquals(384, site[2]);
	}

	/** A river is narrower than the lattice: it shows only between the nodes. */
	@Test
	void aRiverBetweenTheLatticesNodesIsSeen() {
		// 12 blocks wide, from north to south through the whole cell, missing every node on its way; the second also
		// every point half way between two nodes
		for (int west : new int[] { 522, 386 }) {
			Terrain terrain = new LakeTerrain(new int[] { west, 0, west + 11, 1024 });
			for (Hub.Kind kind : Hub.Kind.values()) {
				int[] site = site(terrain, kind);
				assertNotNull(site, kind + " station finds no site");
				assertEquals(0, wetColumns(terrain, site, kind), kind + " station at " + site[0] + "," + site[2]
					+ " stands in the river from " + west);
			}
		}
	}

	/** Rivers run any way: one from west to east is seen where it crosses the sides of the footprint. */
	@Test
	void aRiverAlongTheMainLineIsSeen() {
		Terrain terrain = new LakeTerrain(new int[] { 0, 386, 1024, 393 });
		for (Hub.Kind kind : Hub.Kind.values()) {
			int[] site = site(terrain, kind);
			assertNotNull(site, kind + " station finds no site");
			assertEquals(0, wetColumns(terrain, site, kind), kind + " station at " + site[0] + "," + site[2]
				+ " stands in the river");
		}
	}

	@Test
	void aCellWithARiverThroughEveryPlaceStillGetsItsStation() {
		// rivers from north to south, 64 blocks apart and between the nodes: no footprint lies clear of them
		int[][] rivers = new int[16][];
		for (int i = 0; i < rivers.length; i++)
			rivers[i] = new int[] { 3 + 64 * i, 0, 10 + 64 * i, 1024 };
		Terrain terrain = new LakeTerrain(rivers);
		int[] site = site(terrain, Hub.Kind.HALT);
		assertNotNull(site, "a station over a river rather than none");
		assertTrue(wetColumns(terrain, site, Hub.Kind.HALT) > 0);
	}

	@Test
	void aStationKeepsClearOfAVillage() {
		for (Hub.Kind kind : new Hub.Kind[] { Hub.Kind.HALT, Hub.Kind.GRAND }) {
			// on level ground a station stands where the village is put
			int[] free = site(new LakeTerrain(), kind);
			int[] site = site(new LakeTerrain().withVillages(new int[] { free[0], free[2] }), kind);
			assertNotNull(site, kind + " beside the village");
			assertTrue(Math.abs(site[0] - free[0]) > kind.halfX() + Villages.REACH || Math.abs(site[2] - free[2]) > kind
				.halfZ() + Villages.REACH, kind + " at " + site[0] + "," + site[2] + " in the village at " + free[0] + ","
					+ free[2]);
		}
	}

	@Test
	void aCellFullOfVillagesStillGetsItsStation() {
		int[][] villages = new int[25][];
		for (int i = 0; i < villages.length; i++)
			villages[i] = new int[] { 256 + 128 * (i % 5), 256 + 128 * (i / 5) };
		assertNotNull(site(new LakeTerrain().withVillages(villages), Hub.Kind.HALT));
	}

	@Test
	void levelGroundIsPreferredToAHillsideAndToAHollow() {
		// a slope in the west half of the window, a pit in its south-east corner, level ground in the north-east
		Terrain terrain = new Terrain() {

			@Override
			public int surface(int x, int z) {
				if (x < 520)
					return 70 + (520 - x) / 4;
				return z > 520 ? 70 - Math.min(30, (z - 520) / 2) : 70;
			}

			@Override
			public int floor(int x, int z) {
				return surface(x, z);
			}

			@Override
			public int seaLevel() {
				return 30;
			}

			@Override
			public int minY() {
				return -64;
			}

			@Override
			public int maxY() {
				return 320;
			}
		};
		int[] site = site(terrain, Hub.Kind.HALT);
		assertNotNull(site);
		assertEquals(70, site[1]);
		assertTrue(site[0] - Hub.Kind.HALT.halfX() >= 512 && site[2] + Hub.Kind.HALT.halfZ() <= 528,
			"the station at " + site[0] + "," + site[2] + " is not on the level ground");
	}
}
