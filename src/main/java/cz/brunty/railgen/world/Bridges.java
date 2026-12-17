package cz.brunty.railgen.world;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Map;

import cz.brunty.railgen.world.LineMaterials.Stone;
import cz.brunty.railgen.world.LineMaterials.Timber;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.material.Fluids;

/**
 * Builds the bridges of a chunk, column by column, as their {@link Crossing} lays them out: a slab, a timber trestle,
 * a viaduct of low or of round arches, a deck on girder towers, or a through truss. Every bridge stands on a masonry
 * abutment at each end, where its railings end in a pillar; the ground inside a bridge is built as solid masonry
 * under the same deck and railings, so the bridge is one structure from end to end.
 */
final class Bridges {

	/** The low arches of a viaduct rise this much. */
	private static final int RISE = 4;
	/** The two bents of a girder tower stand this far either side of its pier's place. */
	private static final double TOWER = 1.5;
	/** Half the length along the track of the masonry pier under a girder bridge that turns. */
	private static final double PIER = 1;
	/** The foot of a girder tower is masonry this high. */
	private static final int PLINTH = 2;
	/** Blocks of height between the ties of a girder tower, and of a trestle's bent. */
	private static final int TOWER_TIE = 5;
	private static final int BENT_TIE = 4;
	/** The top chord of a truss lies this far above the bottom of the track, over the loading gauge. */
	private static final int CHORD = TrackBuilder.CLEARANCE + 1;
	/** Piers of a bridge on a path without planned terrain stand this far apart. */
	private static final int PLAIN_SPAN = 14;

	private final TrackBuilder b;
	/** The level of the lowest track of each span of the bridges seen so far: its arch is laid out from it. */
	private final Map<Crossing, int[]> levels = new IdentityHashMap<>();

	Bridges(TrackBuilder b) {
		this.b = b;
	}

	/** The deck, the railing and whatever carries them in column i, whose gauge is open already. */
	void column(int i, int x, int y, int z) {
		Crossing crossing = b.stretch[i].crossing;
		if (crossing == null) {
			plain(i, x, y, z);
			return;
		}
		double a = b.arc[i];
		boolean solid = crossing.solid(a);
		deck(i, x, y, z, crossing.kind, solid);
		if (solid)
			fill(i, x, y - 3, z, false);
		else
			switch (crossing.kind) {
			case SLAB -> {}
			case VIADUCT, ARCHES -> arches(i, x, y, z, crossing);
			case TRESTLE -> trestle(i, x, y, z, crossing);
			case GIRDER -> girders(i, x, y, z, crossing);
			case TRUSS -> floor(i, x, y, z, crossing);
			}
		if (crossing.kind == Crossing.Kind.TRUSS && crossing.trussed(a, b.slice[i]) && b.axisAlong(i) != null)
			truss(i, x, y, z, crossing);
		else if (b.railing(i, y + 1))
			railing(i, x, y, z, crossing);
	}

	/** The deck: ballast on masonry over arches and abutments, planks on a trestle, plates on steel. */
	private void deck(int i, int x, int y, int z, Crossing.Kind kind, boolean solid) {
		double d = b.dist[i];
		Stone m = b.stone(i);
		if (solid || kind == Crossing.Kind.SLAB || kind == Crossing.Kind.VIADUCT || kind == Crossing.Kind.ARCHES) {
			b.carry(i, x, y - 2, z, m.block());
			boolean bedded = d <= TrackBuilder.GAUGE && b.out.get(x, y - 2, z) == m.block();
			b.carry(i, x, y - 1, z, bedded ? b.ballast(i) : d <= TrackBuilder.GAUGE ? m.block() : m.accent());
		} else if (kind == Crossing.Kind.TRESTLE) {
			Timber w = timber(i);
			Direction.Axis along = b.axisAlong(i);
			b.carry(i, x, y - 1, z, d <= TrackBuilder.GAUGE || along == null ? w.planks() : w.beam(along));
		} else
			b.carry(i, x, y - 1, z, d <= TrackBuilder.CORE ? LineMaterials.DECK : LineMaterials.DECK_EDGE);
	}

