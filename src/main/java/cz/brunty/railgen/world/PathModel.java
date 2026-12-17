package cz.brunty.railgen.world;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackMaterial;
import com.simibubi.create.content.trains.track.TrackShape;

import cz.brunty.railgen.plan.Dir;
import cz.brunty.railgen.plan.Earthworks;
import cz.brunty.railgen.plan.Layout;
import net.createmod.catnip.data.Couple;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/**
 * A {@link Layout} turned into Create track: block shapes, the curves each block entity owns, and points along
 * the rail centre line from which the ground works around the track are derived.
 */
public final class PathModel {

	/**
	 * A track block: its shape, the curves its block entity holds, and Create's tilt angle of a block in the middle
	 * of a slope, or null where the block lies level.
	 */
	public record TrackBlock(BlockPos pos, TrackShape shape, List<BezierConnection> connections, Double tilt) {}

	private final List<TrackBlock> blocks = new ArrayList<>();
	private final List<Layout.Link> links;
	private final List<double[]> samples = new ArrayList<>(); // x, y, z, arc, tangent x, tangent z
	private final int style;
	private final Map<Long, List<Integer>> samplesByChunk = new HashMap<>();
	private final Map<Long, List<Integer>> blocksByChunk = new HashMap<>();
	private final List<Stretch> stretches = new ArrayList<>();
	private final boolean planned;
	private final Crossing.Heights heights;
	/** Ground is built in pieces no longer than this, each in the materials of the land around it. */
	private static final int PIECE = 192;

	public static PathModel of(Layout layout) {
		return layout.attachment(() -> new PathModel(layout));
	}

	private PathModel(Layout layout) {
		links = layout.links();
		Layout.Block origin = layout.blocks().getFirst();
		style = (int) mix(BlockPos.asLong(origin.x(), origin.y(), origin.z()) ^ origin.dir().ordinal());
		List<Layout.Block> lb = layout.blocks();
		List<List<BezierConnection>> owned = new ArrayList<>(lb.size());
		for (int i = 0; i < lb.size(); i++)
			owned.add(new ArrayList<>(2));
		CurveEnds[] curves = new CurveEnds[lb.size()];
		for (int i = 0; i < lb.size() - 1; i++)
			if (layout.links().get(i) != Layout.Link.ADJ)
				curves[i] = new CurveEnds(lb.get(i), lb.get(i + 1));
		Double[] tilts = tilt(lb, layout.links(), curves);

		double arc = 0;
		double[] blockArc = new double[lb.size()];
		addSample(center(lb.get(0)), arc);
		for (int i = 0; i < lb.size() - 1; i++) {
			Layout.Block a = lb.get(i);
			Layout.Block b = lb.get(i + 1);
			Vec3 ca = center(a);
			Vec3 cb = center(b);
			if (layout.links().get(i) == Layout.Link.ADJ) {
				Vec3 mid = ca.add(cb).scale(0.5);
				arc += ca.distanceTo(mid);
				addSample(mid, arc);
				arc += mid.distanceTo(cb);
				addSample(cb, arc);
				blockArc[i + 1] = arc;
				continue;
			}
			BezierConnection curve = curves[i].connection();
			owned.get(i).add(curve);
			owned.get(i + 1).add(curve.secondary());
			Vec3 start = curve.starts.getFirst();
			Vec3 end = curve.starts.getSecond();
			arc += ca.distanceTo(start);
			addSample(start, arc);
			double length = curve.getLength();
			int count = Math.max(2, (int) Math.ceil(length * 2));
			Vec3 prev = start;
			for (int k = 1; k < count; k++) {
				Vec3 p = curve.getPosition((double) k / count);
				arc += prev.distanceTo(p);
				addSample(p, arc);
				prev = p;
			}
			arc += prev.distanceTo(end);
			addSample(end, arc);
			arc += end.distanceTo(cb);
			addSample(cb, arc);
			blockArc[i + 1] = arc;
		}

		// the plan's arc length and its terrain along the centre line, so a whole cross-section is built the same way
		// in every chunk
		int seg = 0;
		for (double[] sample : samples) {
			if (lb.size() < 2)
				continue;
			while (seg < lb.size() - 2 && blockArc[seg + 1] < sample[3])
				seg++;
			double span = Math.max(1e-9, blockArc[seg + 1] - blockArc[seg]);
			double f = Math.max(0, Math.min(1, (sample[3] - blockArc[seg]) / span));
			double at = layout.arc(seg) + (layout.arc(seg + 1) - layout.arc(seg)) * f;
			sample[8] = at;
			if (layout.hasGround()) {
				sample[6] = layout.ground().surface(at);
				sample[7] = layout.ground().water(at);
			}
		}

		for (int i = 0; i < samples.size(); i++) {
			double[] a = samples.get(Math.max(0, i - 1));
			double[] b = samples.get(Math.min(samples.size() - 1, i + 1));
			double dx = b[0] - a[0];
			double dz = b[2] - a[2];
			double len = Math.max(1e-9, Math.hypot(dx, dz));
			samples.get(i)[4] = dx / len;
			samples.get(i)[5] = dz / len;
		}

		for (int i = 0; i < lb.size(); i++) {
			Layout.Block b = lb.get(i);
			BlockPos pos = new BlockPos(b.x(), b.y(), b.z());
			blocks.add(new TrackBlock(pos, shape(b.dir()), List.copyOf(owned.get(i)), tilts[i]));
			blocksByChunk.computeIfAbsent(ChunkPos.asLong(b.x() >> 4, b.z() >> 4), k -> new ArrayList<>()).add(i);
		}

		planned = layout.hasGround();
		heights = planned ? Crossing.Heights.of(layout::height, layout.ground()::surface, layout.ground()::water)
			: Crossing.Heights.of(layout::height, at -> Double.NEGATIVE_INFINITY, at -> 0);
		List<Earthworks.Run> runs = layout.runs();
		List<Crossing> crossings = Crossing.along(runs, heights, style);
		for (int k = 0; k < runs.size(); k++) {
			Earthworks.Run run = runs.get(k);
			Crossing crossing = crossings.get(k);
			if (crossing != null) {
				// a bridge that runs on into the next path's takes its materials from where the two meet
				if (stretches.isEmpty() || stretches.getLast().crossing != crossing)
					addStretch(Earthworks.Works.BRIDGE, crossing.from, crossing.to, crossing,
						crossing.joinedTo && !crossing.joinedFrom ? layout.length() : crossing.joinedFrom ? 0 : crossing.from);
				continue;
			}
			int pieces = run.works() == Earthworks.Works.GROUND ? Math.max(1, (int) Math.ceil(run.length() / PIECE)) : 1;
			for (int piece = 0; piece < pieces; piece++) {
				double from = run.from() + run.length() * piece / pieces;
				double to = run.from() + run.length() * (piece + 1) / pieces;
				addStretch(run.works(), from, to, null, (from + to) / 2);
			}
		}
	}

