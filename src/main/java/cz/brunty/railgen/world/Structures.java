package cz.brunty.railgen.world;

import java.util.ArrayList;
import java.util.List;

import cz.brunty.railgen.plan.Dir;
import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.plan.HubPlan;
import cz.brunty.railgen.plan.Route;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * Buildings of the network: stations of every hub kind, and the huts, ruins and derelict sidings along the routes,
 * which {@link Trackside} builds. Each is described in world coordinates and built only where it overlaps the chunk
 * being generated; abandoned places are built the same way and have fallen in as their seed says. A hub's buildings
 * stand on a levelled lot (see {@link Lots}); halts are built by {@link Halt}, freight in the open by {@link Yard}.
 */
public final class Structures extends Builder {

	/** Lots slope into the terrain around them over this many blocks. */
	private static final int LOT_BAND = 10;
	/** Salts of a hub's independent layout choices. */
	private static final int WATER_TOWER = 2, SIGNAL_BOX_SIDE = 3;

	public static BlockPos pos(HubPlan.StationSpot spot) {
		return new BlockPos(spot.x(), spot.y(), spot.z());
	}

	/** The biome the generator puts at a block position. */
	interface Biomes {
		Holder<Biome> at(int x, int y, int z);
	}

	private final Biomes biomes;
	private final Halt halt;
	private final Yard yard;
	private final Trackside trackside;

	Structures(ChunkWriter out, long seed, Biomes biomes, List<PathModel> paths) {
		super(out, seed, new Lots(out, paths, seed));
		this.biomes = biomes;
		halt = new Halt(out, seed, lots);
		yard = new Yard(out, seed, lots);
		trackside = new Trackside(out, seed, lots);
	}

	void hub(HubPlan plan) {
		Hub hub = plan.hub();
		int hx = hub.x();
		int hz = hub.z();
		int y = hub.y();
		LotShape lot = lot(hub);
		int reach = lot.band() + 1;
		if (!out.overlaps(lot.x0() - reach, lot.z0() - reach, lot.x1() + reach, lot.z1() + reach))
			return;
		hubSeed = hubSeed(seed, hub);
		st = StationStyles.of(hub, biomes.at(hx, y, hz), hubSeed);
		lots.level(lot, st, hub.kind() == Hub.Kind.ABANDONED);
		switch (hub.kind()) {
		case HALT -> {
			halt.like(this);
			halt.build(hub, plan.stations());
			if (choose(WATER_TOWER, 2) == 0)
				waterTower(hx - 16, y, hz - 12);
		}
		case GRAND -> grand(hub, plan.stations());
		case FREIGHT -> {
			freight(hub, plan.stations());
			waterTower(hx + 22, y, hz - 12);
		}
		case MEGA -> mega(hub, plan.stations());
		case ABANDONED -> {
			decay = 1;
			halt.like(this);
			halt.build(hub, plan.stations());
			brokenYard(hub);
			warehouse(hx - 24, hx + 2, hz - 38, hz - 26, y, true);
			waterTower(hx + 28, y, hz - 16);
			decay = 0;
		}
		}
		for (HubPlan.StationSpot spot : plan.stations())
			for (HubPlan.StationSpot way : spot.bothWays())
				station(way);
		lots.snow(lot.x0() - lot.band(), lot.z0() - lot.band(), lot.x1() + lot.band(), lot.z1() + lot.band());
	}

	/** The seed of a hub's style and layout choices. */
	static long hubSeed(long seed, Hub hub) {
		return mix(seed + hub.cellX() * 0x9E3779B97F4A7C15L + hub.cellZ() * 0xC2B2AE3D27D4EB4FL);
	}

