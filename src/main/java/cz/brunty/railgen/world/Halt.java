package cz.brunty.railgen.world;

import java.util.List;

import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.plan.HubPlan;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A halt: a side platform under a canopy with seats, bins, plants and name boards, and a station house with a ticket
 * office. Halts differ in choices made independently from their hub's seed: the form of the house, the canopy, the
 * side its extras stand on, and whether it has a waiting shelter and a garden. Abandoned halts are built the same way
 * and have fallen in.
 */
final class Halt extends Builder {

	/** Salts of the halt's independent layout choices. */
	private static final int FORM = 1, CANOPY = 4, SIDE = 5, SHELTER = 6, GARDEN = 7;
	/** Furniture spots along the platform's back row, as x offsets; seats stand between the canopy posts. */
	private static final int[] SLOTS = { -19, -14, -10, 10, 14, 19 };
	/** Where the canopy's posts stand along the platform, from its middle. */
	private static final int[] POSTS = { -18, -12, 12, 18 };

	/**
	 * The station house: a cottage, a two-storey house, a chalet with its gable to the track, or a cottage with a
	 * tower.
	 */
	private enum Form {
		COTTAGE, HOUSE, CHALET, TOWER
	}

	/** The platform canopy: a roof of slabs with a timber valance, a striped fascia, or striped cloth all over. */
	private enum Canopy {
		VALANCE, FASCIA, STRIPED
	}

	Halt(ChunkWriter out, long seed, Lots lots) {
		super(out, seed, lots);
	}

	void build(Hub hub, List<HubPlan.StationSpot> stations) {
		int hx = hub.x();
		int y = hub.y();
		int hz = hub.z();
		Form form = Form.values()[choose(FORM, Form.values().length)];
		int side = choose(SIDE, 2) == 0 ? 1 : -1;

		platform(hx - 20, hx + 20, hz + 2, hz + 4, y, hz + 2);
		Collapse building = collapse;
		if (decay > 0)
			collapse = Collapse.of(seed + 1, hx - 19, hz + 3, hx + 19, hz + 5, y, y + 5, 0.5);
		canopy(hub, Canopy.values()[choose(CANOPY, Canopy.values().length)]);
		furnishPlatform(hub);
		collapse = building;

		int halfWidth = form == Form.CHALET ? 4 : 7;
		int x0 = hx - halfWidth, x1 = hx + halfWidth, z0 = hz + 5;
		int z1 = switch (form) {
		case COTTAGE, TOWER -> hz + 11;
		case HOUSE -> hz + 13;
		case CHALET -> hz + 14;
		};
		int top = form == Form.HOUSE ? y + 8 : y + 4;
		if (decay > 0)
			collapse = Collapse.of(seed, x0, z0, x1, z1, y, top, 0.6);
		house(hub, form, side, x0, x1, z0, z1, top);
		if (choose(SHELTER, 2) == 0 && form != Form.TOWER)
			shelter(side > 0 ? x1 + 2 : x0 - 8, side > 0 ? x1 + 8 : x0 - 2, z0, z0 + 4, y);
		if (choose(GARDEN, 2) == 0 && z1 + 5 <= hz + 16)
			garden(x0, x1, z1 + 2, hz + 16, y, side);
		else
			flowerBed(x0 + 1, x1 - 1, z1 + 2, y);
		overgrow(x0, x1, z0, z1, y, top);
		collapse = null;
		if (decay > 0)
			return;
		// the departure board hangs on the house front over the door, under the canopy
		BlockPos board = new BlockPos(hx + 2, y + 4, z0 - 1);
		board(board, Direction.NORTH, 6, 2, plain(hub.name()));
		displayLink(stations.getFirst(), true, board, stations.getFirst().name());
		// a house with a tower has its clock on the tower
		if (form != Form.TOWER)
			clock(hx + 4, y + 4, z0 - 1, Direction.NORTH);
	}

