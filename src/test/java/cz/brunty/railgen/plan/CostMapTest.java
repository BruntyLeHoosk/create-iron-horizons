package cz.brunty.railgen.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import org.junit.jupiter.api.Test;

class CostMapTest {

	@Test
	void keepsTheLastCostOfEveryKeyWhileItGrows() {
		Random random = new Random(1);
		CostMap map = new CostMap();
		Map<Long, Double> expected = new HashMap<>();
		for (int i = 0; i < 50_000; i++) {
			// few enough keys that many are stored again, and their low bits alike as the keys of neighbouring states are
			long key = (long) (random.nextInt(20_000) - 10_000) << 3 | random.nextInt(8);
			double cost = random.nextDouble();
			map.put(key, cost);
			expected.put(key, cost);
		}
		assertEquals(expected.size(), map.size());
		expected.forEach((key, cost) -> assertEquals(cost, map.get(key)));
		assertEquals(Double.POSITIVE_INFINITY, map.get(123_456_789L));
	}

	@Test
	void refusesTheKeyThatMarksAFreeSlot() {
		assertThrows(IllegalArgumentException.class, () -> new CostMap().put(Long.MIN_VALUE, 1));
	}
}
