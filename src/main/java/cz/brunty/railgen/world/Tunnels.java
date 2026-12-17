package cz.brunty.railgen.world;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import cz.brunty.railgen.plan.Earthworks;
import cz.brunty.railgen.runtime.RailChunkData;
import cz.brunty.railgen.world.LineMaterials.Stone;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.StairsShape;

/**
 * Builds the tunnels of a chunk, column by column: a vault lined with the masonry of the stretch, upright walls that
 * close in on stairs to a crown over the track, with a rib of its accent every few blocks and a lantern under the
 * crown at each rib, a ballast floor with a walk of slabs along each wall, a refuge niche now and then in alternate
 * walls, and a {@link Portal} at each mouth. Every column takes its part of the vault from its distance to the
 * centre line alone, so a tunnel on a diagonal or a curve has the same section as one on an axis. The lining is
 * closed all round, so the tube stays whole where it crosses a cave, and under its ribs the walls are carried down to
 * the floor of a cave below. The same lining roofs the galleries of the open line.
 */
final class Tunnels {

	/** A rib of the accent stands every this many blocks of track, from where the tunnel begins. */
	static final int RIB = 8;
	/** The deepest cave under the tube through which a rib's walls are carried down. */
	static final int PROP = 24;
	/** The row of the roof over the crown, above the bottom of the track. */
	static final int ROOF = 8;
	/**
	 * Half the width of the opening in each row above the bottom of the track: upright walls beside the cess, then
	 * the vault closing in to the crown. The gauge is kept open whatever these say.
	 */
	private static final double[] WIDTH = { Grading.CESS, Grading.CESS, Grading.CESS, Grading.CESS, Grading.CESS, 3,
		Grading.GAUGE, 2 };
	/** A refuge niche opens every this many blocks of track, on alternate sides, from {@link #NICHE_FROM} in. */
	static final int NICHE = 40;
	static final int NICHE_FROM = 20;
	/** How many blocks of track a niche is long, and how many rows it is high from the bottom of the track. */
	static final int NICHE_LENGTH = 2;
	static final int NICHE_HEIGHT = 3;
	/** Two paths meet where an end of one lies this near an end of the other: the next blocks of track. */
	private static final double JOIN = 1.5;
	/** A tangent with a part this large along x or z runs on that axis. */
	private static final double AXIS = 0.98;

	/** What a column of the tube holds in a row. */
	enum Part {
		OPEN,
		/** An upside-down stair whose foot lies against the side of the column away from the line. */
		HAUNCH,
		LINING
	}

	private final TrackBuilder b;
	/**
	 * The faces of the mouths of each tunnel near the chunk, at its start and at its end; none at an end where the
	 * tube runs on into the next path.
	 */
	private final Map<PathModel.Stretch, Portal.Face[]> faces = new IdentityHashMap<>();

	Tunnels(TrackBuilder b) {
		this.b = b;
	}

	/**
	 * How many columns a column of a tunnel lies behind the faces of its mouths: 0 in a face, negative in front of
	 * one, where the cutting runs on; {@link Integer#MAX_VALUE} where no mouth is near, and beyond the end of a path
	 * that ends in the tunnel.
	 */
	int depth(int i) {
		PathModel.Stretch stretch = b.stretch[i];
		PathModel path = b.path(i);
		Portal.Face[] known = faces.computeIfAbsent(stretch, s -> {
			Portal.Face[] both = Portal.Face.of(path.sampleAt(s.from), path.sampleBefore(s.to), s.to - s.from);
			if (s.index == 0 && joined(path, path.sample(0)))
				both[0] = null;
			if (path.stretchAt(path.length()) == s && joined(path, path.sample(path.sampleCount() - 1)))
				both[1] = null;
			return both;
		});
		return Portal.depth(known, b.arc[i] - stretch.from, stretch.to - stretch.from, b.x(i), b.z(i));
	}

	/**
	 * Whether the tube runs on at an end of a path, {@code end}, into a tunnel of another path that ends there too, so
	 * that no mouth opens there. Paths meet on an axis, where the face of the mouth lies across the end and every chunk
	 * with a column in it is near the other path as well; elsewhere the face stays.
	 */
	private boolean joined(PathModel path, double[] end) {
		if (Math.abs(end[4]) < AXIS && Math.abs(end[5]) < AXIS)
			return false;
		for (PathModel other : b.paths)
			if (other != path)
				for (double[] its : new double[][] { other.sample(0), other.sample(other.sampleCount() - 1) }) {
					double dx = its[0] - end[0];
					double dy = its[1] - end[1];
					double dz = its[2] - end[2];
					if (dx * dx + dy * dy + dz * dz <= JOIN * JOIN && other.works(its) == Earthworks.Works.TUNNEL)
						return true;
				}
		return false;
	}

