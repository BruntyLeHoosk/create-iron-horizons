package cz.brunty.railgen.world;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleUnaryOperator;

import cz.brunty.railgen.plan.Earthworks;

/**
 * A bridge as it is built: the bridge runs of a path that belong together, with the short stretches of ground between
 * them, as one structure of one kind. Its abutments stand at its two ends and its piers at equal distances between
 * them, so every position follows from the plan alone and each chunk builds the same bridge.
 */
final class Crossing {

	/** What a bridge is built as. */
	enum Kind {
		/** A masonry deck on two abutments over a stream or a small dip. */
		SLAB(0, 0),
		/** A low timber trestle on bents. */
		TRESTLE(6, 0.5),
		/** A masonry viaduct of arches on slender piers. */
		VIADUCT(12, 1),
		/** A tall masonry viaduct of wide arches on heavy piers. */
		ARCHES(18, 2),
		/** A deck on steel girders carried by girder towers. */
		GIRDER(16, 2),
		/** A through truss of steel girders on masonry piers. */
		TRUSS(24, 1.5);

		/** The distance between piers the kind is built for; the spans of a bridge are made equal near it. */
		final int nominal;
		/** Half the length of a pier along the track. */
		final double pier;

		Kind(int nominal, double pier) {
			this.nominal = nominal;
			this.pier = pier;
		}
	}

	/** Ground shorter than this between two bridges is built as part of them where the track lies on top of it. */
	static final int GAP = 24;
	/** Ground under the track lower than this above its bottom lets a gap between two bridges be bridged solid. */
	static final int GAP_COVER = 1;
	/** A bridge this short over a gap this shallow is a slab. */
	static final int SLAB_LENGTH = 14;
	static final int SLAB_HEIGHT = 6;
	/** Water at least this wide is crossed on steel. */
	static final int WIDE = 24;
	/** A through truss is at least this long. */
	static final int TRUSS_LENGTH = 32;
	/** A dry gap no deeper and no longer than this is crossed on a timber trestle. */
	static final int TRESTLE_HEIGHT = 10;
	static final int TRESTLE_LENGTH = 72;
	/** A deeper valley is crossed on round arches, and one deeper than {@link #TOWER_HEIGHT} on girder towers. */
	static final int ARCH_HEIGHT = 14;
	static final int TOWER_HEIGHT = 40;
	/** Blocks of track at each end that stand on the abutment. */
	static final int ABUTMENT = 2;
	/** The panels of a truss, from post to post. */
	static final int PANEL = 4;
	/**
	 * An arch whose crown would stand lower than this over dry ground under the middle of its span is not opened: the
	 * span is built as a wall, since a slot is all that would show of it. Over water even a slot stays open.
	 */
	static final int OPENING = 2;
	/** The springing of an arch is kept this far above the ground or the water under the middle of its span. */
	static final int SPRINGING = 1;

	final Kind kind;
	final double from;
	final double to;
	/** Arc lengths of the ends of the spans: the first and the last stand on abutments, the others are piers. */
	private final double[] piers;
	/** Stretches of ground inside the bridge, as pairs of arc lengths: the deck lies on solid masonry there. */
	private final double[] solid;
	/** The spans of a viaduct that are built as a wall, the ground under them being too high for an arch. */
	private final boolean[] walled;
	/** How far the arch of each span of a viaduct rises from its springing to its crown: 0 is a level soffit. */
	private final int[] rise;
	/** Whether the track keeps to one line along x or z all the way across. */
	final boolean straight;
	/** Whether the track keeps to one height all the way across. */
	final boolean level;
	/** Whether the bridge begins, or ends, where its path does: the next path may run on over a bridge of its own. */
	final boolean joinedFrom;
	final boolean joinedTo;

