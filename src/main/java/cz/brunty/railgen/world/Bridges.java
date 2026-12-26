package cz.brunty.railgen.world;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.DoublePredicate;

import cz.brunty.railgen.world.LineMaterials.Dressing;
import cz.brunty.railgen.world.LineMaterials.Stone;
import cz.brunty.railgen.world.LineMaterials.Timber;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

/**
 * Builds the bridges of a chunk, column by column, as their {@link Crossing} lays them out: a slab, a timber trestle,
 * a viaduct of arches on slender or on heavy piers, a deck on girders, or a through truss. Every bridge stands on a
 * masonry abutment at each end, where its railings end in a pillar; the ground inside a bridge is built as solid
 * masonry under the same deck and railings, so the bridge is one structure from end to end.
 * <p>
 * What a column takes from the columns around it comes from what the builder measured, one column beyond the chunk
 * each way, and never from the blocks of another chunk.
 */
final class Bridges {

	/** The low arches of the bridge of a path without planned terrain rise this much. */
	private static final int RISE = 4;
	/** The base of a viaduct's pier reaches this far beyond the pier along the track, and stands this high. */
	private static final int BASE = 1;
	private static final int BASE_HEIGHT = 2;
	/** The eight columns around a column, as steps of the builder's grid. */
	private static final int[] AROUND = { -TrackBuilder.GRID - 1, -TrackBuilder.GRID, -TrackBuilder.GRID + 1, -1, 1,
		TrackBuilder.GRID - 1, TrackBuilder.GRID, TrackBuilder.GRID + 1 };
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
		if (beyond(i, crossing))
			return;
		double a = b.arc[i];
		boolean solid = crossing.solid(a);
		deck(i, x, y, z, crossing, solid);
		if (solid)
			fill(i, x, y - 3, z, null);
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
		else if (b.railing(i, y + 1) && !within(i, crossing))
			railing(i, x, y, z, crossing);
	}

	private static boolean masonry(Crossing.Kind kind) {
		return kind == Crossing.Kind.SLAB || kind == Crossing.Kind.VIADUCT || kind == Crossing.Kind.ARCHES;
	}

	/**
	 * Whether the deck of a bridge has plates for sides instead of a railing: that of a girder bridge that turns or
	 * climbs. A plate is a block and a half high and stands half a block higher on the upper half of every step of
	 * the track, so the side of the deck climbs with the track, where a railing would stand a whole step higher
	 * every few blocks.
	 */
	private static boolean plated(Crossing crossing) {
		return crossing.kind == Crossing.Kind.GIRDER && !(crossing.straight && crossing.level);
	}

	/** Whether a plate stands in column i, whose track lies at y. */
	private boolean plate(int i, int y, Crossing crossing) {
		return plated(crossing) && Grading.railing(b.dist[i], b.slice[i]) && !within(i, crossing)
			&& b.clear(i, y, y + 1, 0.5);
	}

	/** Whether the plate of column i stands on the upper half of a step of the track. */
	private boolean raised(int i) {
		return b.lift[i] >= 0.5;
	}

	/**
	 * The deck: ballast on masonry over arches and abutments, with a string course of dressed stone along its edges,
	 * planks on a trestle, plates on steel. Where the track climbs a step, the first plate of the higher edge is a
	 * whole block, which closes the step.
	 */
	private void deck(int i, int x, int y, int z, Crossing crossing, boolean solid) {
		double d = b.dist[i];
		Stone m = b.stone(i);
		if (solid || masonry(crossing.kind)) {
			b.carry(i, x, y - 2, z, m.block());
			boolean bedded = d <= TrackBuilder.GAUGE && b.out.get(x, y - 2, z) == m.block();
			b.carry(i, x, y - 1, z, bedded ? b.ballast(i) : d <= TrackBuilder.GAUGE ? m.block() : b.dressing(i).block());
		} else if (crossing.kind == Crossing.Kind.TRESTLE) {
			Timber w = timber(i);
			Direction.Axis along = b.axisAlong(i);
			b.carry(i, x, y - 1, z, d <= TrackBuilder.GAUGE || along == null ? w.planks() : w.beam(along));
		} else if (!plate(i, y, crossing) || !raised(i))
			b.carry(i, x, y - 1, z, d <= TrackBuilder.CORE || stepped(i, -1) ? LineMaterials.DECK : LineMaterials.DECK_EDGE);
	}

	/** Whether the deck of a column beside column i lies {@code rise} higher: the track climbs a step between them. */
	private boolean stepped(int i, int rise) {
		for (int step : TrackBuilder.BESIDE) {
			int j = i + step;
			if (b.bridge[j] && b.dist[j] <= Grading.deckEdge(b.slice[j]) && b.trackY[j] == b.trackY[i] + rise)
				return true;
		}
		return false;
	}

	/** Masonry from row {@code from} down to the ground, its top course of {@code cap} unless that is null. */
	private void fill(int i, int x, int from, int z, BlockState cap) {
		if (b.ground[i] == TrackBuilder.NONE)
			return;
		for (int yy = from; yy > b.ground[i]; yy--)
			b.carry(i, x, yy, z, cap != null && yy == from ? cap : b.masonry(i, x, yy, z));
	}

	/**
	 * The railing of the bridge's kind, and in its place a masonry pillar where the bridge ends and over the piers of
	 * a viaduct; lanterns stand on the pillars and on the railing over the piers of the other kinds, one on each side
	 * of the track. Where the track climbs a step the railing of the lower level is two blocks high, and the higher
	 * railing joins it.
	 */
	private void railing(int i, int x, int y, int z, Crossing crossing) {
		double slice = b.slice[i];
		boolean masonry = masonry(crossing.kind);
		boolean end = crossing.end(b.arc[i], slice);
		DoublePredicate overPier = arc -> crossing.sliceAt(arc, 0, slice, false);
		boolean lit = overPier.test(b.arc[i]) && (crossing.kind.nominal >= 16 || crossing.nearest(b.arc[i]) % 2 == 0);
		boolean whole = b.clear(i, y, y, 0.5);
		if (whole && (end ? leads(i, crossing, arc -> crossing.end(arc, slice), true)
			: masonry && leads(i, crossing, overPier, true))) {
			b.out.set(x, y, z, b.stone(i).block());
			if (end || lit)
				b.out.set(x, y + 1, z, LineMaterials.LAMP_STANDING);
			return;
		}
		if (whole && masonry && b.axisAlong(i) == null) {
			b.out.set(x, y, z, b.stone(i).block());
			return;
		}
		if (plate(i, y, crossing)) {
			b.out.set(x, y, z, LineMaterials.DECK);
			int top = raised(i) ? y + 2 : y + 1;
			boolean lamp = lit && b.clear(i, top, top, TrackBuilder.LANTERN) && leads(i, crossing, overPier, false);
			if (raised(i))
				b.out.set(x, y + 1, z, lamp ? LineMaterials.DECK : LineMaterials.DECK_SLAB);
			if (lamp)
				b.out.set(x, top, z, LineMaterials.LAMP_STANDING);
			return;
		}
		BlockState rail = masonry ? b.stone(i).wall() : crossing.kind == Crossing.Kind.TRESTLE ? timber(i).fence()
			: plated(crossing) ? LineMaterials.DECK_WALL : LineMaterials.BARS;
		b.out.setConnected(x, y, z, rail);
		if (stepped(i, 1) && b.railing(i, y + 2))
			b.out.setConnected(x, y + 1, z, rail);
		else if (lit && !masonry && b.clear(i, y + 1, y + 1, TrackBuilder.LANTERN) && leads(i, crossing, overPier, false))
			b.out.set(x, y + 1, z, LineMaterials.LAMP_STANDING);
	}

	/**
	 * Whether a whole block of a parapet stands clear of the gauge this far from the track: off the axes the parapet
	 * of a viaduct is one row of whole blocks that touch at their corners, which reads as a line, where two rows of
	 * them read as a saw.
	 */
	private static boolean block(double d, double slice) {
		return Grading.railing(d, slice) && Grading.clears(d, slice, 0.5);
	}

	/** The column a step of the builder's grid from column j, or -1 beyond what the builder measured. */
	private static int beside(int j, int step) {
		int k = j + step;
		if (k < 0 || k >= TrackBuilder.GRID * TrackBuilder.GRID)
			return -1;
		int over = k % TrackBuilder.GRID - j % TrackBuilder.GRID;
		return over < -1 || over > 1 ? -1 : k;
	}

	/**
	 * Whether the railing of column j is one row of whole blocks or of plates: that of a viaduct off the axes and
	 * that of a girder bridge with plates for sides.
	 */
	private boolean rowed(int j, Crossing crossing) {
		return Grading.railing(b.dist[j], b.slice[j])
			&& (plated(crossing) || masonry(crossing.kind) && b.axisAlong(j) == null);
	}

	/**
	 * How far from the track the column a step of the builder's grid from column j lies. Beyond what the builder
	 * measured, the distance goes on as it changes from the column on the other side of j.
	 */
	private double reach(int j, int step) {
		int k = beside(j, step);
		return k >= 0 ? b.dist[k] : 2 * b.dist[j] - b.dist[j - step];
	}

	/** The slice of the track that the column a step from column j takes, as far as the builder measured it. */
	private double sliceBeside(int j, int step) {
		int k = beside(j, step);
		return b.slice[k >= 0 ? k : j];
	}

	/**
	 * Whether a whole block can stand in column j and closes the deck there: a column beside it is of the deck and
	 * too near the track for a whole block of its own. Every column is judged by its own slice of the track, so two
	 * columns never leave the row to one another.
	 */
	private boolean foremost(int j) {
		if (!block(b.dist[j], b.slice[j]))
			return false;
		for (int step : TrackBuilder.BESIDE) {
			double d = reach(j, step);
			double slice = sliceBeside(j, step);
			if (d <= Grading.deckEdge(slice) && !block(d, slice))
				return true;
		}
		return false;
	}

	/** Whether column i lies outside such a row: nothing of the bridge is built there. */
	private boolean beyond(int i, Crossing crossing) {
		return rowed(i, crossing) && block(b.dist[i], b.slice[i]) && !foremost(i);
	}

	/**
	 * Whether column i lies inside such a row: the deck is built there and no railing, as every column beside it is
	 * of the deck, and those a whole block can stand in carry one.
	 */
	private boolean within(int i, Crossing crossing) {
		if (!rowed(i, crossing) || block(b.dist[i], b.slice[i]))
			return false;
		for (int step : TrackBuilder.BESIDE)
			if (reach(i, step) > Grading.deckEdge(sliceBeside(i, step)))
				return false;
		return true;
	}

	/** Whether column j carries the row of the railing next to the track. */
	private boolean front(int j, Crossing crossing) {
		if (!Grading.railing(b.dist[j], b.slice[j]))
			return false;
		if (rowed(j, crossing))
			return !beyond(j, crossing) && !within(j, crossing);
		int across = Math.abs(b.point[j][4]) >= Math.abs(b.point[j][5]) ? TrackBuilder.GRID : 1;
		return !Grading.railing(Math.min(reach(j, -across), reach(j, across)), b.slice[j]);
	}

	/**
	 * Whether column i is the first along the track within the slices of the track that {@code marked} tells, among
	 * the columns of the front row of its railing, or for a {@code pillar} among those a whole block can stand in:
	 * one column on either side of the track, however the railing steps along.
	 */
	private boolean leads(int i, Crossing crossing, DoublePredicate marked, boolean pillar) {
		if (!marked.test(b.arc[i]) || !(pillar ? foremost(i) : front(i, crossing)))
			return false;
		for (int step : AROUND) {
			int j = beside(i, step);
			if (j >= 0 && b.stretch[j] == b.stretch[i] && b.arc[j] < b.arc[i] && marked.test(b.arc[j])
				&& (pillar ? foremost(j) : front(j, crossing)))
				return false;
		}
		return true;
	}

	/**
	 * A viaduct: piers down to the ground and arches between them, each as high as the ground or the water under it
	 * leaves room for. Each arch is laid out from the lowest track of its span, so it is whole where the track climbs
	 * over it. Its ring is of dressed stone, as thick seen from the side where it comes down steeply as where it lies
	 * flat, and along an axis a stair under the ring rounds every step it takes down to a pier. A pier carries a
	 * course of dressed stone where the arches spring from it and stands on a base that reaches a block beyond it.
	 */
	private void arches(int i, int x, int y, int z, Crossing crossing) {
		if (b.ground[i] == TrackBuilder.NONE)
			return;
		double a = b.arc[i];
		Dressing dressing = b.dressing(i);
		if (crossing.pierAt(a, crossing.kind.pier)) {
			int pier = crossing.nearest(a);
			int impost = Math.min(springing(i, crossing, pier - 1), springing(i, crossing, pier)) - 1;
			for (int yy = y - 3; yy > b.ground[i]; yy--)
				b.carry(i, x, yy, z, yy == impost ? dressing.block() : b.masonry(i, x, yy, z));
			return;
		}
		int span = crossing.spanAt(a);
		boolean onwards = a >= (crossing.pier(span) + crossing.pier(span + 1)) / 2;
		int crown = level(i, crossing, span) - Crossing.crown(crossing.kind);
		int bottom = crown - crossing.soffit(a);
		int ring = Math.max(bottom, crown - crossing.soffit(onwards ? a - 1 : a + 1) - 1);
		for (int yy = y - 2; yy >= Math.max(bottom, b.ground[i] + 1); yy--)
			b.carry(i, x, yy, z, yy <= ring ? dressing.block() : b.masonry(i, x, yy, z));
		Direction.Axis along = b.axisAlong(i);
		double beside = onwards ? a + 1 : a - 1;
		if (along != null && bottom - 1 > b.ground[i] && b.vacant(x, bottom - 1, z)
			&& !crossing.pierAt(beside, crossing.kind.pier) && crossing.soffit(beside) != crossing.soffit(a))
			b.carry(i, x, bottom - 1, z, dressing.stairs().setValue(StairBlock.FACING, towards(i, along, onwards))
				.setValue(StairBlock.HALF, Half.TOP));
		if (!crossing.pierAt(a, crossing.kind.pier + BASE))
			return;
		double pier = crossing.pier(crossing.nearest(a));
		double reach = crossing.kind.pier + BASE;
		int top = b.path(i).heights().surface(pier - reach, pier + reach) + BASE_HEIGHT - 1;
		if (top >= bottom - 1)
			return;
		for (int yy = top; yy > b.ground[i]; yy--)
			b.carry(i, x, yy, z, yy == top && along != null ? b.stone(i).stairs().setValue(StairBlock.FACING,
				towards(i, along, onwards)) : b.masonry(i, x, yy, z));
	}

	/** The way along the track from column i, onwards or back, as a direction along {@code axis}. */
	private Direction towards(int i, Direction.Axis axis, boolean onwards) {
		double heading = axis == Direction.Axis.X ? b.point[i][4] : b.point[i][5];
		return Direction.fromAxisAndDirection(axis,
			heading > 0 == onwards ? Direction.AxisDirection.POSITIVE : Direction.AxisDirection.NEGATIVE);
	}

	/** The row of the lowest stone of the arch of a span, where it springs from its piers. */
	private int springing(int i, Crossing crossing, int span) {
		return level(i, crossing, span) - Crossing.crown(crossing.kind) - crossing.rise(span);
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
				if (b.vacant(x, yy, z))
					b.carryConnected(i, x, yy, z, w.fence());
	}

	/** The timber of column i; over lava the masonry takes its place, which does not burn. */
	private Timber timber(int i) {
		return b.lava[i] ? LineMaterials.fireproof(b.stone(i)) : b.timber(i);
	}

	/**
	 * A girder along {@code axis} under the deck, which holds the water it lies in: water too where a mod has a water
	 * of its own there that passes for it, as TerraFirmaCraft has in its rivers and seas.
	 */
	private BlockState beam(int x, int y, int z, Direction.Axis axis) {
		FluidState fluid = b.out.get(x, y, z).getFluidState();
		return LineMaterials.girder(axis, fluid.isSource() && fluid.getType().isSame(Fluids.WATER));
	}

	/**
	 * A beam under an edge of the deck. Where the track climbs a step, the beam of the lower level runs on under the
	 * first block of the higher one, so the two are joined.
	 */
	private void edgeBeam(int i, int x, int y, int z, Direction.Axis along) {
		for (int yy = y - 2; yy >= (stepped(i, -1) ? y - 3 : y - 2); yy--)
			b.carryConnected(i, x, yy, z, along == null ? LineMaterials.IRON : beam(x, yy, z, along));
	}

	/**
	 * A masonry pier under the beams of a deck: its cap of dressed stone lies a block below them, and a bearing
	 * stands on it under each beam.
	 */
	private void bearingPier(int i, int x, int y, int z) {
		double d = b.dist[i];
		if (d > TrackBuilder.SIDE)
			return;
		if (d > TrackBuilder.CORE && d <= TrackBuilder.GAUGE)
			b.carry(i, x, y - 3, z, LineMaterials.IRON);
		fill(i, x, y - 4, z, b.dressing(i).block());
	}

	/**
	 * A deck on Create girders: a beam under each edge, and at every pier of a straight bridge a tower of two bents,
	 * each a pair of girder legs on a masonry foot under a cross beam, tied to each other every few blocks of
	 * height, at the same levels in both bents whatever the track climbs between them. Girders lie along x or z
	 * only, so a bridge that turns stands on masonry piers instead.
	 */
	private void girders(int i, int x, int y, int z, Crossing crossing) {
		double d = b.dist[i];
		double a = b.arc[i];
		Direction.Axis along = b.axisAlong(i);
		boolean edge = d > TrackBuilder.CORE && d <= TrackBuilder.GAUGE;
		if (edge)
			edgeBeam(i, x, y, z, along);
		if (!crossing.straight) {
			if (crossing.pierAt(a, PIER))
				bearingPier(i, x, y, z);
			return;
		}
		boolean bent = crossing.sliceAt(a, -TOWER, b.slice[i], false) || crossing.sliceAt(a, TOWER, b.slice[i], false);
		if (bent && d <= TrackBuilder.CORE)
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
		double pier = crossing.pier(crossing.nearest(a));
		for (int yy = b.path(i).heights().lowest(pier - TOWER, pier + TOWER) - 2 - TOWER_TIE; yy > foot; yy -= TOWER_TIE)
			if (b.vacant(x, yy, z))
				b.carryConnected(i, x, yy, z, tie);
	}

	/** What carries the deck of a truss: a beam under each edge, a floor beam at every post, and masonry piers. */
	private void floor(int i, int x, int y, int z, Crossing crossing) {
		double d = b.dist[i];
		double a = b.arc[i];
		Direction.Axis along = b.axisAlong(i);
		if (d > TrackBuilder.CORE && d <= TrackBuilder.GAUGE)
			edgeBeam(i, x, y, z, along);
		else if (d <= TrackBuilder.CORE && along != null && crossing.post(a, b.slice[i]))
			b.carryConnected(i, x, y - 2, z, beam(x, y - 2, z, TrackBuilder.across(along)));
		if (crossing.pierAt(a, crossing.kind.pier))
			bearingPier(i, x, y, z);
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
