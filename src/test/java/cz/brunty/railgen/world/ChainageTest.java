package cz.brunty.railgen.world;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ChainageTest {

	private static final double DIAGONAL = Math.sqrt(0.5);

	@Test
	void columnsAbreastShareOnePosition() {
		for (int across = -4; across <= 4; across++)
			assertEquals(12, Chainage.project(10, 5.5, 0.5, 1, 0, 7.5, across + 0.5), 1e-9);
		// across a diagonal: one step along x and one back along z stays abreast
		for (int across = -4; across <= 4; across++)
			assertEquals(10, Chainage.project(10, 5.5, 5.5, DIAGONAL, DIAGONAL, 5.5 + across, 5.5 - across), 1e-9);
	}

	@Test
	void positionsRunAlongTheTrackWhicheverPointIsNearest() {
		// the same column seen from two points of a diagonal centre line half a block apart
		double fromFirst = Chainage.project(20, 8.5, 8.5, DIAGONAL, DIAGONAL, 11.5, 9.5);
		double fromSecond = Chainage.project(20.5, 8.5 + 0.5 * DIAGONAL, 8.5 + 0.5 * DIAGONAL, DIAGONAL, DIAGONAL, 11.5,
			9.5);
		assertEquals(fromFirst, fromSecond, 1e-9);
	}

	@Test
	void aSpanWrapsBothWays() {
		assertEquals(3.5, Chainage.within(19.5, 16), 1e-9);
		assertEquals(15.5, Chainage.within(-0.5, 16), 1e-9);
		assertEquals(0, Chainage.within(32, 16), 1e-9);
	}

	/** Along an axis every row of columns beside the track has exactly one column in each one-slice structure. */
	@Test
	void oneSliceHoldsOneColumnOfEveryRowOnAnAxis() {
		double slice = Chainage.slice(1, 0);
		for (int row = -3; row <= 3; row++)
			assertEquals(10, columnsInSlices(1, 0, slice, row, 0, 1), "row " + row);
	}

	/**
	 * On a diagonal the columns of a row are 1.41 apart along the track and neighbouring rows are staggered, which
	 * is where a window of one block lost piers and posts.
	 */
	@Test
	void oneSliceHoldsOneColumnOfEveryRowOnADiagonal() {
		double slice = Chainage.slice(DIAGONAL, DIAGONAL);
		for (int row = -5; row <= 5; row++)
			assertEquals(10, columnsInSlices(DIAGONAL, DIAGONAL, slice, row, 1, 1), "row " + row);
	}

	/** Counts the columns of one row, over ten spans of sixteen blocks, that fall into the first slice of a span. */
	private static int columnsInSlices(double tangentX, double tangentZ, double slice, int row, int stepX, int stepZ) {
		int found = 0;
		// a row runs along the track: on the axis x at a fixed z, on the diagonal at a fixed difference of x and z
		for (int k = -400; k <= 400; k++) {
			double x = stepZ == 0 ? k + 0.5 : k + row + 0.5;
			double z = stepZ == 0 ? row + 0.5 : k + 0.5;
			double arc = Chainage.project(0, 0.5, 0.5, tangentX, tangentZ, x, z);
			if (arc >= 0 && arc < 160 && Chainage.within(arc, 16) < slice)
				found++;
		}
		return found;
	}
}
