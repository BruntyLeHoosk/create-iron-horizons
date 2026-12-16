package cz.brunty.railgen.plan;

import java.util.List;

import cz.brunty.railgen.plan.v1.PlannerV1;
import cz.brunty.railgen.plan.v2.PlannerV2;

/**
 * The rules a world's network is planned by. A world keeps the version it was begun with: chunks generated later
 * must get track that meets the track already standing, so a released version plans the same hubs, track and
 * trackside structures from the same seed for good. Only the newest version, which the planner's own code
 * implements, may still change, until it is released.
 *
 * @param version what a world stores to find its rules again
 * @param frozen  the planner of a released version, or null for the newest one
 */
public record PlanRules(int version, FrozenPlanner frozen) {

	/** The network of the mod's version 0.1.0. */
	public static final PlanRules V1 = new PlanRules(1, new PlannerV1());
	/** The network of the mod's version 0.2.0. */
	public static final PlanRules V2 = new PlanRules(2, new PlannerV2());
	public static final PlanRules V3 = new PlanRules(3, null);
	/** The rules of a new world. */
	public static final PlanRules NEWEST = V3;

	private static final List<PlanRules> ALL = List.of(V1, V2, V3);

	/** Every version, oldest first. */
	public static List<PlanRules> all() {
		return ALL;
	}

	/** The rules of {@code version}, or null if this build of the mod does not know them. */
	public static PlanRules of(int version) {
		for (PlanRules rules : ALL)
			if (rules.version == version)
				return rules;
		return null;
	}
}
