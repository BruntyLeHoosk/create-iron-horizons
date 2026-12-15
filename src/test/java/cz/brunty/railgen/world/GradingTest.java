package cz.brunty.railgen.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class GradingTest {

	@Test
	void anEmbankmentSlopesDownFromTheBallast() {
		double[] distance = { 0, 2.5, 3, 3.5, 4.5, 5.5, 6, 7.5, 8, 9.5 };
		int[] level = { 0, 0, -1, -1, -2, -3, -4, -4, -5, -5 };
		for (int k = 0; k < distance.length; k++)
			assertEquals(level[k], Grading.fillLevel(distance[k]), "fill level " + distance[k] + " from the centre line");
	}

	@Test
	void aCuttingSlopesUpFromTheCessAndTwiceAsSteeplyInRock() {
		double[] distance = { 0, 3.5, 4, 4.5, 5.5, 9, 9.5 };
		int[] soil = { 0, 0, 1, 1, 2, 6, 6 };
		for (int k = 0; k < distance.length; k++) {
			assertEquals(soil[k], Grading.cutLevel(distance[k], false), "cut level in soil at " + distance[k]);
			assertEquals(2 * soil[k], Grading.cutLevel(distance[k], true), "cut level in rock at " + distance[k]);
		}
	}

	@Test
	void theProfileNeverStepsMoreThanItsSlopeAllows() {
		for (double d = 0; d + 1 <= Grading.CORRIDOR; d += 0.01) {
			int fall = Grading.fillLevel(d) - Grading.fillLevel(d + 1);
			assertTrue(fall == 0 || fall == 1, "the embankment falls " + fall + " in the block after " + d);
			int rise = Grading.cutLevel(d + 1, false) - Grading.cutLevel(d, false);
			assertTrue(rise == 0 || rise == 1, "the cutting rises " + rise + " in the block after " + d);
			assertEquals(2 * rise, Grading.cutLevel(d + 1, true) - Grading.cutLevel(d, true));
			assertTrue(Grading.fillLevel(d) <= Grading.cutLevel(d, false));
		}
	}

	@Test
	void onlyGroundOutsideTheProfileIsMoved() {
		assertEquals(1, Grading.grade(5, 1, false), "ground between the two levels stays");
		assertEquals(-3, Grading.grade(5, -3, false));
		assertEquals(2, Grading.grade(5, 10, false), "a hill is cut down to the side of the cutting");
		assertEquals(4, Grading.grade(5, 10, true), "rock stands steeper");
		assertEquals(-3, Grading.grade(5, -10, false), "a hollow is filled up to the slope");
		assertEquals(0, Grading.grade(1, 7, false), "the ballast is level");
		assertEquals(0, Grading.grade(1, -7, false));
	}

	@Test
	void tallSoilAtTheEdgeOfACuttingIsRetained() {
		assertTrue(Grading.retained(9, 10, false));
		assertFalse(Grading.retained(9, 9, false), "a face of three blocks is left to stand");
		assertFalse(Grading.retained(9, 20, true), "rock needs no wall");
		assertFalse(Grading.retained(8, 20, false), "inside the outermost ring the slope goes on");
		assertEquals(10, Grading.wallTop(9, 10));
		assertEquals(12, Grading.wallTop(9, 20), "a wall is at most six blocks tall");
	}

	@Test
	void reachCoversEveryColumnWithinTheRadius() {
		for (double radius : new double[] { 2.5, 4.5, Grading.CORRIDOR }) {
			int reach = Grading.reach(radius);
			int farthest = 0;
			for (double point = 0; point < 1; point += 1 / 64.0)
				for (int column = -40; column <= 40; column++)
					if (Math.abs(column + 0.5 - point) <= radius)
						farthest = Math.max(farthest, Math.abs(column));
			assertEquals(reach, farthest, "farthest column within " + radius + " of a point in block 0");
		}
	}

	/**
	 * The border case of building chunk by chunk: a column whose nearest point of the centre line lies in another
	 * chunk. Whichever chunk measures a column, the chunk it is in or a neighbour that looks one block over its
	 * border, that chunk must have been given every point within the corridor of the column.
	 */
	@Test
	void everyChunkThatMeasuresAColumnKnowsThePointsNearIt() {
		for (double point = -40; point < 40; point += 1 / 16.0)
			for (int column = -80; column <= 80; column++) {
				if (Math.abs(column + 0.5 - point) > Grading.CORRIDOR)
					continue;
				for (int chunk = Math.floorDiv(column - Grading.MARGIN, 16); chunk <= Math.floorDiv(column
					+ Grading.MARGIN, 16); chunk++)
					assertTrue(Grading.firstChunk(point) <= chunk && chunk <= Grading.lastChunk(point), "chunk " + chunk
						+ " measures column " + column + " but is not given the point at " + point);
			}
	}

	@Test
	void pointsAreNotHandedToChunksTheyCannotShape() {
		assertEquals(Math.floorDiv(-Grading.REACH, 16), Grading.firstChunk(0.5));
		assertEquals(0, Grading.firstChunk(Grading.REACH + 0.5));
		assertEquals(0, Grading.lastChunk(15.5 - Grading.REACH));
		assertEquals(1, Grading.lastChunk(16.5 - Grading.REACH));
	}
}
