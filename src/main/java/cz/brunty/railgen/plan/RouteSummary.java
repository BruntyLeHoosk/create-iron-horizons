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
		List<Earthworks.Run> runs = layout.runs();
		int n = blocks.size();
		double[] by = new double[3];
		for (Earthworks.Run run : runs)
			by[section(run)] += run.length();
		int[] line = new int[(n + runs.size()) * 3];
		int points = 0;
		int r = 0;
		for (int i = 0; i < n; i++) {
			Layout.Block b = blocks.get(i);
			while (r + 1 < runs.size() && runs.get(r).to() <= layout.arc(i))
				r++;
			boolean corner = i == 0 || i == n - 1;
			if (!corner) {
				Layout.Block prev = blocks.get(i - 1);
				Layout.Block next = blocks.get(i + 1);
				corner = (long) (b.x() - prev.x()) * (next.z() - b.z()) != (long) (b.z() - prev.z()) * (next.x() - b.x());
			}
			if (corner || runs.get(r).from() == layout.arc(i)) {
				line[points++] = b.x();
				line[points++] = b.z();
				line[points++] = section(runs.get(r));
			}
			// the works that begin between this block and the next
			for (; i + 1 < n && r + 1 < runs.size() && runs.get(r).to() < layout.arc(i + 1); r++) {
				Layout.Block next = blocks.get(i + 1);
				double f = (runs.get(r).to() - layout.arc(i)) / (layout.arc(i + 1) - layout.arc(i));
				line[points++] = (int) Math.round(b.x() + (next.x() - b.x()) * f);
				line[points++] = (int) Math.round(b.z() + (next.z() - b.z()) * f);
				line[points++] = section(runs.get(r + 1));
			}
		}
		return new RouteSummary((int) Math.round(layout.length()), layout.minY(), layout.maxY(), (int) Math.round(
			by[BRIDGE]), (int) Math.round(by[TUNNEL]), route.huts().size(), java.util.Arrays.copyOf(line, points));
	}

	private static int section(Earthworks.Run run) {
		return switch (run.works()) {
		case GROUND -> GROUND;
		case BRIDGE -> BRIDGE;
		case TUNNEL -> TUNNEL;
		};
	}
}
