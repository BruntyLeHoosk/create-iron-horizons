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
	void tallSoilAtTheEdgeOfACuttingIsRetained() {
		assertTrue(Grading.retained(9, 10, false));
		assertTrue(Grading.retained(9, 9, false), "four blocks over the ring cut inside it");
		assertFalse(Grading.retained(9, 8, false), "a face of three blocks over the ring inside is left to stand");
		assertFalse(Grading.retained(9, 20, true), "rock needs no wall");
		assertFalse(Grading.retained(8, 14, false), "inside the outermost ring the slope goes on");
		assertEquals(10, Grading.wallTop(9, 10));
		assertEquals(12, Grading.wallTop(9, 20), "a wall is at most six blocks tall");
	}

	/**
	 * Ground beyond the corridor keeps its height, which can rise far above the outermost ring: cut there, the ring
	 * would leave a face of any height against it. Soil in that ring is therefore never cut, only walled.
	 */
	@Test
	void soilInTheOutermostRingIsNotCut() {
		assertFalse(Grading.cuts(9, false));
		assertFalse(Grading.cuts(Grading.CORRIDOR, false));
		assertTrue(Grading.cuts(Grading.CORRIDOR - 1, false));
		assertTrue(Grading.cuts(9, true), "rock is cut to its steeper slope, its face is a bluff");
		for (int ground = 7; ground <= 9 + Grading.MAX_FACE; ground++) {
			int inside = Grading.cutLevel(8, false);
			boolean walled = Grading.retained(9, ground, false);
			assertEquals(ground - inside > Grading.MAX_FACE, walled, "soil " + ground + " high in the outermost ring");
		}
	}

	@Test
	void aRailingPostStaysOutsideTheGauge() {
		double diagonal = Math.sqrt(2);
		for (int k = 0; k <= 6; k++) {
			double d = k;
			assertEquals(k == 3, Grading.railing(d, 1), "railing " + d + " from a straight line along an axis");
		}
		for (int k = 0; k <= 8; k++) {
			double d = k * diagonal / 2;
			assertEquals(k == 5 || k == 6, Grading.railing(d, diagonal), "railing " + d + " from a diagonal line");
		}
		for (double slice = 1; slice <= diagonal; slice += 0.01)
			for (double d = 0; d < 6; d += 0.01)
				if (Grading.railing(d, slice)) {
					assertTrue(d - Grading.POST * slice > Grading.GAUGE, "post " + d + " from the line reaches the gauge");
					assertTrue(d <= Grading.deckEdge(slice), "railing " + d + " beyond the deck");
				}
	}

	@Test
	void aBlockClearsTheGaugeOnlyWhenItsCornerDoes() {
		double diagonal = Math.sqrt(2);
		assertTrue(Grading.clears(3, 1, 0.5), "a block three from a straight line touches the gauge");
		assertFalse(Grading.clears(2 * diagonal, diagonal, 0.5), "its corner reaches in on a diagonal");
		assertTrue(Grading.clears(2.5 * diagonal, diagonal, 0.5));
	}

	@Test
	void aPierBesideAnotherTrackClearsItsGaugeOnlyBelowOrAboveIt() {
		double diagonal = Math.sqrt(2);
		assertTrue(Grading.clears(3, 1, 0.5, 0, -1, 8), "the pier of a portal beside its own straight track");
		assertFalse(Grading.clears(3, diagonal, 0.5, 0, -1, 8), "the same pier beside a track leaving on a diagonal");
		assertTrue(Grading.clears(3, diagonal, 0.5, 0, -1, 0), "the row of the track's bottom lies below its gauge");
		assertFalse(Grading.clears(3, diagonal, 0.5, 0, Grading.HEADROOM, 8), "a tunnel's gauge reaches its crown");
		assertTrue(Grading.clears(3, diagonal, 0.5, 0, Grading.HEADROOM + 1, 8), "the lintel above it");
		assertTrue(Grading.clears(3, diagonal, 0.5, 10, -1, 8), "a track crossing above on a bridge");
	}

	@Test
	void groundTooHighToOpenStaysBehindAWall() {
		assertFalse(Grading.capped(Grading.MAX_CUT));
		assertTrue(Grading.capped(Grading.MAX_CUT + 1));
		assertTrue(Grading.retained(6, Grading.MAX_CUT + 1, false), "soil that is not opened is not left bare");
		assertFalse(Grading.retained(6, Grading.MAX_CUT + 1, true));
		assertEquals(3 + Grading.WALL_HEIGHT, Grading.wallTop(6, Grading.MAX_CUT + 1));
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
