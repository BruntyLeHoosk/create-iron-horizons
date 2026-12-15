package cz.brunty.railgen.world;

import cz.brunty.railgen.plan.Dir;
import cz.brunty.railgen.plan.Route;
import cz.brunty.railgen.world.StationStyle.Roof;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.GrindstoneBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.RedstoneWallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * The small buildings along the routes, in the style of the biome they stand in: lineman's huts, signal cabins and
 * tool sheds on the planner's hut sites, ruins of houses and warehouses, and derelict sidings with wrecked wagons.
 */
final class Trackside extends Builder {

	/** Salts of the choices for a building along a route. */
	private static final int KIND = 21, ROOF = 22, CORNER = 23;
	/** How far from the centre of a hut site the eaves of its building reach, a block out of the walls. */
	private static final int EAVES = Route.Hut.HALF + 1;
	/** How far in front of a signal cabin's centre its signal post stands, a block out of the front wall. */
	private static final int SIGNAL = Route.Hut.HALF + 1;
	/**
	 * The furthest from the centre of a hut site its building places a block, in any direction: the lamp on the front
	 * of a signal cabin's post; everything else stays under the eaves.
	 */
	static final int REACH = Math.max(EAVES, SIGNAL + 1);

	/** What stands on a hut site, from its position. */
	private enum Kind {
		HUT, CABIN, SHED
	}

	private final Yard yard;

	Trackside(ChunkWriter out, long seed, Lots lots) {
		super(out, seed, lots);
		yard = new Yard(out, seed, lots);
	}

	/**
	 * A building's own axes: u across its front, v towards its front, which looks at the track, both from its centre.
	 */
	private record Frame(int x, int z, Dir front) {

		int x(int u, int v) {
			Dir side = front.rotate(2);
			return x + u * side.dx + v * front.dx;
		}

		int z(int u, int v) {
			Dir side = front.rotate(2);
			return z + u * side.dz + v * front.dz;
		}

		Direction facing() {
			return direction(front);
		}

		Direction across() {
			return direction(front.rotate(2));
		}
	}

	void hut(Route.Hut hut) {
		Frame f = new Frame(hut.x(), hut.z(), hut.facing());
		int y = hut.y();
		Kind kind = Kind.values()[(int) (hash(hut.x(), y, hut.z(), KIND) * Kind.values().length)];
		for (int u = -2; u <= 2; u++)
			for (int v = -2; v <= 2; v++) {
				int x = f.x(u, v), z = f.z(u, v);
				foundation(x, y - 1, z, st.walls().base(), 12);
				put(x, y - 1, z, st.wood().planks().defaultBlockState());
				box(x, x, y, y + 10, z, z, AIR);
			}
		switch (kind) {
		case HUT -> linemansHut(f, y);
		case CABIN -> cabin(f, y);
		case SHED -> shed(f, y);
		}
		lots.snow(hut.x() - EAVES, hut.z() - EAVES, hut.x() + EAVES, hut.z() + EAVES);
	}

	/** Walls of the 5 by 5 footprint from y to {@code top}: a plinth course, corner posts, a door towards the track. */
	private void walls(Frame f, int y, int top, BlockState wall) {
		for (int u = -2; u <= 2; u++)
			for (int v = -2; v <= 2; v++)
				if (Math.abs(u) == 2 || Math.abs(v) == 2)
					for (int yy = y; yy <= top; yy++)
						put(f.x(u, v), yy, f.z(u, v), Math.abs(u) == 2 && Math.abs(v) == 2 ? st.walls().trim()
							: yy == y ? st.walls().base() : wall);
		door(f.x(0, 2), y, f.z(0, 2), f.facing().getOpposite());
	}

	/** A pitched roof over the footprint with eaves a block out, from {@code y}; returns its ridge's height. */
	private int roof(Frame f, int y, BlockState gableFill) {
		int x0 = f.x - EAVES, x1 = f.x + EAVES, z0 = f.z - EAVES, z1 = f.z + EAVES;
		gable(x0, x1, z0, z1, y, st.roof(), gableFill);
		return y + gableRise(x0, x1, z0, z1);
	}