	/**
	 * The part of the vault in a row above the bottom of the track ({@code row} 0 is the row of the track), for a
	 * column {@code d} from the centre line on a line whose slice is {@code slice}. A column the vault's edge runs
	 * through takes a stair where the row below it is open.
	 */
	static Part part(double d, double slice, int row) {
		if (row < 0 || row >= ROOF)
			return Part.LINING;
		if (row > 0 && row <= Grading.HEADROOM && !Grading.clears(d, slice, 0.5))
			return Part.OPEN;
		if (d < WIDTH[row])
			return Part.OPEN;
		if (d - 0.5 * slice < WIDTH[row] && part(d, slice, row - 1) == Part.OPEN)
			return Part.HAUNCH;
		return Part.LINING;
	}

	/**
	 * Whether a column of lining borders the opening, below it or on the side of the line: there the face of a portal
	 * shows its arch ring. The column next to it towards the line lies a slice's inverse nearer.
	 */
	static boolean ring(double d, double slice, int row) {
		return part(d, slice, row) == Part.LINING && row >= 0
			&& (part(d, slice, row - 1) != Part.LINING || part(d - 1 / slice, slice, row) != Part.LINING);
	}

	/** Whether a column is a niche's, in the wall right beside the opening, where a niche of the tunnel opens. */
	static boolean niche(double d, double slice) {
		return d > Grading.CESS && d - 1 / slice <= Grading.CESS;
	}

	/**
	 * Whether a column beyond the lining can border a niche's column, a block or less from it, so that it closes the
	 * niche where it lies beside one, also on a curve.
	 */
	static boolean behindNiche(double d, double slice) {
		return d > TrackBuilder.TUNNEL_WALL && d - 1 <= Grading.CESS + 1 / slice;
	}

	/**
	 * Whether a place {@code along} blocks into a tunnel {@code length} long lies in a niche on the given side, in the
	 * one slice of columns of each of its blocks of track. Niches alternate sides and keep away from the mouths.
	 */
	static boolean nicheAt(double along, double length, double slice, boolean left) {
		if (along < NICHE_FROM || along > length - NICHE_FROM)
			return false;
		double from = along - NICHE_FROM;
		long n = (long) Math.floor(from / NICHE);
		return from - n * NICHE < NICHE_LENGTH * slice && (n & 1) == 0 == left;
	}

	/**
	 * The upside-down stair of a haunch at a column {@code (outX, outZ)} from the line: its foot against the side
	 * away from the line, and on a diagonal against both sides away from it, so the vault closes in by half blocks.
	 */
	static BlockState haunch(BlockState stairs, double outX, double outZ) {
		Direction x = outX >= 0 ? Direction.EAST : Direction.WEST;
		Direction z = outZ >= 0 ? Direction.SOUTH : Direction.NORTH;
		boolean alongX = Math.abs(outX) >= Math.abs(outZ);
		Direction facing = alongX ? x : z;
		Direction side = alongX ? z : x;
		StairsShape shape = Math.min(Math.abs(outX), Math.abs(outZ)) < 0.4 * Math.max(Math.abs(outX), Math.abs(outZ))
			? StairsShape.STRAIGHT
			: side == facing.getCounterClockWise() ? StairsShape.INNER_LEFT : StairsShape.INNER_RIGHT;
		return stairs.setValue(StairBlock.FACING, facing).setValue(StairBlock.HALF, Half.TOP)
			.setValue(StairBlock.SHAPE, shape);
	}

