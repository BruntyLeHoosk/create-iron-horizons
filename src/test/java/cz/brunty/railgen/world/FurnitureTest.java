package cz.brunty.railgen.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import cz.brunty.railgen.world.Furniture.Piece;

class FurnitureTest {

	private static Map<Piece, Integer> count(double length, double step, double slice, double phase, boolean left) {
		Map<Piece, Integer> count = new EnumMap<>(Piece.class);
		for (double arc = phase; arc <= length; arc += step) {
			Piece piece = Furniture.piece(arc, length, slice, left);
			if (piece != null)
				count.merge(piece, 1, Integer::sum);
		}
		return count;
	}

	@Test
	void lampsStandOnAlternatingSidesAtASteadySpacingWithAMilePostOppositeEverySecond() {
		double length = 1000;
		Map<Piece, Integer> left = count(length, 1, 1, 0, true);
		Map<Piece, Integer> right = count(length, 1, 1, 0, false);
		// places 48 to 960: twenty of them, the even ones lit on the left
		assertEquals(10, left.get(Piece.LAMP));
		assertEquals(10, right.get(Piece.LAMP));
		assertEquals(10, right.get(Piece.MILE));
		assertNull(left.get(Piece.MILE));
		assertEquals(Piece.LAMP, Furniture.piece(96, length, 1, true));
		assertEquals(Piece.MILE, Furniture.piece(96, length, 1, false));
		assertEquals(Piece.LAMP, Furniture.piece(144, length, 1, false));
		assertNull(Furniture.piece(144, length, 1, true));
		assertNull(Furniture.piece(97, length, 1, true));
	}

	@Test
	void aPlaceIsOneColumnOnADiagonalToo() {
		double slice = Math.sqrt(2);
		// of the two lines of columns in the band, one lies half a slice further along
		for (double phase : new double[] { 0, 0.2, 0.6 }) {
			int lamps = 0;
			for (double line = 0; line < slice; line += slice / 2)
				lamps += count(1010, slice, slice, phase + line, true).getOrDefault(Piece.LAMP, 0);
			assertEquals(10, lamps, "from " + phase);
		}
	}

	@Test
	void aSignalStandsBeforeEachEndAndNothingNearerToIt() {
		double length = 700;
		assertEquals(Piece.SIGNAL, Furniture.piece(Furniture.SIGNAL, length, 1, true));
		assertNull(Furniture.piece(Furniture.SIGNAL, length, 1, false));
		assertEquals(Piece.SIGNAL, Furniture.piece(length - Furniture.SIGNAL, length, 1, false));
		assertEquals(1, count(length, 1, 1, 0, true).get(Piece.SIGNAL));
		assertEquals(1, count(length, 1, 1, 0, false).get(Piece.SIGNAL));
		for (double arc = 0; arc < Furniture.ENDS; arc++) {
			assertNull(Furniture.piece(arc, length, 1, true));
			assertNull(Furniture.piece(length - arc, length, 1, false));
		}
	}

	@Test
	void aThirdOfTheLineIsFencedInWholeStretches() {
		int fenced = 0;
		int stretches = 3000;
		for (int stretch = 0; stretch < stretches; stretch++) {
			boolean first = Furniture.fenced(stretch * Furniture.FENCED, 12345);
			assertEquals(first, Furniture.fenced(stretch * Furniture.FENCED + Furniture.FENCED - 0.5, 12345));
			if (first)
				fenced++;
		}
		assertTrue(fenced > stretches / 4 && fenced < stretches * 5 / 12, fenced + " of " + stretches);
	}
}