	/** Masonry from row {@code from} down to the ground, with an accent course on top where {@code capped}. */
	private void fill(int i, int x, int from, int z, boolean capped) {
		if (b.ground[i] == TrackBuilder.NONE)
			return;
		for (int yy = from; yy > b.ground[i]; yy--)
			b.carry(i, x, yy, z, capped && yy == from ? b.stone(i).accent() : b.masonry(i, x, yy, z));
	}

	/**
	 * The railing of the bridge's kind, and in its place a masonry pillar where the bridge ends and over the piers of
	 * a viaduct; lanterns stand on the pillars and on the railing over the piers of the other kinds. Off the axes the
	 * posts of a wall would stand in a zigzag, each one a corner, so a masonry parapet is of whole blocks there.
	 */
	private void railing(int i, int x, int y, int z, Crossing crossing) {
		double a = b.arc[i];
		double slice = b.slice[i];
		boolean masonry = crossing.kind == Crossing.Kind.SLAB || crossing.kind == Crossing.Kind.VIADUCT
			|| crossing.kind == Crossing.Kind.ARCHES;
		boolean overPier = crossing.sliceAt(a, 0, slice, false);
		boolean lit = overPier && (crossing.kind.nominal >= 16 || crossing.nearest(a) % 2 == 0);
		if (b.clear(i, y, y, 0.5) && (crossing.end(a, slice) || masonry && overPier)) {
			b.out.set(x, y, z, b.stone(i).block());
			if (crossing.end(a, slice) || lit)
				b.out.set(x, y + 1, z, LineMaterials.LAMP_STANDING);
			return;
		}
		if (masonry && b.axisAlong(i) == null && b.clear(i, y, y, 0.5)) {
			b.out.set(x, y, z, b.stone(i).block());
			return;
		}
		BlockState rail = masonry ? b.stone(i).wall()
			: crossing.kind == Crossing.Kind.TRESTLE ? timber(i).fence() : LineMaterials.BARS;
		b.out.setConnected(x, y, z, rail);
		if (lit && !masonry && b.clear(i, y + 1, y + 1, TrackBuilder.LANTERN))
			b.out.set(x, y + 1, z, LineMaterials.LAMP_STANDING);
	}

	/**
	 * A viaduct: piers down to the ground and arches between them, low ones or round ones. Each arch is laid out
	 * from the lowest track of its span, so it is whole where the track climbs over it, and its ring is drawn in the
	 * accent of the masonry. Along an axis a stair under the ring rounds every step the ring takes down to a pier.
	 */
	private void arches(int i, int x, int y, int z, Crossing crossing) {
		if (b.ground[i] == TrackBuilder.NONE)
			return;
		double a = b.arc[i];
		boolean round = crossing.kind == Crossing.Kind.ARCHES;
		if (crossing.pierAt(a, crossing.kind.pier)) {
			fill(i, x, y - 3, z, false);
			return;
		}
		int span = crossing.spanAt(a);
		int rise = round ? 0 : RISE;
		int bottom = level(i, crossing, span) - Crossing.crown(crossing.kind) - crossing.soffit(a, rise);
		for (int yy = y - 3; yy >= Math.max(bottom, b.ground[i] + 1); yy--)
			b.carry(i, x, yy, z, yy == bottom ? b.stone(i).accent() : b.masonry(i, x, yy, z));
		Direction.Axis along = b.axisAlong(i);
		if (along == null || bottom - 1 <= b.ground[i] || !b.out.get(x, bottom - 1, z).isAir())
			return;
		boolean onwards = a >= (crossing.pier(span) + crossing.pier(span + 1)) / 2;
		double beside = onwards ? a + 1 : a - 1;
		if (crossing.pierAt(beside, crossing.kind.pier) || crossing.soffit(beside, rise) == crossing.soffit(a, rise))
			return;
		double heading = along == Direction.Axis.X ? b.point[i][4] : b.point[i][5];
		Direction pier = Direction.fromAxisAndDirection(along,
			heading > 0 == onwards ? Direction.AxisDirection.POSITIVE : Direction.AxisDirection.NEGATIVE);
		b.carry(i, x, bottom - 1, z, b.stone(i).stairs().setValue(StairBlock.FACING, pier).setValue(StairBlock.HALF,
			Half.TOP));
	}

