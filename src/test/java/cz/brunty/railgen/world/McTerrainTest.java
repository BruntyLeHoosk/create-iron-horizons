package cz.brunty.railgen.world;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.junit.jupiter.api.Test;

class McTerrainTest {

	private static final int SEA = 63;

	@Test
	void terraFirmaCraftGroundEndsAtTheSampledHeightFromSeaLevelUp() {
		assertArrayEquals(new int[] { 64, 64 }, McTerrain.terraFirmaCraftColumn(63, SEA));
		assertArrayEquals(new int[] { 101, 101 }, McTerrain.terraFirmaCraftColumn(100, SEA));
	}

	@Test
	void terraFirmaCraftGroundEndsABlockOverTheSampledHeightBelowSeaLevel() {
		assertArrayEquals(new int[] { 64, 64 }, McTerrain.terraFirmaCraftColumn(62, SEA), "a bank a block over the water");
		assertArrayEquals(new int[] { 63, 63 }, McTerrain.terraFirmaCraftColumn(61, SEA), "ground level with the water");
	}

	@Test
	void terraFirmaCraftWaterStandsAtSeaLevelOverLowerGround() {
		assertArrayEquals(new int[] { 63, 62 }, McTerrain.terraFirmaCraftColumn(60, SEA));
		assertArrayEquals(new int[] { 63, 22 }, McTerrain.terraFirmaCraftColumn(20, SEA));
	}
}
