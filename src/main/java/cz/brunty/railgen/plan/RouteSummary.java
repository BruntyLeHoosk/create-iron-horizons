package cz.brunty.railgen.plan;

import java.util.List;

/**
 * A route at a glance, for maps and chat: how long it is, how high it runs, how much of it is bridge and tunnel, and a
 * simplified line of it.
 *
 * @param length    blocks of track from one hub's port to the other's
 * @param minY      lowest height of the track
 * @param maxY      highest height of the track
 * @param bridged   blocks of track on bridges and viaducts
 * @param tunnelled blocks of track in tunnels
 * @param huts      lineman's huts along it
 * @param line      the route's line as {x, z, section} triples: a point wherever its heading or the kind of its works
 *                  changes, each with the {@link #GROUND}, {@link #BRIDGE} or {@link #TUNNEL} section that starts there
 */
public record RouteSummary(int length, int minY, int maxY, int bridged, int tunnelled, int huts, int[] line) {

	public static final int GROUND = 0;
	public static final int BRIDGE = 1;
	public static final int TUNNEL = 2;

	public static RouteSummary of(Route route) {
		Layout layout = route.layout();
		List<Layout.Block> blocks = layout.blocks();
		int n = blocks.size();
		int[] section = new int[n];
		for (int i = 0; i < n; i++)
			section[i] = section(layout, i);
		double length = 0;
		double[] by = new double[3];
		int[] line = new int[n * 3];
		int points = 0;
		for (int i = 0; i < n; i++) {
			Layout.Block b = blocks.get(i);
			if (i > 0 && i < n - 1) {
				Layout.Block prev = blocks.get(i - 1);
				Layout.Block next = blocks.get(i + 1);
				boolean straight = (long) (b.x() - prev.x()) * (next.z() - b.z()) == (long) (b.z() - prev.z())
					* (next.x() - b.x());
				if (straight && section[i] == section[i - 1])
					continue;
			}
			line[points++] = b.x();
			line[points++] = b.z();
			line[points++] = section[i];
		}
		for (int i = 0; i + 1 < n; i++) {
			double d = Math.hypot(blocks.get(i + 1).x() - blocks.get(i).x(), blocks.get(i + 1).z() - blocks.get(i).z());
			length += d;
			by[section[i]] += d;
		}
		return new RouteSummary((int) Math.round(length), layout.minY(), layout.maxY(), (int) Math.round(by[BRIDGE]),
			(int) Math.round(by[TUNNEL]), route.huts().size(), java.util.Arrays.copyOf(line, points));
	}

	private static int section(Layout layout, int i) {
		if (!layout.hasGround())
			return GROUND;
		int y = layout.blocks().get(i).y();
		if (Earthworks.tunnel(y, layout.ground(i)))
			return TUNNEL;
		return Earthworks.bridge(y, layout.ground(i), layout.water(i)) ? BRIDGE : GROUND;
	}
}