	private void addStretch(Earthworks.Works works, double from, double to, Crossing crossing, double biomeAt) {
		double[] s = sampleAt(biomeAt);
		// the track is as high for the next path where the two meet; the surface each plans under it may differ
		boolean atTrack = Double.isNaN(s[6]) || crossing != null && crossing.joined();
		int y = (int) Math.floor(atTrack ? s[1] : s[6]);
		stretches.add(new Stretch(stretches.size(), works, from, to, crossing, (int) Math.floor(s[0]), y,
			(int) Math.floor(s[2])));
	}

	/**
	 * A stretch of the path that is built in one way and of one set of materials: a bridge with the ground inside
	 * it, a tunnel, or a piece of the line on the ground.
	 */
	static final class Stretch {

		final int index;
		final Earthworks.Works works;
		final double from;
		final double to;
		/** The bridge, or null on the ground and in a tunnel. */
		final Crossing crossing;
		private final int x;
		private final int y;
		private final int z;
		private volatile Tones tones;

		private Stretch(int index, Earthworks.Works works, double from, double to, Crossing crossing, int x, int y, int z) {
			this.index = index;
			this.works = works;
			this.from = from;
			this.to = to;
			this.crossing = crossing;
			this.x = x;
			this.y = y;
			this.z = z;
		}

		/**
		 * The materials of the stretch, from the biome the generator puts at one point of it: a bridge takes the bank
		 * it starts from, the others their middle, at the surface. Every chunk finds the same. A bridge joined to the
		 * next path's takes the first materials of the land, as that one does, whatever the seeds of the two paths.
		 */
		Tones tones(Structures.Biomes biomes, int seed) {
			Tones known = tones;
			if (known == null)
				tones = known = Tones.of(StationStyles.Climate.of(biomes.at(x, y, z)),
					crossing != null && crossing.joined() ? 0 : seed);
			return known;
		}
	}

	/** The stretch an arc length of the plan lies in; one beyond an end of the path belongs to the stretch there. */
	Stretch stretchAt(double arc) {
		int lo = 0;
		int hi = stretches.size() - 1;
		while (lo < hi) {
			int mid = (lo + hi + 1) >>> 1;
			if (stretches.get(mid).from <= arc)
				lo = mid;
			else
				hi = mid - 1;
		}
		return stretches.get(lo);
	}

