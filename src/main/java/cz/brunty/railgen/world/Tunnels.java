package cz.brunty.railgen.world;

import java.util.List;

import cz.brunty.railgen.plan.Earthworks;
import cz.brunty.railgen.runtime.RailChunkData;
import cz.brunty.railgen.world.LineMaterials.Stone;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Builds the tunnels of a chunk, column by column: a vault seven blocks wide lined with the masonry of the stretch,
 * with a rib of its accent every few blocks, lanterns hanging at a steady spacing, and a {@link Portal} at each
 * mouth. The lining is closed all round, so the tube stays whole where it crosses a cave, and under its ribs the walls
 * are carried down to the floor of a cave below. The same lining roofs the galleries of the open line.
 */
final class Tunnels {

	/** A rib of the accent stands every this many blocks of track, from where the tunnel begins. */
	static final int RIB = 8;
	/** Lanterns hang at every second rib. */
	static final int LIGHT = 2 * RIB;
	/** The deepest cave under the tube through which a rib's walls are carried down. */
	static final int PROP = 24;

	private final TrackBuilder b;

	Tunnels(TrackBuilder b) {
		this.b = b;
	}

	/** The lining of column i, the opened gauge in it, and what the face of a mouth adds. */
	void column(int i, List<Integer> gauge) {
		double d = b.dist[i];
		double slice = b.slice[i];
		PathModel.Stretch stretch = b.stretch[i];
		boolean face = stretch.works == Earthworks.Works.TUNNEL && Portal.face(b.arc[i], stretch.from, stretch.to, slice);
		if (d > TrackBuilder.TUNNEL_WALL) {
			if (face && d <= Portal.WING)
				beside(i);
			return;
		}
		int x = b.x(i);
		int z = b.z(i);
		int y = b.trackY[i];
		Stone m = b.stone(i);
		double along = b.arc[i] - stretch.from;
		boolean rib = Chainage.within(along, RIB) < slice;
		int top;
		if (d > TrackBuilder.SIDE) {
			top = y + TrackBuilder.TUNNEL_CLEARANCE;
			for (int yy = y - 1; yy <= top; yy++)
				b.out.set(x, yy, z, lining(i, x, yy, z, rib));
			if (rib)
				prop(i, x, y - 2, z);
		} else {
			// opened for every track that runs through the column, not only the nearest; the vault comes a row
			// lower only where a whole block stays out of the gauge
			int crown = Math.max(Grading.clears(d, slice, 0.5) ? y + TrackBuilder.TUNNEL_CLEARANCE - 1
				: y + TrackBuilder.TUNNEL_CLEARANCE, b.gaugeTop(i));
			b.carry(i, x, y - 1, z, d <= TrackBuilder.CORE && ChunkWriter.isGround(b.out.get(x, y - 2, z))
				? b.ballast(i) : m.block());
			for (int yy = Math.min(y, b.gaugeFloor(i)); yy <= crown; yy++)
				if (!b.out.get(x, yy, z).isAir())
					b.out.set(x, yy, z, LineMaterials.AIR);
			top = crown + 1;
			b.out.set(x, top, z, face ? m.accent() : lining(i, x, top, z, rib));
			if (d <= TrackBuilder.GAUGE)
				gauge.add(RailChunkData.gaugeColumn(x - b.baseX, z - b.baseZ, y, crown - y));
			if (b.clear(i, crown, crown, TrackBuilder.LANTERN) && Chainage.within(along, LIGHT) < slice)
				b.out.set(x, crown, z, LineMaterials.LAMP);
		}
		if (!face) {
			b.clearPlants(x, top, z);
			return;
		}
		int head = y + Portal.top(d);
		for (int yy = top + 1; yy <= head; yy++)
			b.out.set(x, yy, z, yy == head && d > TrackBuilder.SIDE ? m.accent() : b.masonry(i, x, yy, z));
		if (d <= TrackBuilder.SIDE)
			b.out.set(x, ++head, z, m.slab());
		b.clearPlants(x, head, z);
	}

	private BlockState lining(int i, int x, int y, int z, boolean rib) {
		return rib ? b.stone(i).accent() : b.masonry(i, x, y, z);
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