	/** A lineman's hut: one room with a stove, a window on the line, a pitched roof and a smoking chimney. */
	private void linemansHut(Frame f, int y) {
		walls(f, y, y + 2, st.walls().wall());
		window(f.x(-1, 2), y + 1, y + 1, f.z(-1, 2), f.facing());
		windowBox(f.x(-1, 3), y + 1, f.z(-1, 3), f.facing(), f.x);
		window(f.x(-2, 0), y + 1, y + 1, f.z(-2, 0), f.across().getOpposite());
		window(f.x(2, 0), y + 1, y + 1, f.z(2, 0), f.across());
		int ridge = roof(f, y + 3, st.walls().wall());
		put(f.x(-1, -1), y, f.z(-1, -1), Blocks.FURNACE.defaultBlockState().setValue(
			BlockStateProperties.HORIZONTAL_FACING, f.facing()));
		chimney(f.x(-1, -1), y + 1, ridge, f.z(-1, -1));
		chest(f.x(0, -1), y, f.z(0, -1), f.facing(), HUT_LOOT);
		put(f.x(1, -1), y, f.z(1, -1), Blocks.CRAFTING_TABLE.defaultBlockState());
		chandelier(f.x(0, 0), ridge - 1, f.z(0, 0), 2);
		int bx = f.x(1, 3), bz = f.z(1, 3);
		if (isFree(bx, y, bz) && ChunkWriter.isGround(out.get(bx, y - 1, bz)))
			put(bx, y, bz, Blocks.WATER_CAULDRON.defaultBlockState().setValue(BlockStateProperties.LEVEL_CAULDRON, 3));
	}

	/**
	 * A signal cabin: a masonry ground storey and a timber cab with windows on the line, levers and a ladder, and a
	 * signal post at its corner towards the track.
	 */
	private void cabin(Frame f, int y) {
		walls(f, y, y + 2, st.walls().base());
		BlockState planks = st.wood().planks().defaultBlockState();
		for (int u = -2; u <= 2; u++)
			for (int v = -2; v <= 2; v++) {
				boolean edge = Math.abs(u) == 2 || Math.abs(v) == 2;
				boolean corner = Math.abs(u) == 2 && Math.abs(v) == 2;
				put(f.x(u, v), y + 3, f.z(u, v), edge ? st.walls().accent() : planks);
				for (int yy = y + 4; yy <= y + 6; yy++)
					put(f.x(u, v), yy, f.z(u, v), corner ? log(st.wood().strippedLog()) : edge ? planks : AIR);
			}
		for (int u = -1; u <= 1; u++)
			for (int yy = y + 4; yy <= y + 5; yy++)
				put(f.x(u, 2), yy, f.z(u, 2), st.walls().window());
		for (int v = -1; v <= 1; v++) {
			put(f.x(-2, v), y + 5, f.z(-2, v), st.walls().window());
			put(f.x(2, v), y + 5, f.z(2, v), st.walls().window());
		}
		int ridge = roof(f, y + 7, planks);
		for (int yy = y; yy <= y + 3; yy++)
			ladder(f.x(-1, -1), yy, f.z(-1, -1), f.facing());
		for (int u = -1; u <= 1; u++)
			put(f.x(u, 1), y + 4, f.z(u, 1), Blocks.LEVER.defaultBlockState()
				.setValue(LeverBlock.FACE, AttachFace.FLOOR).setValue(LeverBlock.FACING, f.facing()));
		chest(f.x(1, -1), y + 4, f.z(1, -1), f.facing(), HUT_LOOT);
		chandelier(f.x(0, 0), ridge - 1, f.z(0, 0), 2);
		lantern(f.x(1, 0), y + 2, f.z(1, 0));
		// the signal post at the corner towards the track, its lamp lit towards the line
		int u = hash(f.x, y, f.z, CORNER) < 0.5 ? -2 : 2;
		for (int yy = y; yy <= y + 4; yy++)
			put(f.x(u, SIGNAL), yy, f.z(u, SIGNAL), st.wood().fence().defaultBlockState());
		put(f.x(u, SIGNAL), y + 5, f.z(u, SIGNAL), st.paint().concrete());
		put(f.x(u, SIGNAL + 1), y + 5, f.z(u, SIGNAL + 1), Blocks.REDSTONE_WALL_TORCH.defaultBlockState().setValue(
			RedstoneWallTorchBlock.FACING, f.facing()));
	}

	/** A tool shed open to the line under a lean-to roof, with a grindstone, an anvil and stores. */
	private void shed(Frame f, int y) {
		BlockState planks = st.wood().planks().defaultBlockState();
		for (int u = -2; u <= 2; u++)
			for (int v = -2; v <= 2; v++) {
				boolean back = v == -2, side = Math.abs(u) == 2;
				boolean post = side && (v == 2 || v == -2);
				for (int yy = y; yy <= y + 2; yy++)
					put(f.x(u, v), yy, f.z(u, v), post ? log(st.wood().strippedLog()) : back || side ? planks : AIR);
			}
		Direction ascent = f.facing().getOpposite();
		for (int u = -EAVES; u <= EAVES; u++)
			for (int v = -EAVES; v <= EAVES; v++)
				put(f.x(u, v), v < 0 ? y + 4 : y + 3, f.z(u, v), v != 0 ? slab(st.roof().slab()) : u == 0 ? overLantern(
					st.roof(), ascent) : tile(st.roof(), ascent));
		for (int u = -2; u <= 2; u++)
			put(f.x(u, -2), y + 3, f.z(u, -2), planks);
		put(f.x(-1, -1), y, f.z(-1, -1), Blocks.GRINDSTONE.defaultBlockState().setValue(GrindstoneBlock.FACE,
			AttachFace.FLOOR).setValue(GrindstoneBlock.FACING, f.across()));
		put(f.x(1, -1), y, f.z(1, -1), Blocks.ANVIL.defaultBlockState().setValue(AnvilBlock.FACING, f.across()));
		barrel(f.x(-1, 1), y, f.z(-1, 1), HUT_LOOT);
		put(f.x(1, 1), y, f.z(1, 1), Blocks.HAY_BLOCK.defaultBlockState());
		for (int yy = y; yy <= y + 1; yy++)
			put(f.x(0, -1), yy, f.z(0, -1), log(st.wood().log(), f.across().getAxis()));
		lantern(f.x(0, 0), y + 2, f.z(0, 0));
	}

