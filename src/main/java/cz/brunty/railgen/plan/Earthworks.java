package cz.brunty.railgen.plan;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Where the track runs on the ground, on a bridge or in a tunnel, judged from the planned terrain under it. A path
 * is classified once into runs; the world side builds by them and the planner's summaries report by them, so a map
 * shows the bridges and tunnels that get built.
 */
public final class Earthworks {

	/** A bridge reaches as far as the gap under the track is deeper than this. */
	public static final int EMBANKMENT_MAX = 3;
	/** A dry gap is bridged only where it gets deeper than this; a shallower one is filled all the way. */
	public static final int FILL_MAX = 6;
	/** Ground this far above the bottom of the track makes a tunnel: six blocks of clearance and a three block roof. */
	public static final int TUNNEL_COVER = 9;
	/** Ground this far above the bottom of the track buries the lining of a tunnel. */
	public static final int LINING_COVER = 7;
	/** A cutting can be opened under this much ground; a short tunnel under more is built all the same. */
	public static final int CUTTING_MAX = 14;
	/**
	 * A tunnel and a bridge over dry land are at least this long, and a shorter gap between two tunnels or two
	 * bridges is closed where the ground allows: works of a few blocks would be stubs.
	 */
	public static final int SHORTEST = 12;
	/** A bridge over water ends this far beyond the water, on the bank. */
	public static final int SEAT = 2;

	private Earthworks() {}

	/** How a stretch of track is carried. */
	public enum Works { GROUND, BRIDGE, TUNNEL }

	/**
	 * A stretch of a path that is built in one way.
	 *
	 * @param works    how the track is carried along it
	 * @param from     arc length along the path where it begins
	 * @param to       arc length where it ends
	 * @param height   greatest height of the bottom of the track above the ground, or above the bed under water
	 * @param water    greatest depth of water under it
	 * @param cover    greatest height of the surface above the bottom of the track
	 * @param straight whether the track keeps to one line along x or z
	 */
	public record Run(Works works, double from, double to, double height, int water, double cover, boolean straight) {

		public double length() {
			return to - from;
		}
	}

	public static boolean tunnel(double trackY, double surface) {
		return surface >= trackY + TUNNEL_COVER;
	}

	public static boolean bridge(double trackY, double surface, int water) {
		return !tunnel(trackY, surface) && (water > 0 || trackY - surface > EMBANKMENT_MAX);
	}

	/**
	 * The runs of ground, bridge and tunnel along a path, in order and without gaps. Block by block the track is first
	 * taken as its height above the planned terrain says; then works that are not worth building are dropped and
	 * short gaps are closed, so the line does not flicker between them:
	 * <ul>
	 * <li>a dry gap is bridged only if it is long and somewhere deep enough, otherwise filled;</li>
	 * <li>a bridge over water ends on the bank, {@link #SEAT} blocks beyond the water;</li>
	 * <li>a short stretch of ground between two bridges is bridged where the track stays above the ground, and one
	 * between two tunnels is tunnelled where the ground would bury the lining;</li>
	 * <li>a short tunnel becomes a cutting where one can be opened, and is lengthened where the ground stands too
	 * high for that.</li>
	 * </ul>
	 */
	public static List<Run> runs(Layout layout) {
		double length = layout.length();
		int n = Math.max(1, (int) Math.ceil(length));
		Works[] works = new Works[n];
		double[] above = new double[n];
		int[] water = new int[n];
		Arrays.fill(works, Works.GROUND);
		if (layout.hasGround())
			for (int i = 0; i < n; i++) {
				double at = (i + Math.min(i + 1, length)) / 2;
				double y = layout.height(at);
				double surface = layout.ground().surface(at);
				water[i] = layout.ground().water(at);
				above[i] = y - surface;
				works[i] = tunnel(y, surface) ? Works.TUNNEL : bridge(y, surface, water[i]) ? Works.BRIDGE : Works.GROUND;
			}

		for (int a = 0, b; a < n; a = b) {
			b = end(works, a);
			if (works[a] == Works.BRIDGE && max(water, a, b) == 0 && (b - a < SHORTEST || max(above, a, b) <= FILL_MAX))
				Arrays.fill(works, a, b, Works.GROUND);
		}
		for (int a = 0, b; a < n; a = b) {
			b = end(works, a);
			if (works[a] != Works.BRIDGE)
				continue;
			if (water[a] > 0)
				for (int i = a - 1; i >= Math.max(0, a - SEAT) && works[i] == Works.GROUND; i--)
					works[i] = Works.BRIDGE;
			if (water[b - 1] > 0)
				for (int seat = b + SEAT; b < Math.min(n, seat) && works[b] == Works.GROUND; b++)
					works[b] = Works.BRIDGE;
		}
		for (int a = 0, b; a < n; a = b) {
			b = end(works, a);
			if (works[a] != Works.GROUND || a == 0 || b == n || b - a >= SHORTEST || works[a - 1] != works[b])
				continue;
			if (works[b] == Works.BRIDGE ? min(above, a, b) > 0 : max(above, a, b) <= -LINING_COVER)
				Arrays.fill(works, a, b, works[b]);
		}
		for (int a = 0, b; a < n; a = b) {
			b = end(works, a);
			if (works[a] != Works.TUNNEL || b - a >= SHORTEST)
				continue;
			if (min(above, a, b) >= -CUTTING_MAX) {
				Arrays.fill(works, a, b, Works.GROUND);
				continue;
			}
			int from = a;
			for (boolean grown = true; grown && b - from < SHORTEST;) {
				grown = false;
				if (b < n && works[b] == Works.GROUND) {
					works[b++] = Works.TUNNEL;
					grown = true;
				}
				if (b - from < SHORTEST && from > 0 && works[from - 1] == Works.GROUND) {
					works[--from] = Works.TUNNEL;
					grown = true;
				}
			}
		}

		List<Run> runs = new ArrayList<>();
		for (int a = 0, b; a < n; a = b) {
			b = end(works, a);
			double height = 0;
			for (int i = a; i < b; i++)
				height = Math.max(height, above[i] + water[i]);
			double to = Math.min(b, length);
			runs.add(new Run(works[a], a, to, height, max(water, a, b), Math.max(0, -min(above, a, b)), straight(layout, a,
				to)));
		}
		return List.copyOf(runs);
	}

	/** The end of the stretch of equal works that begins at {@code from}. */
	private static int end(Works[] works, int from) {
		int end = from + 1;
		while (end < works.length && works[end] == works[from])
			end++;
		return end;
	}

	private static double min(double[] values, int from, int to) {
		double min = values[from];
		for (int i = from + 1; i < to; i++)
			min = Math.min(min, values[i]);
		return min;
	}

	private static double max(double[] values, int from, int to) {
		double max = values[from];
		for (int i = from + 1; i < to; i++)
			max = Math.max(max, values[i]);
		return max;
	}

	private static int max(int[] values, int from, int to) {
		int max = values[from];
		for (int i = from + 1; i < to; i++)
			max = Math.max(max, values[i]);
		return max;
	}

	/** Whether the path keeps to one line along x or z between two arc lengths. */
	private static boolean straight(Layout layout, double from, double to) {
		List<Layout.Link> links = layout.links();
		if (layout.blocks().getFirst().dir().diagonal() && links.isEmpty())
			return false;
		for (int i = layout.linkAt(from); i < links.size() && layout.arc(i) < to; i++)
			if (links.get(i) == Layout.Link.TURN || layout.blocks().get(i).dir().diagonal())
				return false;
		return true;
	}
}
