package cz.brunty.railgen.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import cz.brunty.railgen.world.Tunnels.Part;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.StairsShape;

class TunnelsTest {

	private static final double DIAGONAL = Math.sqrt(2);

	/** The parts of a column from the row of the track up to the roof, one letter each: open, haunch, lining. */
	private static String section(double d, double slice) {
		StringBuilder text = new StringBuilder();
		for (int row = 0; row <= Tunnels.ROOF; row++)
			text.append(Tunnels.part(d, slice, row).name().charAt(0));
		return text.toString();
	}

	@Test
	void onAnAxisTheWallsCloseInOnStairsToACrownThreeBlocksWide() {
		assertEquals("OOOOOOOOL", section(0, 1));
		assertEquals("OOOOOOOOL", section(1, 1));
		assertEquals("OOOOOOOHL", section(2, 1));
		assertEquals("OOOOOHLLL", section(3, 1));
		assertEquals("LLLLLLLLL", section(4, 1));
	}

	@Test
	void onADiagonalTheSectionIsTheSameShapeByHalfBlocks() {
		assertEquals("OOOOOOOOL", section(DIAGONAL, DIAGONAL));
		assertEquals("OOOOOOOHL", section(1.5 * DIAGONAL, DIAGONAL));
		assertEquals("OOOOOOOLL", section(2 * DIAGONAL, DIAGONAL));
		assertEquals("LLLLLLLLL", section(2.5 * DIAGONAL, DIAGONAL));
	}

	@Test
	void theGaugeStaysOpenOnEveryLine() {
		for (double slice = 1; slice <= DIAGONAL + 1e-9; slice += 0.05)
			for (double d = 0; d <= 6; d += 0.05)
				for (int row = 1; row <= Grading.HEADROOM; row++)
					if (!Grading.clears(d, slice, 0.5))
						assertEquals(Part.OPEN, Tunnels.part(d, slice, row), d + " " + slice + " " + row);
	}

	@Test
	void theRingBordersTheOpening() {
		assertTrue(Tunnels.ring(0, 1, Tunnels.ROOF));
		assertTrue(Tunnels.ring(4, 1, 2));
		assertTrue(Tunnels.ring(3, 1, 6));
		assertFalse(Tunnels.ring(3, 1, Tunnels.ROOF));
		assertFalse(Tunnels.ring(5, 1, 2));
		assertFalse(Tunnels.ring(1, 1, 3));
	}

	@Test
	void aNicheIsTheWallBesideTheOpeningAndTheColumnBehindClosesIt() {
		assertTrue(Tunnels.niche(4, 1));
		assertFalse(Tunnels.niche(3, 1));
		assertFalse(Tunnels.niche(5, 1));
		assertTrue(Tunnels.behindNiche(5, 1));
		assertTrue(Tunnels.niche(2.5 * DIAGONAL, DIAGONAL));
		assertFalse(Tunnels.niche(3 * DIAGONAL, DIAGONAL));
	}

	@Test
	void onEveryHeadingEachColumnBesideANicheBeyondTheLiningClosesIt() {
		for (double angle = 0; angle < Math.PI / 2; angle += 0.01) {
			double tx = Math.cos(angle);
			double tz = Math.sin(angle);
			double slice = tx + tz;
			for (int x = -8; x <= 8; x++)
				for (int z = -8; z <= 8; z++) {
					if (!Tunnels.niche(Math.abs((x + 0.5) * tz - (z + 0.5) * tx), slice))
						continue;
					for (int[] step : new int[][] { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } }) {
						double d = Math.abs((x + step[0] + 0.5) * tz - (z + step[1] + 0.5) * tx);
						if (d > TrackBuilder.TUNNEL_WALL)
							assertTrue(Tunnels.behindNiche(d, slice), "at " + angle + " the column at " + d + " is open");
					}
				}
		}
	}

	@Test
	void nichesAlternateSidesAndKeepAwayFromTheMouths() {
		double length = 200;
		assertFalse(Tunnels.nicheAt(5, length, 1, true));
		assertFalse(Tunnels.nicheAt(5, length, 1, false));
		assertTrue(Tunnels.nicheAt(Tunnels.NICHE_FROM, length, 1, true));
		assertFalse(Tunnels.nicheAt(Tunnels.NICHE_FROM, length, 1, false));
		assertTrue(Tunnels.nicheAt(Tunnels.NICHE_FROM + Tunnels.NICHE + 1, length, 1, false));
		assertFalse(Tunnels.nicheAt(Tunnels.NICHE_FROM + Tunnels.NICHE_LENGTH, length, 1, true));
		assertFalse(Tunnels.nicheAt(length - 10, length, 1, true));
	}

	@Test
	void aHaunchTurnsItsFootAwayFromTheLine() {
		BlockState stairs = Blocks.STONE_BRICK_STAIRS.defaultBlockState();
		BlockState east = Tunnels.haunch(stairs, 3, 0.2);
		assertEquals(Direction.EAST, east.getValue(StairBlock.FACING));
		assertEquals(Half.TOP, east.getValue(StairBlock.HALF));
		assertEquals(StairsShape.STRAIGHT, east.getValue(StairBlock.SHAPE));
		assertEquals(Direction.NORTH, Tunnels.haunch(stairs, 0.1, -3).getValue(StairBlock.FACING));
		// north-east of the line the foot stands against the north and the east side
		BlockState corner = Tunnels.haunch(stairs, 2, -2);
		assertEquals(Direction.EAST, corner.getValue(StairBlock.FACING));
		assertEquals(StairsShape.INNER_LEFT, corner.getValue(StairBlock.SHAPE));
		assertEquals(StairsShape.INNER_RIGHT, Tunnels.haunch(stairs, 2, 2).getValue(StairBlock.SHAPE));
	}
}