	private Crossing(Kind kind, double from, double to, double[] solid, Heights heights, boolean straight,
		boolean joinedFrom, boolean joinedTo) {
		this.kind = kind;
		this.from = from;
		this.to = to;
		this.solid = solid;
		this.straight = straight;
		this.level = heights.lowest(from, to) == heights.highest(from, to);
		this.joinedFrom = joinedFrom;
		this.joinedTo = joinedTo;
		// a truss is made of whole panels, with a plain deck left at each end, and its piers stand under posts
		double structure = kind == Kind.TRUSS ? PANEL * Math.floor((to - from - 2 * ABUTMENT) / PANEL) : to - from;
		double first = from + (to - from - structure) / 2;
		int spans = kind.nominal == 0 ? 1 : Math.max(1, (int) Math.round(structure / kind.nominal));
		piers = new double[spans + 1];
		for (int k = 0; k <= spans; k++) {
			double along = structure * k / spans;
			piers[k] = first + (kind == Kind.TRUSS ? PANEL * Math.round(along / PANEL) : along);
		}
		walled = new boolean[spans];
		rise = new int[spans];
		if (kind == Kind.VIADUCT || kind == Kind.ARCHES)
			for (int k = 0; k < spans; k++) {
				double middle = (piers[k] + piers[k + 1]) / 2;
				double third = (piers[k + 1] - piers[k]) / 6;
				int room = heights.room(middle - third, middle + third);
				walled[k] = !heights.wet(piers[k], piers[k + 1]) && room < crown(kind) + OPENING;
				rise[k] = (int) Math.max(0, Math.min(halfClear(k), room - crown(kind) - SPRINGING));
			}
	}

	/** How far below the bottom of the track the crown of an arch of a kind lies, its ring included. */
	static int crown(Kind kind) {
		return kind == Kind.ARCHES ? 3 : 2;
	}

	/**
	 * The kind of bridge for a gap: from its length, the greatest height of the track over the ground or the bed of
	 * the water, the depth of the water, and whether the track runs straight along an axis and level. The seed only
	 * chooses where two kinds fit alike. A bridge {@code joined} to the next path, at an end of its own, is of masonry
	 * whatever it crosses, as a bridge of that path is there, so the two meet as one.
	 */
	static Kind kind(double length, double height, int water, boolean straight, boolean level, boolean joined,
		int seed) {
		if (length <= SLAB_LENGTH && height <= SLAB_HEIGHT)
			return Kind.SLAB;
		if (joined)
			return height > ARCH_HEIGHT ? Kind.ARCHES : Kind.VIADUCT;
		if (water > 0) {
			if (length < WIDE)
				return Kind.VIADUCT;
			return straight && level && length >= TRUSS_LENGTH ? Kind.TRUSS : Kind.GIRDER;
		}
		if (height > TOWER_HEIGHT)
			return Kind.GIRDER;
		if (height > ARCH_HEIGHT)
			return Kind.ARCHES;
		if (height <= TRESTLE_HEIGHT && length <= TRESTLE_LENGTH)
			return Kind.TRESTLE;
		return Math.floorMod(seed, 3) == 0 ? Kind.GIRDER : Kind.VIADUCT;
	}

