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

	/** Released with the mod's version 0.2.0. */
	@Test
	void versionTwoPlansWhatItPlannedWhenReleased() {
		assertPlans(PlanRules.V2,
			"hubs 6e2170ca281a940f, track a0ace14df511d0bb, trackside 4c806d2b3e7bce68",
			"hubs a28bde99286cb0b3, track 683dd45e88627151, trackside ce3a89cf7bdb2636",
			"hubs aa45cb5d45e11e7e, track e942bb2f1e65b882, trackside 53865a9efaf1cee5",
			"hubs cd362b450a930c13, track 01cb7955c501833e, trackside 5d9c7a1fef673bdb",
			"hubs 6d563a3ef2df331c, track f50b8b5d9c937298, trackside e68c9e759f5a8565");
	}

	/** Released with the mod's version 0.3.0. */
	@Test
	void versionThreePlansWhatItPlannedWhenReleased() {
		assertPlans(PlanRules.V3,
			"hubs 763963ab8779688d, track 097a0919da4d4ac1, trackside 5162212ae8e9cd9b",
			"hubs 5c7e772eae2781ec, track 0bd3a617e039b72b, trackside 4fda926d91317980",
			"hubs 134b58b7c910420a, track 0807dc7b53c7dcbd, trackside 031e959aa28f04e6",
			"hubs a23063db187b05b6, track feb3ac9ba6f00885, trackside 147bec135734d8fa",
			"hubs d256ce220f5691d2, track 7baf92004a4cc208, trackside db52a6a3e46d3399");
	}
}