	/**
	 * The roof over the middle of a tool shed, where its lantern hangs: the roof's tile, or a whole block of the roof
	 * where the tile's underside gives the lantern no hold, as stairs laid upside down for snow do.
	 */
	static BlockState overLantern(Roof roof, Direction ascent) {
		BlockState tile = tile(roof, ascent);
		return holdsLantern(tile) ? tile : roof.block();
	}

	/**
	 * A ruined house or warehouse: walls of the place's style fallen in from one corner, a roof that held on some and
	 * bare beams on the rest, a lone chimney stack, rubble and what grows on it.
	 */
	void ruin(Route.Ruin ruin) {
		decay = 1;
		Frame f = new Frame(ruin.x(), ruin.z(), ruin.facing());
		int a = ruin.halfAlong();
		int c = ruin.halfAcross();
		int y = ruin.y();
		int height = ruin.large() ? 5 : 3;
		int top = y + height - 1;
		int x0 = Math.min(f.x(-a, -c), f.x(a, c)), x1 = Math.max(f.x(-a, -c), f.x(a, c));
		int z0 = Math.min(f.z(-a, -c), f.z(a, c)), z1 = Math.max(f.z(-a, -c), f.z(a, c));
		collapse = Collapse.of(seed + 3, x0, z0, x1, z1, y, top + 4, 0.7);
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++) {
				foundation(x, y - 1, z, st.walls().base(), 12);
				out.set(x, y - 1, z, floor(x, y - 1, z));
				box(x, x, y, top + 8, z, z, AIR);
			}
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++)
				if (x == x0 || x == x1 || z == z0 || z == z1)
					for (int yy = y; yy <= top; yy++)
						put(x, yy, z, (x == x0 || x == x1) && (z == z0 || z == z1) ? st.walls().trim()
							: yy == y ? st.walls().base() : st.walls().wall());
		door(f.x(0, c), y, f.z(0, c), f.facing().getOpposite());
		for (int u : new int[] { -a + 2, a - 2 })
			put(f.x(u, c), y + 1, f.z(u, c), st.walls().window());
		if (hash(ruin.x(), y, ruin.z(), ROOF) < 0.3)
			gable(x0 - 1, x1 + 1, z0 - 1, z1 + 1, top + 1, st.roof(), st.walls().wall());
		else
			// beams across the short span where the roof was
			for (int u = -a + 1; u <= a - 1; u += 3)
				for (int v = -c; v <= c; v++)
					put(f.x(u, v), top + 1, f.z(u, v), log(st.wood().strippedLog(), f.facing().getAxis()));
		if (!ruin.large()) {
			int sx = f.x(-a, 0), sz = f.z(-a, 0);
			for (int yy = y; yy <= top + 3; yy++)
				put(sx, yy, sz, st.walls().base());
		}
		chest(f.x(0, -(c - 1)), y, f.z(0, -(c - 1)), f.facing(), ABANDONED_LOOT);
		if (ruin.large())
			for (int u = -a + 2; u <= a - 2; u += 2)
				barrel(f.x(u, -(c - 2)), y, f.z(u, -(c - 2)), ABANDONED_LOOT);
		else
			// a beam that came down lies across the floor
			for (int u = -1; u <= 1; u++)
				put(f.x(u, 0), y, f.z(u, 0), log(st.wood().strippedLog(), f.across().getAxis()));
		overgrow(x0, x1, z0, z1, y - 1, top);
		lots.snow(x0 - 1, z0 - 1, x1 + 1, z1 + 1);
		collapse = null;
		decay = 0;
	}

	void spur(Route.Spur spur) {
		yard.like(this);
		yard.decay = 1;
		yard.brokenTrack(spur.x(), spur.z(), spur.dir(), spur.length(), spur.y());
		if (hash(spur.x(), spur.y(), spur.z(), 7) < 0.6)
			yard.wagon(spur.x() + spur.dir().dx * (spur.length() / 2 - 4), spur.z() + spur.dir().dz * (spur.length() / 2
				- 4), spur.dir(), spur.y());
	}
}