	/**
	 * The bridges along a path, one entry per run: the crossing a run belongs to, or null for a run that is not part
	 * of a bridge. Bridge runs with only a short stretch of ground between them are of one kind, chosen for all of
	 * them together, and where the track lies on that ground they are one structure.
	 */
	static List<Crossing> along(List<Earthworks.Run> runs, Heights heights, int seed) {
		List<Crossing> crossings = new ArrayList<>();
		for (int i = 0; i < runs.size(); i++)
			crossings.add(null);
		for (int a = 0; a < runs.size(); a++) {
			if (runs.get(a).works() != Earthworks.Works.BRIDGE)
				continue;
			int b = a;
			while (b + 2 < runs.size() && gap(runs.get(b + 1)) && runs.get(b + 2).works() == Earthworks.Works.BRIDGE)
				b += 2;
			double length = 0;
			double height = 0;
			int water = 0;
			boolean straight = true;
			for (int k = a; k <= b; k += 2) {
				Earthworks.Run run = runs.get(k);
				length += run.length();
				height = Math.max(height, run.height());
				water = Math.max(water, run.water());
			}
			for (int k = a; k <= b; k++)
				straight &= runs.get(k).straight();
			double from = runs.get(a).from();
			double to = runs.get(b).to();
			boolean level = heights.lowest(from, to) == heights.highest(from, to);
			Kind kind = kind(length, height, water, straight, level, a == 0 || b == runs.size() - 1, seed);
			for (int first = a; first <= b;) {
				int last = first;
				List<Double> solid = new ArrayList<>();
				while (last + 2 <= b && runs.get(last + 1).cover() <= GAP_COVER) {
					solid.add(runs.get(last + 1).from());
					solid.add(runs.get(last + 1).to());
					last += 2;
				}
				Crossing crossing = new Crossing(kind, runs.get(first).from(), runs.get(last).to(),
					solid.stream().mapToDouble(Double::doubleValue).toArray(), heights, straight, first == 0,
					last == runs.size() - 1);
				for (int k = first; k <= last; k++)
					crossings.set(k, crossing);
				first = last + 2;
			}
			a = b;
		}
		return crossings;
	}

	/** The height of the bottom of the track along a path, and of the planned surface under it. */
	interface Heights {

		int lowest(double from, double to);

		int highest(double from, double to);

		/** The least number of rows open between the surface and the bottom of the track, between two arc lengths. */
		int room(double from, double to);

		/** Whether water lies under the track anywhere between two arc lengths. */
		boolean wet(double from, double to);

		/** The highest first air over the ground or the water between two arc lengths. */
		int surface(double from, double to);

		/**
		 * From the height of the track, of the first air over the ground or the water, and the depth of the water, by
		 * arc length.
		 */
		static Heights of(DoubleUnaryOperator height, DoubleUnaryOperator surface, DoubleUnaryOperator water) {
			return new Heights() {

				@Override
				public boolean wet(double from, double to) {
					for (double at = from; at < to + 1; at++)
						if (water.applyAsDouble(Math.min(at, to)) > 0)
							return true;
					return false;
				}

				@Override
				public int surface(double from, double to) {
					double highest = Double.NEGATIVE_INFINITY;
					for (double at = from; at < to + 1; at++)
						highest = Math.max(highest, surface.applyAsDouble(Math.min(at, to)));
					return (int) Math.floor(highest);
				}

				@Override
				public int room(double from, double to) {
					double room = Double.MAX_VALUE;
					for (double at = from; at < to + 1; at++) {
						double arc = Math.min(at, to);
						room = Math.min(room, Math.floor(height.applyAsDouble(arc) + 1e-4) - surface.applyAsDouble(arc));
					}
					return (int) Math.floor(room);
				}

				@Override
				public int lowest(double from, double to) {
					double lowest = Math.min(height.applyAsDouble(from), height.applyAsDouble(to));
					for (double at = Math.ceil(from); at < to; at++)
						lowest = Math.min(lowest, height.applyAsDouble(at));
					return (int) Math.floor(lowest + 1e-4);
				}

				@Override
				public int highest(double from, double to) {
					double highest = Math.max(height.applyAsDouble(from), height.applyAsDouble(to));
					for (double at = Math.ceil(from); at < to; at++)
						highest = Math.max(highest, height.applyAsDouble(at));
					return (int) Math.floor(highest + 1e-4);
				}
			};
		}
	}

	private static boolean gap(Earthworks.Run run) {
		return run.works() == Earthworks.Works.GROUND && run.length() < GAP;
	}

	int spans() {
		return piers.length - 1;
	}

	/** Arc length where span {@code index} begins: a pier stands there, or for the first span an abutment. */
	double pier(int index) {
		return piers[index];
	}

