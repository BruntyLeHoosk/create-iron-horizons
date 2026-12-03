package cz.brunty.railgen.plan;

/**
 * Where the track needs a bridge or a tunnel, judged from the planned terrain under it. The world side builds by
 * these rules and the planner's summaries report by them, so a map shows the bridges and tunnels that get built.
 */
public final class Earthworks {

	/** Deeper gaps under the track are bridged instead of filled. */
	public static final int EMBANKMENT_MAX = 3;
	/** Ground this far above the bottom of the track makes a tunnel: six blocks of clearance and a three block roof. */
	public static final int TUNNEL_COVER = 9;

	private Earthworks() {}

	public static boolean tunnel(int trackY, double surface) {
		return surface >= trackY + TUNNEL_COVER;
	}

	public static boolean bridge(int trackY, double surface, int water) {
		return !tunnel(trackY, surface) && (water > 0 || trackY - surface > EMBANKMENT_MAX);
	}
}