	/**
	 * The canopy over the platform's back two rows, a block back from the edge so it stays clear of the loading gauge,
	 * on posts that carry the name boards. Fallen, its cloth has rotted away and scraps of its roof are left on the
	 * posts that stand.
	 */
	private void canopy(Hub hub, Canopy canopy) {
		int hx = hub.x(), y = hub.y(), hz = hub.z();
		for (int x = -19; x <= 19; x++) {
			if (decay > 0 && !nearStandingPost(hx, x, y, hz))
				continue;
			int stripe = Math.floorDiv(x + 19, 2);
			for (int z = 3; z <= 5; z++) {
				boolean cloth = decay <= 0 && (canopy == Canopy.STRIPED || canopy == Canopy.FASCIA && z == 3);
				put(hx + x, y + 5, hz + z, cloth ? StationStyle.Paint.stripe(st.paint().wool(), stripe)
					: slab(st.roof().slab()));
			}
			if (canopy == Canopy.VALANCE)
				put(hx + x, y + 4, hz + 3, panel(st.wood().trapdoor(), Direction.SOUTH));
			if (st.garden().hanging() != null && Math.abs(x) >= 9 && Math.floorMod(x, 3) == 1
				&& chance(hx + x, y, hz, 72, 0.6) && supported(hx + x, y + 4, hz + 5, Direction.UP))
				put(hx + x, y + 4, hz + 5, st.garden().hanging());
		}
		for (int x : POSTS)
			for (int yy = y + 1; yy <= y + 4; yy++)
				put(hx + x, yy, hz + 4, st.walls().trim());
		for (int x : new int[] { -12, 12 })
			nameBoard(hx + x, y + 3, hz + 3, Direction.NORTH, hub.name(), null);
		if (decay <= 0)
			for (int x : new int[] { -18, 18 })
				banner(hx + x, y + 3, hz + 3, Direction.NORTH);
		for (int x : new int[] { -15, -9, 9, 15 })
			lantern(hx + x, y + 4, hz + 4);
	}

	/** Whether a canopy post within two blocks of this offset along the platform stands to its full height. */
	private boolean nearStandingPost(int hx, int x, int y, int hz) {
		for (int post : POSTS)
			if (Math.abs(x - post) <= 2 && !gone(hx + post, y + 4, hz + 4))
				return true;
		return false;
	}

	/** Seats between the canopy posts, lamps at the platform's ends, and bins, planters and barrels by turns. */
	private void furnishPlatform(Hub hub) {
		int hx = hub.x(), y = hub.y(), hz = hub.z();
		ResourceLocation goods = decay > 0 ? ABANDONED_LOOT : FREIGHT_LOOT;
		for (int x : new int[] { -17, -16, 16, 17 })
			seat(hx + x, y + 1, hz + 4);
		for (int x : new int[] { -20, 20 })
			lamp(hx + x, y + 1, hz + 3);
		for (int dx : SLOTS) {
			int x = hx + dx;
			switch ((int) (hash(x, y, hz, 71) * 4)) {
			case 0 -> bin(x, y + 1, hz + 4);
			case 1 -> planter(x, y + 1, hz + 4, dx);
			case 2 -> barrel(x, y + 1, hz + 4, goods);
			default -> pot(x, y + 1, hz + 4, dx);
			}
		}
	}

