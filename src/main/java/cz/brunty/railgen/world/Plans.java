package cz.brunty.railgen.world;

import cz.brunty.railgen.plan.NetworkPlan;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/** The network plan of the running server's overworld. */
public final class Plans {

	private static NetworkPlan current;
	private static ServerLevel owner;

	private Plans() {}

	/** The plan for {@code level}, or null when the network is not generated there. */
	public static synchronized NetworkPlan get(ServerLevel level) {
		if (level.dimension() != Level.OVERWORLD)
			return null;
		if (owner != level) {
			owner = level;
			current = new NetworkPlan(level.getSeed(), new McTerrain(level.getChunkSource().getGenerator(),
				level.getChunkSource().randomState(), level));
		}
		return current;
	}

	public static synchronized void clear() {
		current = null;
		owner = null;
	}
}