	/** The generator's own biome source, so every chunk of a hub picks the same style. */
	static Biomes biomes(ServerLevel level) {
		BiomeSource source = level.getChunkSource().getGenerator().getBiomeSource();
		Climate.Sampler sampler = level.getChunkSource().randomState().sampler();
		return (x, y, z) -> source.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z),
			sampler);
	}

	/** The levelled ground of a hub: its buildings and the station tracks with room around them. */
	private static LotShape lot(Hub hub) {
		int[] box = switch (hub.kind()) {
		case HALT -> new int[] { -34, -15, 34, 16 };
		case ABANDONED -> new int[] { -36, -40, 36, 16 };
		case GRAND -> new int[] { -36, -20, 36, 24 };
		case FREIGHT -> new int[] { -36, -18, 36, 29 };
		case MEGA -> new int[] { -68, -50, 68, 60 };
		};
		return new LotShape(hub.x() + box[0], hub.z() + box[1], hub.x() + box[2], hub.z() + box[3], hub.y(), LOT_BAND);
	}

	// ---- along the routes -------------------------------------------------------------------------------------------

	/** The style of the biome at a building along a route, for its wood and masonry. */
	private void dress(int x, int y, int z) {
		trackside.st = StationStyles.local(biomes.at(x, y, z), mix(seed ^ BlockPos.asLong(x, y, z)), x, y, z);
	}

	void hut(Route.Hut hut) {
		dress(hut.x(), hut.y(), hut.z());
		trackside.hut(hut);
	}

	void ruin(Route.Ruin ruin) {
		dress(ruin.x(), ruin.y(), ruin.z());
		trackside.ruin(ruin);
	}

	void spur(Route.Spur spur) {
		dress(spur.x(), spur.y(), spur.z());
		trackside.spur(spur);
	}

	// ---- hubs -------------------------------------------------------------------------------------------------------

	/**
	 * Three platform tracks under a vaulted, glazed hall on girder columns, furnished platforms with name boards, a
	 * concourse with ticket office, café and clock tower, and a signal box.
	 */
	private void grand(Hub hub, List<HubPlan.StationSpot> stations) {
		int hx = hub.x();
		int y = hub.y();
		int hz = hub.z();
		int s = HubPlan.TRACK_SPACING;

		int[][] platforms = { { -s - 4, -s - 2 }, { -4, -2 }, { 2, 4 }, { s + 2, s + 4 } };
		for (int[] p : platforms)
			platform(hx - 14, hx + 14, hz + p[0], hz + p[1], y, Integer.MIN_VALUE);
		int[] rows = { -s - 3, -3, 3, s + 3 };
		Shed shed = new Shed(hz - s - 5, hz + s + 5, y, 7, 3);
		trainShed(hx - 15, hx + 15, shed, rows, 6);
		furnishPlatforms(hub, y, rows, new int[] { -12, -6, 0, 6, 12 }, new int[] { -9, 3 }, stations);

		for (int x = hx - 2; x <= hx + 2; x++)
			put(x, y, hz + s + 5, pave(x, y, hz + s + 5));
		BlockPos board = concourse(hx, y, hz + s + 6, 11, 10, hub.name());
		displayLink(stations.get(stations.size() / 2).reverse(), true, board, hub.name() + " *");
		trackBoards(hub, stations, hx + 6, shed);
		signalBox(choose(SIGNAL_BOX_SIDE, 2) == 0 ? hx + 18 : hx - 23, y, hz - s - 12);
	}

	/**
	 * A great terminus: five platform tracks under a vaulted train shed of girder ribs and glass, a three-storey
	 * terminal with corner towers and a clock tower facing a square with a fountain and market stalls, and a goods
	 * depot.
	 */
	private void mega(Hub hub, List<HubPlan.StationSpot> stations) {
		int hx = hub.x();
		int y = hub.y();
		int hz = hub.z();
		int s = HubPlan.TRACK_SPACING;

		int[][] platforms = { { -2 * s - 4, -2 * s - 2 }, { -s - 4, -s - 2 }, { -4, -2 }, { 2, 4 }, { s + 2, s + 4 },
			{ 2 * s + 2, 2 * s + 4 } };
		for (int[] p : platforms)
			platform(hx - 32, hx + 32, hz + p[0], hz + p[1], y, Integer.MIN_VALUE);
		int[] rows = { -2 * s - 3, -s - 3, -3, 3, s + 3, 2 * s + 3 };
		Shed shed = new Shed(hz - 3 * s, hz + 3 * s, y, 9, 6);
		trainShed(hx - 36, hx + 36, shed, rows, 8);
		furnishPlatforms(hub, y, rows, new int[] { -24, -16, -8, 0, 8, 16, 24 }, new int[] { -28, -12, 4, 20 },
			stations);

		int z0 = hz + 3 * s + 2;
		BlockPos board = terminal(hx, y, z0, hub.name());
		displayLink(stations.get(stations.size() / 2).reverse(), true, board, hub.name() + " *");
		trackBoards(hub, stations, hx + 8, shed);
		for (int x = hx - 3; x <= hx + 3; x++)
			for (int z = hz + 2 * s + 5; z < z0; z++)
				put(x, y, z, pave(x, y, z));
		// the square starts behind the corner towers, with a paved apron between them
		int z1 = z0 + 22;
		for (int x = hx - 25; x <= hx + 25; x++)
			for (int z = z1 + 1; z <= z1 + 2; z++)
				put(x, y, z, pave(x, y, z));
		square(hx - 30, hx + 30, z1 + 3, z0 + 38, y);
		warehouse(hx - 40, hx + 24, hz - 3 * s - 30, hz - 3 * s - 8, y, false);
	}

	/**
	 * Seats, bins and plants along the middle row of each platform, and boards naming the station and its tracks on
	 * hall columns, facing along the platform. {@code furniture} are x offsets clear of the columns; {@code boards}
	 * x offsets of the columns that carry boards.
	 */
	private void furnishPlatforms(Hub hub, int y, int[] rows, int[] furniture, int[] boards,
		List<HubPlan.StationSpot> stations) {
		for (int row = 0; row < rows.length; row++) {
			int z = hub.z() + rows[row];
			for (int k = 0; k < furniture.length; k++) {
				int x = hub.x() + furniture[k];
				switch ((k + row) % 3) {
				case 0 -> {
					seat(x - 1, y + 1, z);
					seat(x + 1, y + 1, z);
				}
				case 1 -> bin(x, y + 1, z);
				default -> planter(x, y + 1, z, k + row);
				}
			}
			Component tracks = tracksAlong(hub, z, stations);
			for (int dx : boards) {
				int x = hub.x() + dx;
				nameBoard(x - 1, y + 3, z, Direction.WEST, hub.name(), tracks);
				nameBoard(x + 1, y + 3, z, Direction.EAST, hub.name(), tracks);
			}
		}
	}

	/** "Track 2" or "Tracks 1 & 2": the numbered station tracks beside the platform whose middle row is at z. */
	private static Component tracksAlong(Hub hub, int z, List<HubPlan.StationSpot> stations) {
		List<String> numbers = new ArrayList<>();
		for (HubPlan.StationSpot spot : stations) {
			int trackZ = spot.z() + spot.targetDz();
			if (Math.abs(trackZ - z) == 3 && spot.name().startsWith(hub.name()))
				numbers.add(spot.name().substring(hub.name().length()).trim());
		}
		numbers.removeIf(String::isEmpty);
		return switch (numbers.size()) {
		case 0 -> null;
		case 1 -> text("railgen.sign.track", numbers.getFirst());
		default -> text("railgen.sign.tracks", numbers.get(0), numbers.get(1));
		};
	}

	/**
	 * The station building of a grand station, its north wall at {@code z0}: a ticket hall with a café between
	 * pilasters under a hipped roof, a departure board facing the entrance from the platforms, and a clock tower; the
	 * town side has two doors under awnings. Returns the board's top left block.
	 */
	private BlockPos concourse(int hx, int y, int z0, int halfWidth, int depth, String name) {
		int x0 = hx - halfWidth, x1 = hx + halfWidth, z1 = z0 + depth;
		int mid = z0 + depth / 2;
		BlockPos board = new BlockPos(hx + 4, y + 5, z1 - 1);
		if (!out.overlaps(x0 - 3, z0 - 3, x1 + 3, z1 + 3))
			return board;
		facade(x0, x1, y, y + 6, z0, z1, 4, y + 5);
		for (int z : new int[] { z0, z1 })
			for (int x = x0 + 1; x < x1; x++)
				if (!isPier(x, hx, 4))
					for (int yy = y + 2; yy <= y + 4; yy++)
						put(x, yy, z, st.walls().window());
		for (int z = z0 + 2; z <= z1 - 2; z += 3)
			for (int x : new int[] { x0, x1 })
				for (int yy = y + 2; yy <= y + 4; yy++)
					put(x, yy, z, st.walls().window());
		cornice(x0, x1, z0, z1, y + 7);
		hip(x0, x1, z0, z1, y + 7, st.roof(), st.roof().block(), 3);
		for (int x : new int[] { x0 + 3, x1 - 3 })
			flag(x, y + 11, z0 + 3);
		box(hx - 1, hx + 1, y + 1, y + 4, z0, z0, AIR);
		nameBoard(hx, y + 6, z0 - 1, Direction.NORTH, name, null);
		sign(hx, y + 5, z0 - 1, Direction.NORTH, plain(""), text("railgen.sign.way_out"), text("railgen.sign.tickets"),
			plain(""));
		label(hx, y + 5, z0 + 1, Direction.SOUTH, text("railgen.sign.platforms"));
		banner(hx - 4, y + 5, z0 - 1, Direction.NORTH);
		banner(hx + 4, y + 5, z0 - 1, Direction.NORTH);
		tower(hx - 2, hx + 2, z1 - 4, z1, y + 7, 6, false);
		clock(hx, y + 12, z1 + 1, Direction.SOUTH);
		// the town side: a door under an awning in each half, planters beside them
		for (int x : new int[] { hx - 8, hx + 8 }) {
			box(x, x, y + 1, y + 3, z1, z1, AIR);
			door(x, y + 1, z1, Direction.NORTH);
			awning(x - 1, x + 1, y + 4, z1, Direction.SOUTH, 2);
			planter(x - 2, y + 1, z1 + 1, x);
			planter(x + 2, y + 1, z1 + 1, x + 1);
		}

		ticketCounter(x0 + 2, hx - 3, mid, y, Direction.NORTH);
		for (int x = hx + 3; x <= x1 - 2; x += 3) {
			table(x, y + 1, mid);
			chair(x - 1, y + 1, mid, Direction.EAST);
			chair(x + 1, y + 1, mid, Direction.WEST);
		}
		for (int x = x0 + 2; x <= x1 - 2; x += 2)
			if (Math.abs(x - hx) > 2)
				seat(x, y + 1, z0 + 1);
		chest(x0 + 1, y + 1, z1 - 1, Direction.NORTH, STATION_LOOT);
		chest(x1 - 1, y + 1, z1 - 1, Direction.NORTH, STATION_LOOT);
		barrel(x0 + 1, y + 1, z0 + 1, FREIGHT_LOOT);
		pot(x0 + 1, y + 1, z1 - 2, 3);
		pot(x1 - 1, y + 1, z1 - 2, 4);
		for (int x = hx - 6; x <= hx + 6; x += 6)
			chandelier(x, y + 6, mid + 2, 2);
		// the board covers the back wall opposite the entrance, so no windows behind it
		box(hx - 4, hx + 4, y + 2, y + 5, z1, z1, st.walls().wall());
		board(board, Direction.NORTH, 9, 3, plain(name));
		// under the shed's fascia, which runs along the front at y + 6
		clock(hx + 2, y + 5, z0 - 1, Direction.NORTH);
		return board;
	}

	/**
	 * Three storeys with corner towers and a central clock tower over the entrance, its north face at {@code z0}: the
	 * walls in bays between pilasters, banded at every floor, under a cornice and a hipped roof with dormers; a great
	 * departure board in the hall on the back of the clock tower. Returns the board's top left block.
	 */
	private BlockPos terminal(int hx, int y, int z0, String name) {
		int x0 = hx - 30, x1 = hx + 30, z1 = z0 + 22;
		BlockPos board = new BlockPos(hx - 4, y + 7, z0 + 7);
		if (!out.overlaps(x0 - 3, z0 - 3, x1 + 3, z1 + 3))
			return board;
		BlockState planks = st.wood().planks().defaultBlockState();
		facade(x0, x1, y, y + 14, z0, z1, 4, y + 5, y + 10);
		for (int x = x0 + 1; x < x1; x++)
			for (int z = z0 + 1; z < z1; z++) {
				if (x == x0 + 1 || x == x1 - 1 || z == z0 + 1 || z == z1 - 1)
					put(x, y, z, st.walls().trim());
				// the front of the hall is open to the roof; the upper floor starts behind it
				if (z > z0 + 6)
					put(x, y + 9, z, planks);
			}
		for (int x = x0 + 2; x <= x1 - 2; x += 4)
			for (int[] storey : new int[][] { { y + 2, y + 4 }, { y + 6, y + 9 }, { y + 11, y + 13 } })
				for (int z : new int[] { z0, z1 })
					for (int yy = storey[0]; yy <= storey[1]; yy++)
						put(x, yy, z, st.walls().window());
		box(hx - 2, hx + 2, y + 1, y + 5, z0, z0, AIR);
		box(hx - 2, hx + 2, y + 1, y + 5, z1, z1, AIR);
		cornice(x0, x1, z0, z1, y + 15);
		hip(x0, x1, z0, z1, y + 15, st.roof());
		for (int x = x0 + 10; x <= x1 - 10; x += 8)
			if (Math.abs(x - hx) > 6) {
				dormer(x, y + 16, z0 + 1, Direction.SOUTH, st.roof());
				dormer(x, y + 16, z1 - 1, Direction.NORTH, st.roof());
			}
		for (int[] corner : new int[][] { { x0 - 2, z0 - 2 }, { x1 - 4, z0 - 2 }, { x0 - 2, z1 - 4 }, { x1 - 4, z1 - 4 } })
			tower(corner[0], corner[0] + 6, corner[1], corner[1] + 6, y, 20, true);
		tower(hx - 4, hx + 4, z0 - 2, z0 + 6, y, 26, true);
		box(hx - 3, hx + 3, y + 21, y + 21, z0 - 1, z0 + 5, planks);
		put(hx, y + 22, z0 + 2, Blocks.BELL.defaultBlockState());
		put(hx + 2, y + 22, z0 + 4, Blocks.LANTERN.defaultBlockState());
		// the clock tower stands over the entrance: open its front and the passages into the hall
		box(hx - 2, hx + 2, y + 1, y + 5, z0 - 2, z0 - 2, AIR);
		for (int x : new int[] { hx - 4, hx + 4 })
			box(x, x, y + 1, y + 4, z0 + 1, z0 + 5, AIR);
		nameBoard(hx, y + 7, z0 - 3, Direction.NORTH, name, null);
		sign(hx, y + 6, z0 - 3, Direction.NORTH, plain(""), text("railgen.sign.way_out"), text("railgen.sign.tickets"),
			plain(""));
		nameBoard(hx, y + 7, z1 + 1, Direction.SOUTH, name, null);
		label(hx, y + 6, z1 - 1, Direction.NORTH, text("railgen.sign.way_out"));
		// the square side: an awning over the entrance, banners between the windows
		awning(hx - 3, hx + 3, y + 6, z1, Direction.SOUTH, 3);
		for (int x = x0 + 4; x <= x1 - 4; x += 8)
			if (Math.abs(x - hx) > 6) {
				banner(x, y + 9, z0 - 1, Direction.NORTH);
				banner(x, y + 9, z1 + 1, Direction.SOUTH);
			}
		for (int x = x0 + 8; x <= x1 - 8; x += 4)
			if (Math.abs(x - hx) > 5)
				planter(x, y + 1, z1 + 1, x);

		// the hall: waiting benches by the platforms, ticket counters, a café and newsstands, under chandeliers
		for (int x = x0 + 6; x <= x1 - 8; x += 4)
			if (x + 2 < hx - 4 || x > hx + 4) {
				seat(x, y + 1, z0 + 3);
				seat(x + 1, y + 1, z0 + 3);
				bin(x + 2, y + 1, z0 + 2);
			}
		ticketCounter(x0 + 6, hx - 7, z0 + 8, y, Direction.NORTH);
		ticketCounter(hx + 7, x1 - 6, z0 + 8, y, Direction.NORTH);
		for (int x = x0 + 8; x <= hx - 8; x += 4) {
			table(x, y + 1, z1 - 4);
			chair(x - 1, y + 1, z1 - 4, Direction.EAST);
			chair(x + 1, y + 1, z1 - 4, Direction.WEST);
		}
		kiosk(hx + 9, z1 - 6, y, true);
		kiosk(hx + 17, z1 - 6, y, false);
		for (int x = x0 + 8; x <= x1 - 8; x += 8)
			if (Math.abs(x - hx) > 3) {
				// only the two outermost bays keep a chest
				if (Math.abs(x - hx) > 16)
					chest(x, y + 1, z1 - 1, Direction.NORTH, STATION_LOOT);
				pot(x + 2, y + 1, z1 - 1, x);
			}
		for (int x = x0 + 6; x <= x1 - 6; x += 8)
			chandelier(x, y + 8, z0 + 12, 2);
		// the upper floor is lit by lanterns standing on it
		for (int x = x0 + 4; x <= x1 - 4; x += 8)
			for (int z = z0 + 9; z < z1 - 1; z += 6)
				put(x, y + 10, z, Blocks.LANTERN.defaultBlockState());
		barrel(x0 + 4, y + 1, z0 + 10, FREIGHT_LOOT);
		barrel(x1 - 4, y + 1, z0 + 10, FREIGHT_LOOT);
		board(board, Direction.SOUTH, 9, 3, plain(name));
		clock(hx, y + 8, z0 + 7, Direction.SOUTH);
		clock(hx, y + 9, z0 - 3, Direction.NORTH);
		clock(hx, y + 9, z1 + 1, Direction.SOUTH);
		return board;
	}

	/**
	 * A square paved in the style's pattern with a border and two cross axes in colour, a fountain, lamps, seats,
	 * flower beds and market stalls, and steps down to the lot around it.
	 */
	private void square(int x0, int x1, int z0, int z1, int y) {
		if (!out.overlaps(x0 - 1, z0 - 1, x1 + 1, z1 + 1))
			return;
		int cx = (x0 + x1) / 2;
		int cz = (z0 + z1) / 2;
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++)
				put(x, y, z, x == x0 || x == x1 || z == z0 || z == z1 ? st.walls().trim()
					: x == cx || z == cz ? st.floors().edge() : pave(x, y, z));
		for (int x = cx - 3; x <= cx + 3; x++)
			for (int z = cz - 3; z <= cz + 3; z++) {
				boolean rim = Math.abs(x - cx) == 3 || Math.abs(z - cz) == 3;
				put(x, y, z, rim || x == cx && z == cz ? st.walls().trim() : Blocks.WATER.defaultBlockState());
				if (rim)
					put(x, y + 1, z, slab(st.walls().step()));
			}
		for (int yy = y + 1; yy <= y + 3; yy++)
			put(cx, yy, cz, st.walls().trim());
		put(cx, y + 4, cz, st.dress().lampHead());
		for (int x = x0 + 2; x <= x1 - 2; x += 8) {
			lamp(x, y + 1, z0 + 2);
			lamp(x, y + 1, z1 - 2);
			if (Math.abs(x - cx) > 6 && x + 5 < x1) {
				seat(x + 2, y + 1, z0 + 2);
				seat(x + 3, y + 1, z0 + 2);
				flowerBed(x + 2, x + 5, z1 - 3, y);
			}
		}
		for (int dx : new int[] { -22, -14, 14, 22 })
			stall(cx + dx, y, z0 + 5, Direction.SOUTH, dx / 8 + 3);
		steps(x0 - 1, x1 + 1, z0 - 1, z1 + 1, y);
	}

	/**
	 * A roof of girder ribs and glass over platforms, shaped as {@code shed}: every fourth row of glass tinted in the
	 * station's colour and a painted fascia along both eaves. Columns stand on the platforms' middle rows, given as
	 * offsets from the middle of the shed, every {@code bay} blocks.
	 */
	private void trainShed(int x0, int x1, Shed shed, int[] columnRows, int bay) {
		if (!out.overlaps(x0, shed.z0(), x1, shed.z1()))
			return;
		BlockState glass = Materials.state("create:framed_glass", Blocks.GLASS);
		for (int z = shed.z0(); z <= shed.z1(); z++) {
			int top = shed.top(z);
			boolean edge = z == shed.z0() || z == shed.z1();
			for (int x = x0; x <= x1; x++) {
				boolean rib = (x - x0) % bay == 0 || x == x1;
				if (rib)
					out.setConnected(x, top, z, girder(Direction.Axis.Z));
				else
					put(x, top, z, edge ? st.roof().block() : Math.floorMod(z - shed.z0(), 4) == 2 ? st.paint().glass()
						: glass);
				if (edge)
					put(x, top - 1, z, st.walls().accent());
			}
		}
		// columns only between the end bays, where the platform tracks run straight
		for (int row : columnRows) {
			int z = shed.middle() + row;
			int top = shed.top(z);
			for (int x = x0 + bay; x <= x1 - bay; x += bay) {
				for (int yy = shed.y() + 1; yy < top; yy++)
					out.setConnected(x, yy, z, girder(Direction.Axis.Y));
				if (x + bay <= x1 - bay)
					lantern(x + bay / 2, top - 1, z);
			}
		}
	}

	/** A two-storey signal box with a lookout over the line, flowers under its windows. */
	private void signalBox(int x0, int y, int z0) {
		int x1 = x0 + 5, z1 = z0 + 5;
		if (!out.overlaps(x0 - 2, z0 - 2, x1 + 2, z1 + 2))
			return;
		BlockState planks = st.wood().planks().defaultBlockState();
		facade(x0, x1, y, y + 4, z0, z1, 0);
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++) {
				boolean side = x == x0 || x == x1 || z == z0 || z == z1;
				boolean corner = (x == x0 || x == x1) && (z == z0 || z == z1);
				if (!side)
					put(x, y + 4, z, planks);
				for (int yy = y + 5; yy <= y + 7; yy++)
					put(x, yy, z, corner ? log(st.wood().strippedLog()) : side ? planks : AIR);
			}
		for (int x = x0 + 1; x <= x1 - 1; x++)
			for (int yy = y + 5; yy <= y + 6; yy++) {
				put(x, yy, z0, st.walls().window());
				put(x, yy, z1, st.walls().window());
			}
		gable(x0 - 1, x1 + 1, z0 - 1, z1 + 1, y + 8, st.roof(), planks);
		for (int x = x0 + 1; x <= x1 - 1; x += 3) {
			window(x, y + 2, y + 2, z1, Direction.SOUTH);
			windowBox(x, y + 2, z1 + 1, Direction.SOUTH, x);
		}
		door(x0 + 2, y + 1, z1, Direction.NORTH);
		steps(x0 + 2, x0 + 2, z1 + 1, z1 + 1, y);
		for (int yy = y + 1; yy <= y + 4; yy++)
			ladder(x1 - 1, yy, z1 - 1, Direction.NORTH);
		chest(x0 + 1, y + 5, z0 + 1, Direction.SOUTH, STATION_LOOT);
		for (int x = x0 + 2; x <= x1 - 2; x++)
			put(x, y + 5, z0 + 1, Blocks.LEVER.defaultBlockState()
				.setValue(BlockStateProperties.ATTACH_FACE, AttachFace.FLOOR)
				.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
		lantern(x0 + 2, y + 3, z0 + 2);
		// the gable's stairs over this spot are at y + 11
		chandelier(x0 + 3, y + 10, z0 + 3, 3);
	}

	/** A water tower: a timber tank on four log legs under a spire; an abandoned one is dry and mossy inside. */
	private void waterTower(int x0, int y, int z0) {
		if (!out.overlaps(x0 - 2, z0 - 2, x0 + 6, z0 + 6))
			return;
		StationStyle.Wood wood = st.wood();
		BlockState planks = wood.planks().defaultBlockState();
		BlockState leg = log(wood.strippedLog());
		BlockState band = Blocks.IRON_BLOCK.defaultBlockState();
		for (int[] corner : new int[][] { { 0, 0 }, { 4, 0 }, { 0, 4 }, { 4, 4 } })
			for (int yy = y; yy <= y + 6; yy++)
				put(x0 + corner[0], yy, z0 + corner[1], leg);
		for (int x = x0; x <= x0 + 4; x++)
			for (int z = z0; z <= z0 + 4; z++) {
				put(x, y + 7, z, planks);
				boolean rim = x == x0 || x == x0 + 4 || z == z0 || z == z0 + 4;
				for (int yy = y + 8; yy <= y + 11; yy++)
					put(x, yy, z, rim ? (yy == y + 9 ? band : planks) : yy == y + 11 ? planks
						: decay > 0 ? AIR : Blocks.WATER.defaultBlockState());
				if (!rim && decay > 0 && chance(x, y + 8, z, 63, 0.6) && out.contains(x, y + 7, z)
					&& !out.get(x, y + 7, z).isAir())
					put(x, y + 8, z, Blocks.MOSS_CARPET.defaultBlockState());
			}
		pyramid(x0 - 1, x0 + 5, z0 - 1, z0 + 5, y + 12, st.spire());
		// up the corner leg and the tank's side
		for (int yy = y + 1; yy <= y + 11; yy++)
			ladder(x0 - 1, yy, z0, Direction.WEST);
	}

	/**
	 * A long goods shed between pilasters with loading doors under awnings, a dock, crates and barrels; ruined, it has
	 * fallen in from a corner.
	 */
	private void warehouse(int x0, int x1, int z0, int z1, int y, boolean ruined) {
		if (!out.overlaps(x0 - 2, z0 - 2, x1 + 3, z1 + 3))
			return;
		double saved = decay;
		if (ruined) {
			decay = 1;
			collapse = Collapse.of(seed + 4, x0, z0, x1, z1, y, y + 6, 0.7);
		}
		ResourceLocation goods = ruined ? ABANDONED_LOOT : FREIGHT_LOOT;
		int mx = (x0 + x1) / 2;
		facade(x0, x1, y, y + 6, z0, z1, 4);
		cornice(x0, x1, z0, z1, y + 7);
		gable(x0, x1, z0, z1, y + 7, st.roof(), st.walls().wall());
		for (int x = x0 + 2; x <= x1 - 2; x++)
			if (!isPier(x, mx, 4) && Math.floorMod(x - mx, 4) == 0)
				for (int yy = y + 3; yy <= y + 5; yy++)
					put(x, yy, z0, st.walls().window());
		for (int x = mx - 12; x <= x1 - 4; x += 8)
			if (x - 1 > x0) {
				box(x - 1, x + 1, y + 1, y + 4, z1, z1, AIR);
				awning(x - 1, x + 1, y + 5, z1, Direction.SOUTH, 2);
			}
		for (int x = x0; x <= x1; x++)
			put(x, y, z1 + 1, pave(x, y, z1 + 1));
		steps(x0, x1, z1 + 2, z1 + 2, y);
		for (int x = x0 + 2; x <= x1 - 2; x += 3) {
			barrel(x, y + 1, z0 + 1);
			put(x + 1, y + 1, z0 + 1, Blocks.HAY_BLOCK.defaultBlockState());
			if ((x - x0) % 6 == 2)
				put(x, y + 2, z0 + 1, Blocks.HAY_BLOCK.defaultBlockState());
		}
		chest(mx, y + 1, z0 + 2, Direction.SOUTH, goods);
		int roof = y + 7 + gableRise(x0, x1, z0, z1);
		for (int x = x0 + 4; x <= x1 - 4; x += 8)
			chandelier(x, roof - 1, (z0 + z1) / 2, roof - 1 - (y + 6));
		overgrow(x0, x1, z0, z1, y, y + 6);
		collapse = null;
		decay = saved;
	}

	/**
	 * A passing loop and sidings with a goods shed, a loading dock with produce, a paved yard of containers under a
	 * gantry crane, and the yard office.
	 */
	private void freight(Hub hub, List<HubPlan.StationSpot> stations) {
		int hx = hub.x();
		int y = hub.y();
		int hz = hub.z();
		int s = HubPlan.TRACK_SPACING;

		platform(hx - 14, hx + 14, hz - 5, hz - 2, y, hz - 2);
		warehouse(hx - 16, hx + 16, hz - 16, hz - 7, y, false);
		// on the goods shed between its doors, facing the platform, with the clock above it
		BlockPos board = new BlockPos(hx - 1, y + 4, hz - 6);
		board(board, Direction.SOUTH, 5, 2, plain(hub.name()));
		displayLink(stations.getFirst(), true, board, stations.getFirst().name());
		clock(hx + 1, y + 5, hz - 6, Direction.SOUTH);

		platform(hx - 26, hx - 6, hz + s + 2, hz + s + 4, y, Integer.MIN_VALUE);
		List<BlockState> produce = List.of(Blocks.HAY_BLOCK.defaultBlockState(), Blocks.PUMPKIN.defaultBlockState(),
			Blocks.MELON.defaultBlockState(), Materials.state("create:bound_cardboard_block", Blocks.BARREL),
			Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.UP));
		for (int x = -25; x <= -7; x += 3) {
			barrel(hx + x, y + 1, hz + s + 3);
			put(hx + x + 1, y + 1, hz + s + 3, pick(hx + x, y, hz, 86, produce));
		}

		int yard = hz + 3 * s + 3;
		for (int x = hx - 27; x <= hx + 2; x++)
			for (int z = yard; z <= yard + 7; z++)
				put(x, y, z, pave(x, y, z));
		this.yard.like(this);
		this.yard.containers(hx - 27, hx - 10, yard + 1, y);
		int ox0 = hx - 8, ox1 = hx - 2, oz0 = yard + 1, oz1 = yard + 6;
		facade(ox0, ox1, y, y + 4, oz0, oz1, 0);
		gable(ox0 - 1, ox1 + 1, oz0 - 1, oz1 + 1, y + 5, st.roof(), st.walls().wall());
		door(hx - 5, y + 1, oz0, Direction.SOUTH);
		nameBoard(hx - 5, y + 4, oz0 - 1, Direction.NORTH, hub.name(), null);
		window(ox0 + 1, y + 2, y + 3, oz0, Direction.NORTH);
		window(ox1 - 1, y + 2, y + 3, oz0, Direction.NORTH);
		chimney(ox1 - 1, y + 5, y + 9, oz1 - 1);
		chest(ox0 + 1, y + 1, oz1 - 1, Direction.NORTH, FREIGHT_LOOT);
		put(ox1 - 1, y + 1, oz1 - 1, Blocks.CRAFTING_TABLE.defaultBlockState());
		// the gable's stairs over this spot are at y + 8
		chandelier(hx - 5, y + 7, yard + 3, 3);
	}

	/** Sidings of the old yard, broken up, with a wrecked wagon; none of it joins the live track. */
	private void brokenYard(Hub hub) {
		int hx = hub.x();
		int y = hub.y();
		int hz = hub.z();
		yard.like(this);
		for (int z : new int[] { hz - 9, hz - 14, hz - 19 })
			yard.brokenTrack(hx - 24, z, Dir.E, 49, y);
		yard.wagon(hx - 4, hz - 14, Dir.E, y);
	}

	// ---- departure boards -------------------------------------------------------------------------------------------

	/**
	 * A small board high above each station's own platform, facing east along it, for the trains due at that track;
	 * it spans the platform, so it hangs above the loading gauge of the tracks at the platform edges, two rows high
	 * where the shed's roof leaves room and one row where it comes down low.
	 */
	private void trackBoards(Hub hub, List<HubPlan.StationSpot> stations, int x, Shed shed) {
		for (HubPlan.StationSpot spot : stations) {
			int middle = spot.z() - Integer.signum(spot.targetDz());
			int bottom = spot.y() + TrackBuilder.CLEARANCE + 1;
			int height = shed.above(middle - 1, middle + 1, bottom + 1) ? 2 : 1;
			BlockPos board = new BlockPos(x, bottom + height - 1, middle + 1);
			board(board, Direction.EAST, 3, height, text("railgen.sign.track", spot.name().substring(hub.name()
				.length()).trim()));
			displayLink(spot, true, board, spot.name());
		}
	}

	/** A stall facing north under a striped awning: a newsstand with shelves, or a café counter with barrels. */
	private void kiosk(int x, int z, int y, boolean news) {
		for (int dx = -1; dx <= 1; dx++) {
			if (dx == 0)
				put(x, y + 1, z, st.wood().planks().defaultBlockState());
			else
				for (int yy = y + 1; yy <= y + 2; yy++)
					put(x + dx, yy, z, st.wood().fence().defaultBlockState());
			for (int yy = y + 1; yy <= y + 2; yy++)
				put(x + dx, yy, z + 1, news ? Blocks.BOOKSHELF.defaultBlockState()
					: Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.NORTH));
			for (int dz = -1; dz <= 1; dz++)
				put(x + dx, y + 3, z + dz, cloth(dx));
		}
		put(x, y + 2, z, Blocks.LANTERN.defaultBlockState());
		label(x, y + 3, z - 2, Direction.NORTH, text(news ? "railgen.sign.newspapers" : "railgen.sign.cafe"));
	}
}
