package cz.brunty.railgen.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class GroundLineTest {

	@Test
	void theSurfaceRunsStraightFromPointToPoint() {
		GroundLine line = new GroundLine(new double[] { 0, 8, 16 }, new int[] { 70, 78, 74 }, new int[3]);
		assertEquals(70, line.surface(-1));
		assertEquals(74, line.surface(4));
		assertEquals(78, line.surface(8));
		assertEquals(76, line.surface(12));
		assertEquals(74, line.surface(20));
	}

	@Test
	void waterReachesFromAWetPointToTheNextEitherWay() {
		GroundLine line = new GroundLine(new double[] { 0, 8, 9, 12, 13, 20 }, new int[] { 64, 64, 63, 63, 64, 64 },
			new int[] { 0, 0, 3, 2, 0, 0 });
		assertEquals(0, line.water(7.9));
		assertEquals(3, line.water(8.5));
		assertEquals(3, line.water(10));
		assertEquals(2, line.water(12.5));
		assertEquals(0, line.water(13));
		assertEquals(0, line.water(20));
	}
}