	/** The lining of column i, the opened gauge in it, and what the face of a mouth adds. */
	void column(int i, List<Integer> gauge) {
		double d = b.dist[i];
		double slice = b.slice[i];
		PathModel.Stretch stretch = b.stretch[i];
		boolean tunnel = stretch.works == Earthworks.Works.TUNNEL;
		boolean face = tunnel && depth(i) == 0;
		double along = b.arc[i] - stretch.from;
		double length = stretch.to - stretch.from;
		boolean niche = tunnel && !face && nicheAt(along, length, slice, left(i));
		if (d > TrackBuilder.TUNNEL_WALL) {
			if (face && d <= Portal.WING)
				beside(i);
			else if (tunnel && !face && behindNiche(d, slice)
				&& (niche || nicheAt(along - 1, length, slice, left(i)) || nicheAt(along + 1, length, slice, left(i))))
				closeNiche(i);
			return;
		}
		int x = b.x(i);
		int z = b.z(i);
		int y = b.trackY[i];
		Stone m = b.stone(i);
		boolean rib = Chainage.within(along, RIB) < slice;
		double[] s = b.point[i];
		boolean open = part(d, slice, 0) == Part.OPEN;
		boolean walk = open && d >= TrackBuilder.GAUGE;
		if (open)
			b.carry(i, x, y - 1, z, !walk && ChunkWriter.isGround(b.out.get(x, y - 2, z)) ? b.ballast(i) : m.block());
		else {
			b.out.set(x, y - 1, z, lining(i, x, y - 1, z, rib));
			if (rib)
				prop(i, x, y - 2, z);
		}
		for (int yy = Math.min(y, b.gaugeFloor(i)); yy < y; yy++)
			b.out.set(x, yy, z, LineMaterials.AIR);
		int crown = y - 1;
		for (int row = 0; row <= ROOF; row++) {
			int yy = y + row;
			Part part = niche && niche(d, slice) && row < NICHE_HEIGHT ? Part.OPEN : part(d, slice, row);
			if (part != Part.OPEN && !b.clear(i, yy, yy, 0.5))
				part = Part.OPEN;
			if (part == Part.OPEN) {
				if (row == 0 && walk && b.clear(i, yy, yy, 0.5))
					b.out.set(x, yy, z, m.slab());
				else if (!b.out.get(x, yy, z).isAir())
					b.out.set(x, yy, z, LineMaterials.AIR);
				crown = yy;
			} else if (part == Part.HAUNCH)
				b.out.set(x, yy, z, haunch(m.stairs(), x + 0.5 - s[0], z + 0.5 - s[2]));
			else
				b.out.set(x, yy, z, face && ring(d, slice, row) || niche && row == NICHE_HEIGHT ? m.accent()
					: lining(i, x, yy, z, rib));
		}
		// the gauge of a higher track within reach is opened over the vault, as where a line leaves a station down a
		// ramp, and closed with the lining above
		int top = y + ROOF;
		int reach = b.gaugeTop(i);
		for (int yy = top + 1; yy <= reach || !b.clear(i, yy, yy, 0.5); yy++) {
			b.out.set(x, yy, z, LineMaterials.AIR);
			crown = yy;
		}
		if (crown >= top) {
			top = crown + 1;
			b.out.set(x, top, z, lining(i, x, top, z, rib));
		}
		if (d <= TrackBuilder.GAUGE)
			gauge.add(RailChunkData.gaugeColumn(x - b.baseX, z - b.baseZ, y, crown - y));
		if (crown == y + ROOF - 1 && d < 0.5 * slice && rib
			&& b.clear(i, crown, crown, TrackBuilder.LANTERN))
			b.out.set(x, crown, z, LineMaterials.LAMP);
		if (!face) {
			b.clearPlants(x, top, z);
			return;
		}
		int head = Math.max(y + Portal.top(d), top);
		for (int yy = top + 1; yy <= head; yy++)
			b.out.set(x, yy, z, yy == top + 1 && d < 0.5 * slice || yy == head ? m.accent() : b.masonry(i, x, yy, z));
		if (d <= TrackBuilder.SIDE)
			b.out.set(x, ++head, z, m.slab());
		b.clearPlants(x, head, z);
	}

	/** Whether a column lies left of the line, looking along it. */
	private boolean left(int i) {
		double[] s = b.point[i];
		return (b.x(i) + 0.5 - s[0]) * -s[5] + (b.z(i) + 0.5 - s[2]) * s[4] > 0;
	}

	private BlockState lining(int i, int x, int y, int z, boolean rib) {
		return rib ? b.stone(i).accent() : b.masonry(i, x, y, z);
	}

	/** The back wall of a niche, from its floor to its lintel. */
	private void closeNiche(int i) {
		int x = b.x(i);
		int z = b.z(i);
		int y = b.trackY[i];
		for (int yy = y - 1; yy <= y + NICHE_HEIGHT; yy++)
			if (b.clear(i, yy, yy, 0.5))
				b.out.set(x, yy, z, b.masonry(i, x, yy, z));
	}

	/** Carries a wall of the tube down to the floor of a cave under it, if there is one within reach. */
	private void prop(int i, int x, int from, int z) {
		int floor = from;
		while (floor > from - PROP && !ChunkWriter.isGround(b.out.get(x, floor, z)))
			floor--;
		if (floor == from - PROP)
			return;
		for (int yy = from; yy > floor; yy--)
			b.out.set(x, yy, z, b.stone(i).block());
	}

	/**
	 * A column of the face beside the tube: a pilaster from the foot of the cutting up over the headwall, or a wing
	 * wall that faces the ground it finds up to its stepped top.
	 */
	private void beside(int i) {
		int x = b.x(i);
		int z = b.z(i);
		int y = b.trackY[i];
		double d = b.dist[i];
		int head = y + Portal.top(d);
		if (!Portal.wing(d)) {
			for (int yy = y - 1; yy <= head; yy++)
				b.out.set(x, yy, z, yy == head ? b.stone(i).accent() : b.masonry(i, x, yy, z));
			b.clearPlants(x, head, z);
			return;
		}
		for (int yy = y - 1; yy <= head; yy++)
			if (LineMaterials.ground(b.out.get(x, yy, z))) {
				b.out.set(x, yy, z, b.masonry(i, x, yy, z));
				b.clearPlants(x, yy, z);
			}
	}
}
