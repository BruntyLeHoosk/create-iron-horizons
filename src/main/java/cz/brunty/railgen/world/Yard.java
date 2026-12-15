package cz.brunty.railgen.world;

import java.util.List;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;

import cz.brunty.railgen.plan.Dir;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Freight in the open: stacked shipping containers under a gantry crane, and old sidings with wrecked wagons. */
final class Yard extends Builder {

	private static final List<DyeColor> CONTAINERS = List.of(DyeColor.RED, DyeColor.BLUE, DyeColor.GREEN,
		DyeColor.ORANGE, DyeColor.CYAN, DyeColor.GRAY, DyeColor.YELLOW, DyeColor.BROWN);
	private static final List<DyeColor> WAGONS = List.of(DyeColor.RED, DyeColor.BROWN, DyeColor.GREEN, DyeColor.BLUE,
		DyeColor.CYAN, DyeColor.ORANGE, DyeColor.LIGHT_GRAY);
	/** Colours sprayed on wrecks. */
	private static final List<DyeColor> GRAFFITI = List.of(DyeColor.MAGENTA, DyeColor.LIME, DyeColor.YELLOW,
		DyeColor.LIGHT_BLUE, DyeColor.ORANGE);

	Yard(ChunkWriter out, long seed, Lots lots) {
		super(out, seed, lots);
	}

	/**
	 * Rows of containers on paving from x0 to x1 at z0 and z0 + 3, two high here and there, with a gantry crane over
	 * the first gap between them.
	 */
	void containers(int x0, int x1, int z0, int y) {
		for (int x = x0; x + 4 <= x1; x += 6)
			for (int z : new int[] { z0, z0 + 3 }) {
				container(x, y + 1, z);
				if (chance(x, y, z, 82, 0.4))
					container(x, y + 3, z);
			}
		if (x1 - x0 >= 10)
			gantry(x0 + 5, z0 - 1, z0 + 5, y, 7);
	}

	/** A shipping container five blocks long along x, two wide and two high: painted sides and darker ends. */
	private void container(int x0, int y, int z0) {
		DyeColor color = pick(x0, y, z0, 81, CONTAINERS);
		BlockState body = Materials.dyed(color, "_concrete").defaultBlockState();
		BlockState end = Materials.dyed(color, "_terracotta").defaultBlockState();
		for (int x = x0; x <= x0 + 4; x++)
			box(x, x, y, y + 1, z0, z0 + 1, x == x0 || x == x0 + 4 ? end : body);
	}

	/** A gantry crane across z0 to z1 on two girder legs, with its trolley and hook halfway. */
	private void gantry(int x, int z0, int z1, int y, int height) {
		for (int z : new int[] { z0, z1 })
			for (int yy = y + 1; yy < y + height; yy++)
				out.setConnected(x, yy, z, girder(Direction.Axis.Y));
		for (int z = z0; z <= z1; z++)
			out.setConnected(x, y + height, z, girder(Direction.Axis.Z));
		int mid = (z0 + z1) / 2;
		put(x, y + height - 1, mid, AllBlocks.ANDESITE_CASING.getDefaultState());
		for (int yy = y + height - 2; yy >= y + height - 3; yy--)
			put(x, yy, mid, Blocks.CHAIN.defaultBlockState());
	}

	/** Straight track with missing stretches on an old bed; it never joins Create's graph by itself. */
	void brokenTrack(int x0, int z0, Dir dir, int length, int y) {
		Dir across = dir.rotate(2);
		TrackShape shape = dir.dx != 0 ? TrackShape.XO : TrackShape.ZO;
		BlockState track = AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, shape)
			.setValue(TrackBlock.HAS_BE, false).setValue(BlockStateProperties.WATERLOGGED, false);
		for (int k = 0; k < length; k++) {
			int x = x0 + dir.dx * k;
			int z = z0 + dir.dz * k;
			for (int w = -1; w <= 1; w++) {
				int bx = x + across.dx * w;
				int bz = z + across.dz * w;
				foundation(bx, y - 1, bz, Blocks.COBBLESTONE.defaultBlockState(), 8);
				put(bx, y - 1, bz, w == 0 ? Blocks.GRAVEL.defaultBlockState() : Blocks.COARSE_DIRT.defaultBlockState());
				for (int yy = y; yy <= y + 3; yy++)
					out.set(bx, yy, bz, AIR);
			}
			boolean gap = hash(x >> 2, y, z >> 2, 3) < 0.3 || hash(x, y, z, 4) < 0.15;
			if (gap || !out.contains(x, y, z))
				continue;
			out.set(x, y, z, track);
			out.clearBlockEntity(new BlockPos(x, y, z));
		}
	}

	/**
	 * A wrecked wagon standing on a siding, nine blocks long and three wide: a painted body on an iron underframe
	 * under a copper roof that has fallen in at one end, sprayed with colour.
	 */
	void wagon(int x0, int z0, Dir dir, int y) {
		Dir across = dir.rotate(2);
		double saved = decay;
		Collapse savedCollapse = collapse;
		decay = Math.max(decay, 0.6);
		int xa = x0 - across.dx, za = z0 - across.dz;
		int xb = x0 + dir.dx * 8 + across.dx, zb = z0 + dir.dz * 8 + across.dz;
		collapse = Collapse.of(seed + 2, Math.min(xa, xb), Math.min(za, zb), Math.max(xa, xb), Math.max(za, zb), y + 1,
			y + 4, 0.35);
		DyeColor color = pick(x0, y, z0, 83, WAGONS);
		BlockState body = Materials.dyed(color, "_terracotta").defaultBlockState();
		BlockState roof = slab(Materials.create("copper_shingle_slab", Blocks.CUT_COPPER_SLAB));
		for (int k = 0; k <= 8; k++)
			for (int w = -1; w <= 1; w++) {
				int x = x0 + dir.dx * k + across.dx * w;
				int z = z0 + dir.dz * k + across.dz * w;
				boolean end = k == 0 || k == 8;
				boolean side = Math.abs(w) == 1;
				put(x, y + 1, z, AllBlocks.ANDESITE_CASING.getDefaultState());
				for (int yy = y + 2; yy <= y + 3; yy++) {
					BlockState state = AIR;
					if (end)
						state = AllBlocks.ANDESITE_CASING.getDefaultState();
					else if (side)
						state = chance(x, yy, z, 84, 0.15) ? Materials.dyed(pick(x, yy, z, 85, GRAFFITI),
							"_glazed_terracotta").defaultBlockState() : body;
					put(x, yy, z, state);
				}
				put(x, y + 4, z, roof);
			}
		chest(x0 + dir.dx * 6, y + 2, z0 + dir.dz * 6, direction(dir.opposite()), ABANDONED_LOOT);
		decay = saved;
		collapse = savedCollapse;
	}
}