	/**
	 * The bridge beside a stretch of ground that ends within {@code reach} of an arc length: its abutment's wing walls
	 * stand there. Null where there is none.
	 */
	Stretch bridgeBeside(Stretch stretch, double arc, double reach) {
		if (arc - stretch.from < reach && stretch.index > 0 && stretches.get(stretch.index - 1).crossing != null)
			return stretches.get(stretch.index - 1);
		if (stretch.to - arc <= reach && stretch.index < stretches.size() - 1
			&& stretches.get(stretch.index + 1).crossing != null)
			return stretches.get(stretch.index + 1);
		return null;
	}

	/** Whether a stretch is the first or the last of the path, where it meets a station or the next path. */
	boolean outer(Stretch stretch) {
		return stretch.index == 0 || stretch.index == stretches.size() - 1;
	}

	/** The stretches of the path in words, for the log: what each bridge was built as and where it lies. */
	public String describe() {
		StringBuilder text = new StringBuilder();
		for (Stretch stretch : stretches) {
			if (stretch.works == Earthworks.Works.GROUND)
				continue;
			text.append(text.isEmpty() ? "" : ", ").append(stretch.crossing == null ? "tunnel"
				: stretch.crossing.kind.name().toLowerCase(Locale.ROOT) + " of " + stretch.crossing.spans() + " spans")
				.append(String.format(Locale.ROOT, " %.0f..%.0f", stretch.from, stretch.to));
		}
		return text.isEmpty() ? "on the ground all the way" : text.toString();
	}

	/** The length of the path as the plan measures it. */
	double length() {
		return samples.getLast()[8];
	}

	/** Whether the path carries planned terrain, by which its bridges and tunnels are laid out. */
	public boolean planned() {
		return planned;
	}

	/** The height of the bottom of the track between arc lengths of the plan. */
	Crossing.Heights heights() {
		return heights;
	}

	/** How the track is carried at a point of the centre line: on the ground wherever the plan knows no terrain. */
	public Earthworks.Works works(double[] sample) {
		return stretchAt(sample[8]).works;
	}

	/** The last point of the centre line before an arc length of the plan, or the first point if none is. */
	double[] sampleBefore(double arc) {
		return samples.get(Math.max(0, indexAt(arc) - 1));
	}

	/** The point of the centre line nearest to an arc length of the plan. */
	public double[] sampleAt(double arc) {
		return samples.get(indexAt(arc));
	}

	/** The first point of the centre line at an arc length of the plan or beyond it, or the last point. */
	private int indexAt(double arc) {
		int lo = 0;
		int hi = samples.size() - 1;
		while (lo < hi) {
			int mid = (lo + hi) >>> 1;
			if (samples.get(mid)[8] < arc)
				lo = mid + 1;
			else
				hi = mid;
		}
		return lo;
	}

	private void addSample(Vec3 p, double arc) {
		int index = samples.size();
		samples.add(new double[] { p.x, p.y, p.z, arc, 0, 0, Double.NaN, 0, 0 });
		// a sample belongs to every chunk that measures a column from it
		for (int cx = Grading.firstChunk(p.x); cx <= Grading.lastChunk(p.x); cx++)
			for (int cz = Grading.firstChunk(p.z); cz <= Grading.lastChunk(p.z); cz++)
				samplesByChunk.computeIfAbsent(ChunkPos.asLong(cx, cz), k -> new ArrayList<>()).add(index);
	}

	public List<TrackBlock> blocks() {
		return blocks;
	}

	/** How block {@code index} joins block {@code index + 1}. */
	public Layout.Link link(int index) {
		return links.get(index);
	}

	public List<Integer> blocksIn(ChunkPos chunk) {
		return blocksByChunk.getOrDefault(chunk.toLong(), List.of());
	}

	public List<Integer> samplesNear(ChunkPos chunk) {
		return samplesByChunk.getOrDefault(chunk.toLong(), List.of());
	}

	/** Whether any of the works of this path can lie in {@code chunk}. */
	public boolean reaches(ChunkPos chunk) {
		return samplesByChunk.containsKey(chunk.toLong());
	}

	public int sampleCount() {
		return samples.size();
	}

	/** Seed of this path's building style: it chooses among the bridges and materials that suit a place alike. */
	public int style() {
		return style;
	}

	private static long mix(long z) {
		z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
		z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
		return z ^ (z >>> 31);
	}

	/**
	 * {x, y, z, arc length, tangent x, tangent z, planned surface, planned water depth, arc length in the plan} of a
	 * centre-line point; y is the bottom of the track; the planned surface is NaN when the layout carries no terrain.
	 * The plan measures a ramp as long as it is flat, and its runs of bridge and tunnel lie at its arc lengths.
	 */
	public double[] sample(int index) {
		return samples.get(index);
	}

	static TrackShape shape(Dir dir) {
		return switch (dir) {
		case E, W -> TrackShape.XO;
		case N, S -> TrackShape.ZO;
		case SE, NW -> TrackShape.PD;
		case NE, SW -> TrackShape.ND;
		};
	}