	/** The span an arc length lies in, from 0; what lies beyond the spans belongs to the first and the last. */
	int spanAt(double arc) {
		int span = 0;
		while (span < spans() - 1 && arc >= piers[span + 1])
			span++;
		return span;
	}

	/** The end of a span nearest to an arc length, as the index of the span that begins there. */
	int nearest(double arc) {
		int span = spanAt(arc);
		return arc - piers[span] < piers[span + 1] - arc ? span : span + 1;
	}

	/** Whether the body of a pier reaching {@code half} either way along the track stands at an arc length. */
	boolean pierAt(double arc, double half) {
		int nearest = nearest(arc);
		return nearest > 0 && nearest < spans() && arc >= piers[nearest] - half && arc < piers[nearest] + half;
	}

	/**
	 * Whether the single slice of columns of a bent, a post or a tower leg stands at an arc length, {@code offset}
	 * along the track from a pier: of the columns one behind another along the track, exactly one is in a slice. The
	 * ends of the bridge count only with {@code ends}.
	 */
	boolean sliceAt(double arc, double offset, double slice, boolean ends) {
		int nearest = nearest(arc - offset);
		return (ends || nearest > 0 && nearest < spans()) && slice(arc - offset - piers[nearest], slice);
	}

	/** Whether a distance along the track falls into the one slice of columns around zero. */
	static boolean slice(double distance, double slice) {
		return distance >= -slice / 2 && distance < slice / 2;
	}

	/**
	 * Whether the deck at an arc length lies on an abutment, on ground inside the bridge, or on a span built as a
	 * wall.
	 */
	boolean solid(double arc) {
		if (arc < from + ABUTMENT || arc >= to - ABUTMENT || walled[spanAt(arc)])
			return true;
		for (int k = 0; k < solid.length; k += 2)
			if (arc >= solid[k] - ABUTMENT && arc < solid[k + 1] + ABUTMENT)
				return true;
		return false;
	}

	/** Whether an arc length lies in the outermost slice of columns of the bridge, where its railings end. */
	boolean end(double arc, double slice) {
		return arc < from + slice || arc >= to - slice;
	}

	/** Whether the bridge reaches an end of its path, where the next path may run on over a bridge of its own. */
	boolean joined() {
		return joinedFrom || joinedTo;
	}

	/** Whether a post of the truss stands at an arc length: one every panel from the first pier to the last. */
	boolean post(double arc, double slice) {
		double along = arc - piers[0];
		return trussed(arc, slice) && slice(along - PANEL * Math.round(along / PANEL), slice);
	}

	/** Whether an arc length lies between the first and the last post of the truss, both included. */
	boolean trussed(double arc, double slice) {
		return arc >= piers[0] - slice / 2 && arc < piers[spans()] + slice / 2;
	}

	/** Half the clear width of a span, between the faces of its piers. */
	private double halfClear(int span) {
		return (piers[span + 1] - piers[span]) / 2 - kind.pier;
	}

	/**
	 * How far the arch of a span rises: as high as half its clear width, a round arch, where the ground or the water
	 * under the middle of the span leaves room for it, and less where it does not, so that the arch stays open from
	 * pier to pier instead of standing in the ground or in the water.
	 */
	int rise(int span) {
		return rise[span];
	}

	/**
	 * How many blocks below its crown the underside of an arch lies at {@code arc}: the arc of a circle that rises
	 * {@link #rise} over the clear span between two piers. Beside a pier it is the greatest depth, where the pier
	 * takes over.
	 */
	int soffit(double arc) {
		int span = spanAt(arc);
		int height = rise[span];
		if (height == 0)
			return 0;
		double half = halfClear(span);
		// a column is as deep as its side towards the pier, so the ring comes down steeply where it meets the pier
		double c = Math.min(Math.abs(arc - (piers[span] + piers[span + 1]) / 2) + 0.5, half);
		double radius = (half * half + height * height) / (2.0 * height);
		return (int) Math.round(radius - Math.sqrt(radius * radius - c * c));
	}
}