	/** The level of the lowest track of a span, from the plan, so every chunk lays the arch out alike. */
	private int level(int i, Crossing crossing, int span) {
		int[] known = levels.computeIfAbsent(crossing, c -> {
			int[] none = new int[c.spans()];
			Arrays.fill(none, TrackBuilder.NONE);
			return none;
		});
		if (known[span] == TrackBuilder.NONE)
			known[span] = b.path(i).heights().lowest(crossing.pier(span), crossing.pier(span + 1));
		return known[span];
	}

	/**
	 * A timber trestle: stringers under the deck's edges and, at every bent, a cap beam on two legs with fence ties
	 * between them.
	 */
	private void trestle(int i, int x, int y, int z, Crossing crossing) {
		double d = b.dist[i];
		Timber w = timber(i);
		Direction.Axis along = b.axisAlong(i);
		boolean bent = crossing.sliceAt(b.arc[i], 0, b.slice[i], false);
		if (bent && d <= TrackBuilder.SIDE)
			b.carry(i, x, y - 2, z, along == null ? w.planks() : w.beam(TrackBuilder.across(along)));
		else if (d > TrackBuilder.CORE && d <= TrackBuilder.GAUGE)
			b.carry(i, x, y - 2, z, along == null ? w.planks() : w.beam(along));
		if (!bent || b.ground[i] == TrackBuilder.NONE)
			return;
		if (d > TrackBuilder.GAUGE && d <= TrackBuilder.SIDE)
			for (int yy = y - 3; yy > b.ground[i]; yy--)
				b.carry(i, x, yy, z, w.beam(null));
		else if (d <= TrackBuilder.GAUGE)
			for (int yy = y - 2 - BENT_TIE; yy > b.ground[i] + 1; yy -= BENT_TIE)
				if (b.out.get(x, yy, z).isAir())
					b.carryConnected(i, x, yy, z, w.fence());
	}

	/** The timber of column i; over lava the masonry takes its place, which does not burn. */
	private Timber timber(int i) {
		return b.lava[i] ? LineMaterials.fireproof(b.stone(i)) : b.timber(i);
	}

	/** A girder along {@code axis} under the deck, which holds the water it lies in. */
	private BlockState beam(int x, int y, int z, Direction.Axis axis) {
		return LineMaterials.girder(axis, b.out.get(x, y, z).getFluidState().isSourceOfType(Fluids.WATER));
	}

	/**
	 * A deck on Create girders: a beam under each edge, and at every pier of a straight bridge a tower of two bents,
	 * each a pair of girder legs on a masonry foot under a cross beam, tied to each other every few blocks of
	 * height. Girders lie along x or z only, so a bridge that turns stands on masonry piers instead.
	 */
	private void girders(int i, int x, int y, int z, Crossing crossing) {
		double d = b.dist[i];
		double a = b.arc[i];
		Direction.Axis along = b.axisAlong(i);
		boolean edge = d > TrackBuilder.CORE && d <= TrackBuilder.GAUGE;
		if (!crossing.straight) {
			if (edge)
				b.carryConnected(i, x, y - 2, z, along == null ? LineMaterials.IRON : beam(x, y - 2, z, along));
			if (d <= TrackBuilder.SIDE && crossing.pierAt(a, PIER))
				fill(i, x, d <= TrackBuilder.CORE ? y - 2 : y - 3, z, true);
			return;
		}
		boolean bent = crossing.sliceAt(a, -TOWER, b.slice[i], false) || crossing.sliceAt(a, TOWER, b.slice[i], false);
		if (edge)
			b.carryConnected(i, x, y - 2, z, along == null ? LineMaterials.IRON : beam(x, y - 2, z, along));
		else if (bent && d <= TrackBuilder.CORE)
			b.carryConnected(i, x, y - 2, z,
				along == null ? LineMaterials.IRON : beam(x, y - 2, z, TrackBuilder.across(along)));
		if (b.ground[i] == TrackBuilder.NONE)
			return;
		int foot = b.ground[i] + PLINTH;
		if (bent && edge) {
			for (int yy = y - 3; yy > foot; yy--)
				b.carryConnected(i, x, yy, z, beam(x, yy, z, Direction.Axis.Y));
			for (int yy = Math.min(foot, y - 3); yy > b.ground[i]; yy--)
				b.carry(i, x, yy, z, b.stone(i).block());
		}
		if (along == null || !(bent ? d <= TrackBuilder.CORE : edge && crossing.pierAt(a, TOWER)))
			return;
		BlockState tie = LineMaterials.girder(bent ? TrackBuilder.across(along) : along, false);
		for (int yy = y - 2 - TOWER_TIE; yy > foot; yy -= TOWER_TIE)
			if (b.out.get(x, yy, z).isAir())
				b.carryConnected(i, x, yy, z, tie);
	}