	private static Vec3 center(Layout.Block b) {
		return new Vec3(b.x() + 0.5, b.y(), b.z() + 0.5);
	}

	/**
	 * A curve between two track blocks while it is shaped, end by end as Create stores it: index 0 is the end at the
	 * first block. It starts as the curve Create's track placement builds between two level track blocks.
	 */
	private static final class CurveEnds {

		private static final Vec3 UP = new Vec3(0, 1, 0);

		final BlockPos[] pos = new BlockPos[2];
		final Vec3[] start = new Vec3[2];
		final Vec3[] axis = new Vec3[2];
		/** Create's height offset of each end in sixteenths of a block, or null while neither end is tilted. */
		int[] smoothing;

		CurveEnds(Layout.Block a, Layout.Block b) {
			Dir out = a.dir();
			Dir back = b.dir().opposite();
			pos[0] = new BlockPos(a.x(), a.y(), a.z());
			pos[1] = new BlockPos(b.x(), b.y(), b.z());
			start[0] = new Vec3(a.x() + 0.5 + 0.5 * out.dx, a.y(), a.z() + 0.5 + 0.5 * out.dz);
			start[1] = new Vec3(b.x() + 0.5 + 0.5 * back.dx, b.y(), b.z() + 0.5 + 0.5 * back.dz);
			axis[0] = new Vec3(out.dx, 0, out.dz).normalize();
			axis[1] = new Vec3(back.dx, 0, back.dz).normalize();
		}

		void smooth(int end, int pixels) {
			if (smoothing == null)
				smoothing = new int[2];
			smoothing[end] = pixels;
		}

		BezierConnection connection() {
			BezierConnection curve = new BezierConnection(Couple.create(pos[0], pos[1]), Couple.create(start[0], start[1]),
				Couple.create(axis[0], axis[1]), Couple.create(UP, UP), true, false, TrackMaterial.ANDESITE);
			if (smoothing != null)
				curve.smoothing = Couple.create(smoothing[0], smoothing[1]);
			return curve;
		}
	}

	/**
	 * Tilts every track block in the middle of a climb exactly as Create tilts one where a player joins two slopes
	 * ({@code TrackBlockEntityTilt.tryApplySmoothing}): the block becomes a short sloped piece, the upper curve starts
	 * from its raised end, and both curves leave it along the slope, so a chain of ramps reads as one even grade.
	 * Blocks are tilted in path order, the order in which a player building the line would join the ramps. Returns
	 * each block's tilt angle, or null where it stays level.
	 */
	private static Double[] tilt(List<Layout.Block> lb, List<Layout.Link> links, CurveEnds[] curves) {
		Double[] tilts = new Double[lb.size()];
		for (int i = 1; i < lb.size() - 1; i++) {
			if (links.get(i - 1) != Layout.Link.RAMP || links.get(i) != Layout.Link.RAMP)
				continue;
			int below = lb.get(i - 1).y();
			int here = lb.get(i).y();
			int above = lb.get(i + 1).y();
			boolean up = below < here && here < above;
			if (!up && !(below > here && here > above))
				continue;
			// the curve towards the lower neighbour and the one towards the higher, with the index of their end here
			CurveEnds low = up ? curves[i - 1] : curves[i];
			int lowEnd = up ? 1 : 0;
			CurveEnds high = up ? curves[i] : curves[i - 1];
			int highEnd = up ? 0 : 1;
			Vec3 lowestPoint = low.start[1 - lowEnd];
			Vec3 highestPoint = high.start[1 - highEnd];
			double m = (highestPoint.y - lowestPoint.y) / (low.connection().getLength() + high.connection().getLength());
			Vec3 baseAxis = low.axis[lowEnd];
			double baseAxisLength = baseAxis.x != 0 && baseAxis.z != 0 ? Math.sqrt(2) : 1;
			Vec3 diff = high.start[highEnd].subtract(low.start[lowEnd]);
			boolean flip = diff.dot(new Vec3(1, 0, 2).normalize()) <= 0;
			tilts[i] = Math.toDegrees(Mth.atan2(m, 1)) * (flip ? -1 : 1);
			high.start[highEnd] = low.start[lowEnd].add(diff.normalize().add(0, Mth.clamp(m, 0, 1 - 1 / 512.0), 0)
				.normalize().scale(baseAxisLength));
			low.smooth(lowEnd, 0);
			high.smooth(highEnd, Mth.clamp((int) (m * baseAxisLength * 16), 0, 15));
			low.axis[lowEnd] = low.axis[lowEnd].add(0, -m, 0).normalize();
			high.axis[highEnd] = high.axis[highEnd].add(0, m, 0).normalize();
		}
		return tilts;
	}
}