	/** The station house from {@code z0} at the canopy back to {@code z1}, its walls up to {@code top}. */
	private void house(Hub hub, Form form, int side, int x0, int x1, int z0, int z1, int top) {
		int hx = hub.x(), y = hub.y();
		int mid = (z0 + z1) / 2;
		ResourceLocation loot = decay > 0 ? ABANDONED_LOOT : STATION_LOOT;
		BlockState planks = st.wood().planks().defaultBlockState();
		if (form == Form.HOUSE)
			facade(x0, x1, y, top, z0, z1, 0, y + 4);
		else
			facade(x0, x1, y, top, z0, z1, 0);
		// the departure board covers the front's middle, so the front's windows are at its ends
		for (int x : form == Form.CHALET ? new int[] { x1 - 1 } : new int[] { x0 + 2, x1 - 3 })
			window(x, y + 2, y + 3, z0, Direction.NORTH);
		// windows four apart, so that the shutters of neighbours leave wall between them
		for (int x = x0 + 3; x <= x1 - 3; x += 4) {
			window(x, y + 2, y + 3, z1, Direction.SOUTH);
			windowBox(x, y + 2, z1 + 1, Direction.SOUTH, x);
		}
		// a tower beside the house hides that side's window
		if (form != Form.TOWER || side > 0)
			window(x0, y + 2, y + 3, mid, Direction.WEST);
		if (form != Form.TOWER || side < 0)
			window(x1, y + 2, y + 3, mid, Direction.EAST);
		int roofTop;
		switch (form) {
		case HOUSE -> {
			box(x0 + 1, x1 - 1, y + 4, y + 4, z0 + 1, z1 - 1, planks);
			for (int x = x0 + 3; x <= x1 - 3; x += 4) {
				window(x, y + 6, y + 7, z0, Direction.NORTH);
				window(x, y + 6, y + 7, z1, Direction.SOUTH);
			}
			cornice(x0, x1, z0, z1, top);
			hip(x0 - 1, x1 + 1, z0 - 1, z1 + 1, top + 1, st.roof());
			dormer(hx, top + 2, z0, Direction.SOUTH, st.roof());
			dormer(hx, top + 2, z1, Direction.NORTH, st.roof());
			roofTop = top + 1 + (z1 - z0 + 2) / 2;
			// a ladder from the ticket office up to the stationmaster's room
			for (int yy = y + 1; yy <= y + 4; yy++)
				ladder(x0 + 1, yy, z1 - 1, Direction.NORTH);
			chest(x1 - 1, y + 5, z1 - 1, Direction.NORTH, loot);
			put(x1 - 1, y + 5, z0 + 1, Blocks.CRAFTING_TABLE.defaultBlockState());
			lantern(hx - 3, y + 3, mid);
			lantern(hx + 3, y + 3, mid);
			chandelier(hx, top + 5, mid, 5);
		}
		case CHALET -> {
			// the gable faces the track: boarded in the style's wood with a window under the ridge
			gable(x0 - 1, x1 + 1, z0 - 1, z1 + 1, top + 1, st.roof(), planks);
			roofTop = top + 1 + gableRise(x0 - 1, x1 + 1, z0 - 1, z1 + 1);
			for (int z : new int[] { z0, z1 }) {
				for (int yy = top + 1; yy <= top + 3; yy++)
					put(hx, yy, z, log(st.wood().strippedLog()));
				window(hx - 1, top + 2, top + 2, z, z == z0 ? Direction.NORTH : Direction.SOUTH);
				window(hx + 1, top + 2, top + 2, z, z == z0 ? Direction.NORTH : Direction.SOUTH);
			}
			chandelier(hx, top + 4, mid, 4);
		}
		default -> {
			gable(x0 - 1, x1 + 1, z0 - 1, z1 + 1, top + 1, st.roof(), st.walls().wall());
			roofTop = top + 1 + gableRise(x0 - 1, x1 + 1, z0 - 1, z1 + 1);
			chandelier(hx, top + 4, mid, 4);
			if (form == Form.TOWER) {
				int tx = side > 0 ? x1 + 1 : x0 - 5;
				tower(tx, tx + 4, z0 + 1, z0 + 5, y, 10, true);
				door(tx + 2, y + 1, z0 + 1, Direction.SOUTH);
				clock(tx + 2, y + 4, z0, Direction.NORTH);
			}
		}
		}
		chimney(hx + side * (x1 - hx - 2), top + 1, roofTop, z1 - 1);
		door(hx, y + 1, z0, Direction.SOUTH);
		put(hx, y + 1, z0 + 1, AIR);
		if (form != Form.CHALET && decay <= 0) {
			banner(x0, y + 4, z0 - 1, Direction.NORTH);
			banner(x1, y + 4, z0 - 1, Direction.NORTH);
		}
		ticketCounter(x0 + 2, x0 + 6, z1 - 2, y, Direction.NORTH);
		chest(x1 - 1, y + 1, z1 - 1, Direction.NORTH, loot);
		seat(x1 - 1, y + 1, z0 + 1);
		seat(x1 - 2, y + 1, z0 + 1);
		pot(x0 + 1, y + 1, z0 + 1, 2);
	}

	/** An open-fronted waiting shelter facing the platform, under an awning in the station's colours. */
	private void shelter(int x0, int x1, int z0, int z1, int y) {
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++) {
				put(x, y, z, floor(x, y, z));
				boolean wall = z != z0 && (z == z1 || x == x0 || x == x1);
				boolean post = z == z0 && (x == x0 || x == x1);
				for (int yy = y + 1; yy <= y + 3; yy++)
					put(x, yy, z, post ? st.walls().trim() : wall ? st.walls().wall() : AIR);
				put(x, y + 4, z, slab(st.roof().slab()));
			}
		for (int x = x0 + 1; x < x1; x++)
			seat(x, y + 1, z1 - 1);
		lantern((x0 + x1) / 2, y + 3, (z0 + z1) / 2);
	}

	/** A garden behind the house inside a hedge, with flower beds along its back, a bench between them and a tree. */
	private void garden(int x0, int x1, int z0, int z1, int y, int side) {
		int mid = (x0 + x1) / 2;
		hedge(x0 - 1, x1 + 1, z0, z1, y);
		put(mid, y, z0, AIR);
		flowerBed(x0 + 1, mid - 2, z1 - 1, y);
		flowerBed(mid + 2, x1 - 1, z1 - 1, y);
		for (int x = mid - 1; x <= mid + 1; x++)
			seat(x, y, z1 - 1);
		tree(side > 0 ? x0 + 1 : x1 - 1, y, z0 + 1);
	}
}
