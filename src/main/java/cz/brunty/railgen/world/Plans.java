package cz.brunty.railgen.world;

import cz.brunty.railgen.plan.NetworkPlan;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.level.LevelEvent;

/** The network plan of the running server's overworld. */
public final class Plans {

	private static NetworkPlan current;
	private static ServerLevel owner;

	private Plans() {}

	/**
	 * Makes the overworld's plan while the level loads: the version of the planning rules it follows is read from
	 * the level's data storage, on the server thread, before any chunk asks for the plan from a generation thread.
	 */
	public static void onLevelLoad(LevelEvent.Load event) {
		if (event.getLevel() instanceof ServerLevel level)
			get(level);
	}

	/** The plan for {@code level}, or null when the network is not generated there. */
	public static synchronized NetworkPlan get(ServerLevel level) {
		if (level.dimension() != Level.OVERWORLD)
			return null;
		if (owner != level) {
			current = new NetworkPlan(level.getSeed(), McTerrain.of(level, level.getSeed()), PlanVersion.of(level));
			owner = level;
		}
		return current;
	}

	public static synchronized void clear() {
		current = null;
		owner = null;
	}
}
