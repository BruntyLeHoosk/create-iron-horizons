package cz.brunty.railgen.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class PlanAheadTest {

	@Test
	void twoCoresAreLeftToTheServerAndSmallMachinesStillPlan() {
		assertEquals(1, PlanAhead.threads(1));
		assertEquals(1, PlanAhead.threads(2));
		assertEquals(1, PlanAhead.threads(3));
		assertEquals(2, PlanAhead.threads(4));
		assertEquals(6, PlanAhead.threads(8));
		assertEquals(8, PlanAhead.threads(16));
		assertEquals(8, PlanAhead.threads(64));
	}
}
