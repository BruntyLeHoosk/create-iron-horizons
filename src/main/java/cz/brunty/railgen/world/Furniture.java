package cz.brunty.railgen.world;

import java.util.List;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What stands beside the open line between stations: a lamp post every {@link #LAMPS} blocks on alternating sides,
 * a mile post opposite every second one, a signal post before each end of a path, and along some stretches at grade
 * through grass a fence in the timber of the land. Everything stands on straight track over ground, outside the
 * loading gauge, on the column's own top after the earthworks, and nothing where a building stands.
 */
final class Furniture {

	static final int LAMPS = 48;
	/** A signal post stands this far before each end of a path. */
	static final int SIGNAL = 72;
	/** No furniture this near to the ends of a path, where the station's grounds are. */
	static final int ENDS = 40;
	/** The line is fenced or not in stretches of this length, one in three of them. */
	static final int FENCED = 96;
	/** A post stands on ground no further than this above or below the formation. */
	private static final int STEP = 2;
	private static final int LAMP_HEIGHT = 3;

	private final TrackBuilder b;
	private final List<int[]> keepOut;

	Furniture(TrackBuilder b, List<int[]> keepOut) {
		this.b = b;
		this.keepOut = keepOut;
	}

	/** What stands at a place along the line, on the left of the track or on its right. */
	enum Piece { LAMP, MILE, SIGNAL }

	/**
	 * The piece that stands at arc length {@code arc} of a path {@code length} long, on the given side, in the one
	 * slice of columns of its place; null for none.
	 */
	static Piece piece(double arc, double length, double slice, boolean left) {
		if (arc < ENDS || arc > length - ENDS)
			return null;
		if (Crossing.slice(arc - SIGNAL - slice / 4, slice / 2))
			return left ? Piece.SIGNAL : null;
		if (Crossing.slice(length - SIGNAL - arc - slice / 4, slice / 2))
			return left ? null : Piece.SIGNAL;
		if (Chainage.within(arc, LAMPS) >= slice / 2)
			return null;
		long spot = (long) Math.floor(arc / LAMPS);
		if ((spot & 1) == 0 == left)
			return Piece.LAMP;
		return (spot & 1) == 0 ? Piece.MILE : null;
	}

	/** Whether the stretch of a path around an arc length is fenced. */
	static boolean fenced(double arc, int seed) {
		long h = (seed ^ (long) Math.floor(arc / FENCED)) * 0x9E3779B97F4A7C15L;
		return Long.remainderUnsigned(h ^ (h >>> 31), 3) == 0;
	}

	void build() {
		for (int lz = 0; lz < 16; lz++)
			for (int lx = 0; lx < 16; lx++)
				column(TrackBuilder.cell(lx, lz));
	}

	private void column(int i) {
		if (b.dist[i] == TrackBuilder.FAR || b.tunnel[i] || b.bridge[i] || b.wing[i] || !b.path(i).planned())
			return;
		double[] s = b.point[i];
		double slice = b.slice[i];
		double d = b.dist[i];
		// only on straight track do the columns abreast of a place line up
		if (slice > 1.02 && slice < 1.4)
			return;
		int x = b.x(i);
		int z = b.z(i);
		for (int[] box : keepOut)
			if (x >= box[0] && x <= box[2] && z >= box[1] && z <= box[3])
				return;
		PathModel path = b.path(i);
		int formation = b.trackY[i] - 1;
		boolean left = (x + 0.5 - s[0]) * -s[5] + (z + 0.5 - s[2]) * s[4] > 0;
		Piece piece = Grading.clears(d, slice, 0.5) && !Grading.clears(d, slice, 1.5)
			? piece(b.arc[i], path.length(), slice, left) : null;
		if (piece != null) {
			int foot = foot(x, z, formation, STEP, piece == Piece.MILE ? 2 : LAMP_HEIGHT + 1);
			if (foot != TrackBuilder.NONE)
				post(i, x, foot + 1, z, piece);
		} else if (d > TrackBuilder.SIDE && d <= TrackBuilder.SIDE + slice && b.arc[i] >= ENDS
			&& b.arc[i] <= path.length() - ENDS && fenced(b.arc[i], path.style())) {
			int foot = foot(x, z, formation, 1, 1);
			if (foot != TrackBuilder.NONE && turf(b.out.get(x, foot, z))) {
				b.out.setConnected(x, foot + 1, z, b.timber(i).fence());
				b.clearPlants(x, foot + 1, z);
			}
		}
	}

	/**
	 * The top of the ground of a column if it lies within {@code step} of the formation with {@code room} free rows
	 * over it, in which at most plants and snow stand; otherwise none.
	 */
	private int foot(int x, int z, int formation, int step, int room) {
		for (int yy = formation + step; yy >= formation - step; yy--) {
			BlockState state = b.out.get(x, yy, z);
			if (LineMaterials.ground(state)) {
				for (int above = yy + 1; above <= yy + room; above++)
					if (!free(b.out.get(x, above, z)))
						return TrackBuilder.NONE;
				return yy;
			}
			if (!free(state))
				return TrackBuilder.NONE;
		}
		return TrackBuilder.NONE;
	}

	private static boolean free(BlockState state) {
		return state.isAir() || state.getFluidState().isEmpty() && state.canBeReplaced() || TrackBuilder.plant(state)
			|| state.is(Blocks.SNOW);
	}

	/** Grass, or the bare soil that a felled tree leaves in it. */
	private static boolean turf(BlockState state) {
		return state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.DIRT);
	}

	private void post(int i, int x, int y, int z, Piece piece) {
		switch (piece) {
		case LAMP -> {
			for (int yy = y; yy < y + LAMP_HEIGHT; yy++)
				b.out.setConnected(x, yy, z, b.stone(i).wall());
			b.out.set(x, y + LAMP_HEIGHT, z, LineMaterials.LAMP_STANDING);
		}
		case MILE -> {
			b.out.set(x, y, z, b.stone(i).accent());
			b.out.set(x, y + 1, z, LineMaterials.MILE_CAP);
		}
		case SIGNAL -> {
			for (int yy = y; yy < y + LAMP_HEIGHT; yy++)
				b.out.setConnected(x, yy, z, LineMaterials.SIGNAL_POST);
			b.out.set(x, y + LAMP_HEIGHT, z, LineMaterials.SIGNAL);
		}
		}
	}
}