	/** What carries the deck of a truss: a beam under each edge, a floor beam at every post, and masonry piers. */
	private void floor(int i, int x, int y, int z, Crossing crossing) {
		double d = b.dist[i];
		double a = b.arc[i];
		Direction.Axis along = b.axisAlong(i);
		if (d > TrackBuilder.CORE && d <= TrackBuilder.GAUGE)
			b.carryConnected(i, x, y - 2, z, along == null ? LineMaterials.IRON : beam(x, y - 2, z, along));
		else if (d <= TrackBuilder.CORE && along != null && crossing.post(a, b.slice[i]))
			b.carryConnected(i, x, y - 2, z, beam(x, y - 2, z, TrackBuilder.across(along)));
		if (d <= TrackBuilder.SIDE && crossing.pierAt(a, crossing.kind.pier))
			fill(i, x, y - 3, z, true);
	}

	/**
	 * The sides and the top of a through truss, from its first post to its last: a bottom, a middle and a top chord
	 * of girders along each side, a post every panel, and a girder across the track from every post to the one
	 * opposite, level with the top chords and above the loading gauge.
	 */
	private void truss(int i, int x, int y, int z, Crossing crossing) {
		Direction.Axis along = b.axisAlong(i);
		boolean post = crossing.post(b.arc[i], b.slice[i]);
		BlockState brace = LineMaterials.girder(TrackBuilder.across(along), false);
		if (!b.railing(i, y + CHORD)) {
			if (post)
				b.out.setConnected(x, y + CHORD, z, brace);
			return;
		}
		for (int yy = y; yy < y + CHORD; yy++)
			if (post)
				b.out.setConnected(x, yy, z, LineMaterials.girder(Direction.Axis.Y, false));
			else if (yy == y || yy == y + CHORD / 2)
				b.out.setConnected(x, yy, z, LineMaterials.girder(along, false));
		b.out.setConnected(x, y + CHORD, z, LineMaterials.girder(along, false));
	}

	/**
	 * A bridge of a path whose terrain the plan does not know, decided column by column: a masonry deck with
	 * parapets on piers with low arches between them.
	 */
	private void plain(int i, int x, int y, int z) {
		Stone m = b.stone(i);
		b.carry(i, x, y - 1, z, m.block());
		if (b.railing(i, y + 1))
			b.out.setConnected(x, y, z, m.wall());
		if (b.ground[i] == TrackBuilder.NONE)
			return;
		double t = b.spanPosition(i, PLAIN_SPAN);
		int bottom = b.ground[i] + 1;
		if (t >= 2)
			bottom = Math.max(bottom, y - 2 - (int) Math.round(RISE * (1 - Math.sin(Math.PI * (t - 2) / (PLAIN_SPAN - 2)))));
		for (int yy = y - 2; yy >= bottom; yy--)
			b.carry(i, x, yy, z, m.block());
	}
}
