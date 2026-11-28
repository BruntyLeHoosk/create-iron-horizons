package cz.brunty.railgen.world;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackMaterial;
import com.simibubi.create.content.trains.track.TrackShape;

import cz.brunty.railgen.plan.Dir;
import cz.brunty.railgen.plan.Layout;
import net.createmod.catnip.data.Couple;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/**
 * A {@link Layout} turned into Create track: block shapes, the curves each block entity owns, and points along
 * the rail centre line from which the ground works around the track are derived.
 */
public final class PathModel {

	/** Samples belong to every chunk within this many blocks, enough for the widest ground works. */
	static final int SAMPLE_REACH = 4;

	public record TrackBlock(BlockPos pos, TrackShape shape, List<BezierConnection> connections) {}

	private final List<TrackBlock> blocks = new ArrayList<>();
	private final List<Layout.Link> links;
	private final List<double[]> samples = new ArrayList<>(); // x, y, z, arc, tangent x, tangent z
	private final int style;
	private final Map<Long, List<Integer>> samplesByChunk = new HashMap<>();
	private final Map<Long, List<Integer>> blocksByChunk = new HashMap<>();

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
			BezierConnection curve = curve(a, b);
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

		// planned terrain along the centre line, so a whole cross-section is built the same way in every chunk
		int seg = 0;
		for (double[] sample : samples) {
			if (!layout.hasGround() || lb.size() < 2) {
				sample[6] = Double.NaN;
				continue;
			}
			while (seg < lb.size() - 2 && blockArc[seg + 1] < sample[3])
				seg++;
			double span = Math.max(1e-9, blockArc[seg + 1] - blockArc[seg]);
			double f = Math.max(0, Math.min(1, (sample[3] - blockArc[seg]) / span));
			sample[6] = layout.ground(seg) + (layout.ground(seg + 1) - layout.ground(seg)) * f;
			sample[7] = Math.max(layout.water(seg), layout.water(seg + 1));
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
			blocks.add(new TrackBlock(pos, shape(b.dir()), List.copyOf(owned.get(i))));
			blocksByChunk.computeIfAbsent(ChunkPos.asLong(b.x() >> 4, b.z() >> 4), k -> new ArrayList<>()).add(i);
		}
	}

	private void addSample(Vec3 p, double arc) {
		int index = samples.size();
		samples.add(new double[] { p.x, p.y, p.z, arc, 0, 0, Double.NaN, 0 });
		int x0 = ((int) Math.floor(p.x) - SAMPLE_REACH) >> 4;
		int x1 = ((int) Math.floor(p.x) + SAMPLE_REACH) >> 4;
		int z0 = ((int) Math.floor(p.z) - SAMPLE_REACH) >> 4;
		int z1 = ((int) Math.floor(p.z) + SAMPLE_REACH) >> 4;
		for (int cx = x0; cx <= x1; cx++)
			for (int cz = z0; cz <= z1; cz++)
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

	public int sampleCount() {
		return samples.size();
	}

	/** Seed of this path's building style: bridge type, masonry, tunnel lighting. */
	public int style() {
		return style;
	}

	private static long mix(long z) {
		z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
		z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
		return z ^ (z >>> 31);
	}

	/**
	 * {x, y, z, arc length, tangent x, tangent z, planned surface, planned water depth} of a centre-line point; y is
	 * the bottom of the track; the planned surface is NaN when the layout carries no terrain.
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

	/** The same curve Create's track placement builds between two flat track blocks. */
	static BezierConnection curve(Layout.Block a, Layout.Block b) {
		Dir out = a.dir();
		Dir back = b.dir().opposite();
		Vec3 endA = new Vec3(a.x() + 0.5 + 0.5 * out.dx, a.y(), a.z() + 0.5 + 0.5 * out.dz);
		Vec3 endB = new Vec3(b.x() + 0.5 + 0.5 * back.dx, b.y(), b.z() + 0.5 + 0.5 * back.dz);
		Vec3 axisA = new Vec3(out.dx, 0, out.dz).normalize();
		Vec3 axisB = new Vec3(back.dx, 0, back.dz).normalize();
		Vec3 up = new Vec3(0, 1, 0);
		return new BezierConnection(Couple.create(new BlockPos(a.x(), a.y(), a.z()), new BlockPos(b.x(), b.y(), b.z())),
			Couple.create(endA, endB), Couple.create(axisA, axisB), Couple.create(up, up), true, false,
			TrackMaterial.ANDESITE);
	}
}
