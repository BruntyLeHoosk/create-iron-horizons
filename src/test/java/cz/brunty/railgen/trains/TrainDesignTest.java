package cz.brunty.railgen.trains;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class TrainDesignTest {

	@Test
	void theLargestCarriageCountsTheBlocksOfOneCarriageOnly() {
		List<TrainDesign.Carriage> carriages = List.of(new TrainDesign.Carriage(-2, 3), new TrainDesign.Carriage(4, 9));
		List<TrainDesign.Part> parts = new ArrayList<>();
		for (int a = -2; a <= 3; a++)
			parts.add(new TrainDesign.Part(a, 1, 0, null, null));
		for (int a = 4; a <= 9; a++)
			for (int s = -1; s <= 1; s++)
				parts.add(new TrainDesign.Part(a, 1, s, null, null));
		assertEquals(18, TrainDesign.largestCarriage(parts, carriages));
		assertEquals(0, TrainDesign.largestCarriage(parts, List.of()));
	}
}
