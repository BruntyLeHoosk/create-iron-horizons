package cz.brunty.railgen.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Pins what the planner lays out for fixed seeds. A world keeps the network it was begun with only while its version
 * of the plan gives the same hubs, track and trackside structures for the same seed, so the value of a released
 * version must never change. The value of the version in development changes with every change to its output: put
 * the new one in then, knowingly.
 */
class GoldenMasterTest {

	/** Seeds with the amplitude of their terrain: steep with lakes, gentle with every kind of station, and flat. */
	private static final long[] SEEDS = { 12345L, 7L, 99L, 2L, 3L };
	private static final double[] AMPLITUDES = { 24, 40, 18, 6, 0 };

	private static void assertPlans(PlanRules rules, String... expected) {
		for (int i = 0; i < SEEDS.length; i++) {
			NetworkPlan plan = new NetworkPlan(SEEDS[i], new SyntheticTerrain(AMPLITUDES[i]), rules);
			assertEquals(expected[i], PlanDigest.of(plan, -2, -2, 1, 1), "version " + rules.version() + ", seed "
				+ SEEDS[i]);
		}
	}

	@Test
	void versionsAreNumberedFromOneAndOnlyTheNewestIsNotFrozen() {
		List<PlanRules> all = PlanRules.all();
		for (int i = 0; i < all.size(); i++) {
			assertEquals(i + 1, all.get(i).version());
			assertSame(all.get(i), PlanRules.of(i + 1));
			if (all.get(i) != PlanRules.NEWEST)
				assertNotNull(all.get(i).frozen(), "version " + (i + 1) + " is released and must be frozen");
		}
		assertSame(PlanRules.NEWEST, all.getLast());
		assertNull(PlanRules.NEWEST.frozen());
		assertNull(PlanRules.of(all.size() + 1));
	}

	/** Released with the mod's version 0.1.0. */
	@Test
	void versionOnePlansWhatItPlannedWhenReleased() {
		assertPlans(PlanRules.V1,
			"hubs 41cf20509061705c, track e92185abda4f3271, trackside cd8d099e25851bb9",
			"hubs f3f117f4c561ccd9, track 72c8c59e03f514b2, trackside 7f1f4fbbd401ec00",
			"hubs 8297d96245e65210, track 3e5081effaec76e1, trackside 1946498138e89da4",
			"hubs d5ff50abeb46f684, track bb4f9c30b9272a54, trackside e8a29b848bd2b402",
			"hubs 2286737005f1af82, track eb82d59dded8fa1a, trackside 405b58c30b6827f6");
	}

	/** In development: not released yet. */
	@Test
	void versionTwoPlansWhatItPlannedLast() {
		assertPlans(PlanRules.V2,
			"hubs da8fa6b08151478c, track 182863ab60a48772, trackside 1fbf43d88845f2cd",
			"hubs e5780e0ae960d134, track 9be296d5b08e367f, trackside 8b4365240a9ccc47",
			"hubs 4e078de361b87acc, track c80653da593c8710, trackside 60b2ed4abc6968e4",
			"hubs cd362b450a930c13, track 8c96d5b072d9391a, trackside 1ebcb2de0797f694",
			"hubs 6d563a3ef2df331c, track f50b8b5d9c937298, trackside e68c9e759f5a8565");
	}
}
