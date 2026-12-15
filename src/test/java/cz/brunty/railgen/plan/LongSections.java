package cz.brunty.railgen.plan;

import java.util.List;
import java.util.Locale;

/** Draws a layout over its planned terrain as text, for the messages of failed assertions. */
final class LongSections {

	private static final int WIDTH = 120;
	private static final int HEIGHT = 40;

	private LongSections() {}

	/**
	 * The long section of a layout with its runs listed under it: ground {@code #}, water {@code ~}, and the track as
	 * {@code =} on the ground, {@code B} on a bridge and {@code T} in a tunnel.
	 */
	static String draw(Layout layout) {
		List<Earthworks.Run> runs = layout.runs();
		double along = Math.max(1, Math.ceil(layout.length() / WIDTH));
		int columns = (int) Math.ceil(layout.length() / along);
		double[] track = new double[columns];
		double[] surface = new double[columns];
		double[] bed = new double[columns];
		char[] works = new char[columns];
		double lo = Double.MAX_VALUE;
		double hi = -Double.MAX_VALUE;
		for (int c = 0, r = 0; c < columns; c++) {
			double at = Math.min(layout.length(), (c + 0.5) * along);
			while (r + 1 < runs.size() && runs.get(r).to() < at)
				r++;
			track[c] = layout.height(at);
			surface[c] = layout.hasGround() ? layout.ground().surface(at) : track[c];
			bed[c] = surface[c] - (layout.hasGround() ? layout.ground().water(at) : 0);
			works[c] = switch (runs.get(r).works()) {
			case GROUND -> '=';
			case BRIDGE -> 'B';
			case TUNNEL -> 'T';
			};
			lo = Math.min(lo, Math.min(track[c], bed[c]) - 1);
			hi = Math.max(hi, Math.max(track[c], surface[c]) + 1);
		}
		double up = Math.max(1, Math.ceil((hi - lo) / HEIGHT));
		StringBuilder out = new StringBuilder("\n");
		for (double y = Math.floor(hi / up) * up; y >= lo; y -= up) {
			out.append(String.format(Locale.ROOT, "%4.0f ", y));
			for (int c = 0; c < columns; c++)
				out.append(track[c] >= y && track[c] < y + up ? works[c] : y < bed[c] ? '#' : y < surface[c] ? '~' : ' ');
			out.append('\n');
		}
		out.append(String.format(Locale.ROOT, "one column is %.0f blocks along, one row %.0f up%n", along, up));
		for (Earthworks.Run run : runs)
			out.append(String.format(Locale.ROOT, "%s %.0f-%.0f: height %.1f, water %d, cover %.1f%s%n", run.works(),
				run.from(), run.to(), run.height(), run.water(), run.cover(), run.straight() ? ", straight" : ""));
		return out.toString();
	}
}
