package cz.brunty.railgen.world;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonPrimitive;
import com.simibubi.create.AllBlockEntityTypes;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllDisplaySources;
import com.simibubi.create.api.registry.CreateBuiltInRegistries;
import com.simibubi.create.content.trains.display.FlapDisplayBlock;
import com.simibubi.create.content.trains.display.FlapDisplayLayout;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;

import net.createmod.catnip.nbt.NBTHelper;

import cz.brunty.railgen.CreateRailgen;
import cz.brunty.railgen.plan.Dir;
import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.plan.HubPlan;
import cz.brunty.railgen.plan.Route;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;

/**
 * Buildings of the network: stations of every hub kind, huts, ruins and derelict sidings along the routes. Each is
 * described in world coordinates and built only where it overlaps the chunk being generated; abandoned places are
 * built the same way and then weathered block by block from the world seed.
 */
public final class Structures {

	static final ResourceLocation STATION_LOOT = CreateRailgen.id("chests/station");
	static final ResourceLocation FREIGHT_LOOT = CreateRailgen.id("chests/freight");
	static final ResourceLocation HUT_LOOT = CreateRailgen.id("chests/lineman_hut");
	static final ResourceLocation ABANDONED_LOOT = CreateRailgen.id("chests/abandoned");

	private static final BlockState AIR = Blocks.AIR.defaultBlockState();
	private static final BlockState PLATFORM = Blocks.POLISHED_ANDESITE.defaultBlockState();
	private static final BlockState EDGE = Blocks.SMOOTH_STONE.defaultBlockState();
	private static final BlockState BRICKS = Blocks.STONE_BRICKS.defaultBlockState();

	public static BlockPos pos(HubPlan.StationSpot spot) {
		return new BlockPos(spot.x(), spot.y(), spot.z());
	}

	/** The biome the generator puts at a block position. */
	interface Biomes {
		Holder<Biome> at(int x, int y, int z);
	}

	private final ChunkWriter out;
	private final long seed;
	private final Biomes biomes;
	/** Share of blocks weathered while building something abandoned; 0 builds everything intact. */
	private double decay;
	/** Materials of the hub being built, from its biome and seed. */
	private StationStyle st = StationStyle.brick();
	/** Layout variant of the hub being built, 0 to 3. */
	private int variant;

	Structures(ChunkWriter out, long seed, Biomes biomes) {
		this.out = out;
		this.seed = seed;
		this.biomes = biomes;
	}

	void hub(HubPlan plan) {
		Hub hub = plan.hub();
		int hx = hub.x();
		int hz = hub.z();
		int y = hub.y();
		long hubSeed = mix(seed + hub.cellX() * 0x9E3779B97F4A7C15L + hub.cellZ() * 0xC2B2AE3D27D4EB4FL);
		boolean monumental = hub.kind() == Hub.Kind.GRAND || hub.kind() == Hub.Kind.MEGA;
		st = StationStyle.pick(biomes.at(hx, y, hz), hubSeed, monumental);
		variant = (int) (hubSeed >>> 40 & 3);
		if (hub.kind() != Hub.Kind.ABANDONED)
			clearLot(hx - hub.halfX() + 8, hx + hub.halfX() - 8, hz - hub.halfZ() * 3 / 5, hz + hub.halfZ() * 3 / 5, y);
		switch (hub.kind()) {
		case HALT -> {
			halt(hub, plan.stations());
			if ((variant & 1) == 0)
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
			halt(hub, plan.stations());
			brokenYard(hub);
			warehouse(hx - 24, hx + 2, hz - 38, hz - 26, y, true);
			waterTower(hx + 28, y, hz - 16);
			decay = 0;
		}
		}
		for (HubPlan.StationSpot spot : plan.stations())
			for (HubPlan.StationSpot way : spot.bothWays())
				station(way);
	}

	private void station(HubPlan.StationSpot spot) {
		BlockPos pos = pos(spot);
		out.set(pos.getX(), pos.getY(), pos.getZ(), AllBlocks.TRACK_STATION.getDefaultState()
			.setValue(BlockStateProperties.WATERLOGGED, false));
		CompoundTag tag = new CompoundTag();
		tag.putString("id", BlockEntityType.getKey(AllBlockEntityTypes.TRACK_STATION.get()).toString());
		tag.put("TargetTrack", NbtUtils.writeBlockPos(new BlockPos(0, 0, spot.targetDz())));
		tag.putBoolean("TargetDirection", !spot.reversed());
		// Create reads this when it first puts the station on the graph, so the station is born with its name
		CompoundTag migrate = new CompoundTag();
		migrate.putString("Name", spot.name());
		tag.put("Migrate", migrate);
		out.setBlockEntity(pos, tag);
	}

	// ---- hubs --------------------------------------------------------------------------------------------------

	/**
	 * A side platform under a canopy with seats, bins, plants and name boards, and a station house with a ticket
	 * office: a cottage with a pitched roof, or a two-storey house with a hipped roof and a waiting shelter.
	 */
	private void halt(Hub hub, List<HubPlan.StationSpot> stations) {
		int hx = hub.x();
		int y = hub.y();
		int hz = hub.z();
		ResourceLocation loot = decay > 0 ? ABANDONED_LOOT : STATION_LOOT;
		boolean twoStorey = variant >= 2;

		ground(hx - 21, hx + 21, hz + 2, hz + 16, y, twoStorey ? 16 : 12);
		platform(hx - 20, hx + 20, hz + 2, hz + 4, y, hz + 2);
		// the canopy starts a block back from the platform edge, clear of the loading gauge
		for (int x = -19; x <= 19; x++)
			for (int z = 3; z <= 5; z++)
				put(hx + x, y + 5, hz + z, slab(st.roofSlab()));
		for (int x : new int[] { -18, -12, 12, 18 })
			for (int yy = y + 1; yy <= y + 4; yy++)
				put(hx + x, yy, hz + 4, st.trim());
		for (int x : new int[] { -12, 12 })
			nameBoard(hx + x, y + 3, hz + 3, Direction.NORTH, hub.name(), null);
		for (int x : new int[] { -15, -9, 9, 15 })
			lantern(hx + x, y + 4, hz + 3);
		for (int x : new int[] { -17, -16, 16, 17 })
			seat(hx + x, y + 1, hz + 4);
		bin(hx - 14, y + 1, hz + 4);
		bin(hx + 14, y + 1, hz + 4);
		pot(hx - 10, y + 1, hz + 4, 0);
		pot(hx + 10, y + 1, hz + 4, 1);
		for (int x : new int[] { -20, 20 })
			lamp(hx + x, y + 1, hz + 3);
		barrel(hx - 19, y + 1, hz + 4, decay > 0 ? ABANDONED_LOOT : FREIGHT_LOOT);
		barrel(hx + 19, y + 1, hz + 4, FREIGHT_LOOT);

		int x0 = hx - 7, x1 = hx + 7, z0 = hz + 5, z1 = twoStorey ? hz + 13 : hz + 11;
		int top = twoStorey ? y + 8 : y + 4;
		int mid = (z0 + z1) / 2;
		shell(x0, x1, y, top, z0, z1, st.wall(), st.trim());
		windowsX(x0 + 2, x1 - 2, z0, y + 2, y + 3, 3, st.window());
		windowsX(x0 + 2, x1 - 2, z1, y + 2, y + 3, 3, st.window());
		if (twoStorey) {
			for (int x = x0 + 1; x < x1; x++)
				for (int z = z0 + 1; z < z1; z++)
					put(x, y + 4, z, Blocks.SPRUCE_PLANKS.defaultBlockState());
			windowsX(x0 + 2, x1 - 2, z0, y + 6, y + 7, 3, st.window());
			windowsX(x0 + 2, x1 - 2, z1, y + 6, y + 7, 3, st.window());
			hip(x0 - 1, x1 + 1, z0 - 1, z1 + 1, top + 1, st.roofStairs(), st.roofBlock());
			// a ladder from the ticket office up to the stationmaster's room
			for (int yy = y + 1; yy <= y + 4; yy++)
				put(x0 + 1, yy, z1 - 1, ladder(Direction.NORTH));
			chest(x1 - 1, y + 5, z1 - 1, Direction.NORTH, loot);
			put(x1 - 1, y + 5, z0 + 1, Blocks.CRAFTING_TABLE.defaultBlockState());
			lantern(hx - 3, y + 3, mid);
			lantern(hx + 3, y + 3, mid);
			chandelier(hx, top + 5, mid, 5);
			shelter(x1 + 2, x1 + 8, z0, z0 + 4, y);
		} else {
			gable(x0 - 1, x1 + 1, z0 - 1, z1 + 1, top + 1, st.roofStairs(), st.wall());
			chandelier(hx, top + 4, mid, 4);
		}
		for (int yy = top + 1; yy <= top + 5; yy++)
			put(x1 - 2, yy, z1 - 1, Blocks.BRICKS.defaultBlockState());
		door(hx, y + 1, z0, Direction.SOUTH);
		put(hx, y + 1, z0 + 1, AIR);
		banner(hx - 6, y + 4, z0 - 1, Direction.NORTH);
		banner(hx + 6, y + 4, z0 - 1, Direction.NORTH);
		ticketCounter(x0 + 2, x0 + 6, z1 - 2, y, Direction.NORTH);
		chest(x1 - 1, y + 1, z1 - 1, Direction.NORTH, loot);
		seat(x1 - 1, y + 1, z0 + 1);
		seat(x1 - 2, y + 1, z0 + 1);
		pot(x0 + 1, y + 1, z0 + 1, 2);
		flowerBed(x0 - 1, x1 + 1, z1 + 1, y);
		cobwebs(x0 + 1, x1 - 1, y + 1, top, z0 + 1, z1 - 1);
		if (decay > 0)
			return;
		// the departure board hangs on the house front over the door, under the canopy
		BlockPos board = new BlockPos(hx + 2, y + 4, z0 - 1);
		board(board, Direction.NORTH, 6, 2, hub.name());
		displayLink(stations.getFirst(), true, board, stations.getFirst().name());
		clock(hx + 4, y + 4, z0 - 1, Direction.NORTH);
	}

	/** An open-fronted waiting shelter facing the platform. */
	private void shelter(int x0, int x1, int z0, int z1, int y) {
		ground(x0, x1, z0, z1, y, 5);
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++) {
				put(x, y, z, st.floor());
				boolean wall = z != z0 && (z == z1 || x == x0 || x == x1);
				for (int yy = y + 1; yy <= y + 3; yy++)
					put(x, yy, z, wall ? st.wall() : AIR);
				put(x, y + 4, z, slab(st.roofSlab()));
			}
		for (int x = x0 + 1; x < x1; x++)
			seat(x, y + 1, z1 - 1);
		lantern((x0 + x1) / 2, y + 3, (z0 + z1) / 2);
	}

	/**
	 * Three platform tracks under a vaulted, glazed hall on girder columns, furnished platforms with name boards, a
	 * concourse with ticket office, café and clock tower, and a signal box.
	 */
	private void grand(Hub hub, List<HubPlan.StationSpot> stations) {
		int hx = hub.x();
		int y = hub.y();
		int hz = hub.z();
		int s = HubPlan.TRACK_SPACING;

		for (int x = -15; x <= 15; x++)
			for (int z = -s - 5; z <= s + 5; z++)
				for (int yy = y + 1; yy <= y + 10; yy++)
					out.set(hx + x, yy, hz + z, AIR);
		int[][] platforms = { { -s - 4, -s - 2 }, { -4, -2 }, { 2, 4 }, { s + 2, s + 4 } };
		for (int[] p : platforms) {
			ground(hx - 14, hx + 14, hz + p[0], hz + p[1], y, 7);
			platform(hx - 14, hx + 14, hz + p[0], hz + p[1], y, Integer.MIN_VALUE);
		}
		int[] rows = { -s - 3, -3, 3, s + 3 };
		trainShed(hx - 15, hx + 15, hz - s - 5, hz + s + 5, y, 7, 3, rows, 6);
		furnishPlatforms(hub, y, rows, new int[] { -12, -6, 0, 6, 12 }, new int[] { -9, 3 }, stations);

		for (int x = -2; x <= 2; x++)
			put(hx + x, y, hz + s + 5, PLATFORM);
		BlockPos board = concourse(hx, y, hz + s + 6, 11, 10, hub.name());
		displayLink(stations.get(stations.size() / 2), false, board, hub.name() + " *");
		trackBoards(hub, stations, hx + 6);
		if ((variant & 1) == 0)
			signalBox(hx + 18, y, hz - s - 12);
		else
			signalBox(hx - 23, y, hz - s - 12);
	}

	/**
	 * A great terminus: five platform tracks under a vaulted train shed of girder ribs and glass, a three-storey
	 * terminal with corner towers and a clock tower facing a square with a fountain, and a goods depot.
	 */
	private void mega(Hub hub, List<HubPlan.StationSpot> stations) {
		int hx = hub.x();
		int y = hub.y();
		int hz = hub.z();
		int s = HubPlan.TRACK_SPACING;

		for (int x = -36; x <= 36; x++)
			for (int z = -3 * s; z <= 3 * s; z++)
				for (int yy = y + 1; yy <= y + 16; yy++)
					out.set(hx + x, yy, hz + z, AIR);
		int[][] platforms = { { -2 * s - 4, -2 * s - 2 }, { -s - 4, -s - 2 }, { -4, -2 }, { 2, 4 }, { s + 2, s + 4 },
			{ 2 * s + 2, 2 * s + 4 } };
		for (int[] p : platforms) {
			ground(hx - 32, hx + 32, hz + p[0], hz + p[1], y, 8);
			platform(hx - 32, hx + 32, hz + p[0], hz + p[1], y, Integer.MIN_VALUE);
		}
		int[] rows = { -2 * s - 3, -s - 3, -3, 3, s + 3, 2 * s + 3 };
		trainShed(hx - 36, hx + 36, hz - 3 * s, hz + 3 * s, y, 9, 6, rows, 8);
		furnishPlatforms(hub, y, rows, new int[] { -24, -16, -8, 0, 8, 16, 24 }, new int[] { -28, -12, 4, 20 },
			stations);

		int z0 = hz + 3 * s + 2;
		for (int x = -3; x <= 3; x++)
			put(hx + x, y, z0 - 1, PLATFORM);
		BlockPos board = terminal(hx, y, z0, hub.name());
		displayLink(stations.get(stations.size() / 2), false, board, hub.name() + " *");
		trackBoards(hub, stations, hx + 8);
		ground(hx - 3, hx + 3, hz + 2 * s + 5, z0 - 1, y, 0);
		for (int x = -3; x <= 3; x++)
			for (int z = hz + 2 * s + 5; z < z0; z++)
				put(hx + x, y, z, PLATFORM);
		// the square starts behind the corner towers, with a paved apron between them
		int z1 = z0 + 22;
		ground(hx - 25, hx + 25, z1 + 1, z1 + 2, y, 3);
		for (int x = -25; x <= 25; x++)
			for (int z = z1 + 1; z <= z1 + 2; z++)
				put(hx + x, y, z, st.floor());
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
				default -> pot(x, y + 1, z, k + row);
				}
			}
			String tracks = tracksAlong(hub, z, stations);
			for (int dx : boards) {
				int x = hub.x() + dx;
				nameBoard(x - 1, y + 3, z, Direction.WEST, hub.name(), tracks);
				nameBoard(x + 1, y + 3, z, Direction.EAST, hub.name(), tracks);
			}
		}
	}

	/** "Track 2" or "Tracks 1 & 2": the numbered station tracks beside the platform whose middle row is at z. */
	private static String tracksAlong(Hub hub, int z, List<HubPlan.StationSpot> stations) {
		List<String> numbers = new ArrayList<>();
		for (HubPlan.StationSpot spot : stations) {
			int trackZ = spot.z() + spot.targetDz();
			if (Math.abs(trackZ - z) == 3 && spot.name().startsWith(hub.name()))
				numbers.add(spot.name().substring(hub.name().length()).trim());
		}
		numbers.removeIf(String::isEmpty);
		if (numbers.isEmpty())
			return null;
		return (numbers.size() == 1 ? "Track " : "Tracks ") + String.join(" & ", numbers);
	}

	/**
	 * The station building of a grand station, its north wall at {@code z0}: ticket hall, café, a departure board
	 * facing the entrance from the platforms, and a clock tower. Returns the board's top left block.
	 */
	private BlockPos concourse(int hx, int y, int z0, int halfWidth, int depth, String name) {
		int x0 = hx - halfWidth, x1 = hx + halfWidth, z1 = z0 + depth;
		int mid = z0 + depth / 2;
		shell(x0, x1, y, y + 6, z0, z1, st.wall(), st.trim());
		for (int x = x0 + 1; x < x1; x++)
			for (int z = z0 + 1; z < z1; z++)
				put(x, y, z, st.floor());
		for (int x = x0 - 1; x <= x1 + 1; x++)
			for (int z = z0 - 1; z <= z1 + 1; z++)
				put(x, y + 7, z, x == x0 - 1 || x == x1 + 1 || z == z0 - 1 || z == z1 + 1 ? st.roofBlock()
					: slab(st.roofSlab()));
		windowsX(x0 + 2, x1 - 2, z0, y + 2, y + 5, 3, st.window());
		windowsX(x0 + 2, x1 - 2, z1, y + 2, y + 5, 3, st.window());
		for (int x = -1; x <= 1; x++)
			for (int yy = y + 1; yy <= y + 4; yy++)
				put(hx + x, yy, z0, AIR);
		nameBoard(hx, y + 6, z0 - 1, Direction.NORTH, name, null);
		sign(hx, y + 5, z0 - 1, Direction.NORTH, "", "Way Out", "Tickets", "");
		sign(hx, y + 5, z0 + 1, Direction.SOUTH, "", "Platforms", "", "");
		banner(hx - 4, y + 5, z0 - 1, Direction.NORTH);
		banner(hx + 4, y + 5, z0 - 1, Direction.NORTH);
		tower(hx - 2, hx + 2, z1 - 4, z1, y + 7, 6, false);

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
		for (int x = hx - 4; x <= hx + 4; x++)
			for (int yy = y + 2; yy <= y + 5; yy++)
				put(x, yy, z1, st.wall());
		BlockPos board = new BlockPos(hx + 4, y + 5, z1 - 1);
		board(board, Direction.NORTH, 9, 3, name);
		clock(hx, y + 6, z1 - 1, Direction.NORTH);
		clock(hx + 2, y + 6, z0 - 1, Direction.NORTH);
		return board;
	}

	/**
	 * Three storeys with corner towers and a central clock tower over the entrance, its north face at {@code z0}, and
	 * a great departure board in the hall on the back of the clock tower. Returns the board's top left block.
	 */
	private BlockPos terminal(int hx, int y, int z0, String name) {
		int x0 = hx - 30, x1 = hx + 30, z1 = z0 + 22;
		ground(x0 - 1, x1 + 1, z0 - 1, z1 + 1, y, 24);
		shell(x0, x1, y, y + 14, z0, z1, st.wall(), st.trim());
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++) {
				boolean inside = x > x0 && x < x1 && z > z0 && z < z1;
				put(x, y, z, inside && (x == x0 + 1 || x == x1 - 1 || z == z0 + 1 || z == z1 - 1) ? st.trim()
					: st.floor());
				// the front of the hall is open to the roof; the upper floors start behind it
				if (inside && z > z0 + 6)
					put(x, y + 9, z, Blocks.SPRUCE_PLANKS.defaultBlockState());
			}
		for (int x = x0; x <= x1; x++) {
			put(x, y + 5, z0, st.trim());
			put(x, y + 5, z1, st.trim());
			put(x, y + 10, z0, st.trim());
			put(x, y + 10, z1, st.trim());
		}
		for (int x = x0 + 3; x <= x1 - 3; x += 4)
			for (int[] band : new int[][] { { y + 1, y + 4 }, { y + 6, y + 8 }, { y + 11, y + 13 } })
				for (int yy = band[0]; yy <= band[1]; yy++) {
					put(x, yy, z0, st.window());
					put(x, yy, z1, st.window());
				}
		for (int x = -2; x <= 2; x++)
			for (int yy = y + 1; yy <= y + 5; yy++) {
				put(hx + x, yy, z0, AIR);
				put(hx + x, yy, z1, AIR);
			}
		hip(x0 - 1, x1 + 1, z0 - 1, z1 + 1, y + 15, st.roofStairs(), st.roofBlock());
		for (int[] corner : new int[][] { { x0 - 2, z0 - 2 }, { x1 - 4, z0 - 2 }, { x0 - 2, z1 - 4 }, { x1 - 4, z1 - 4 } })
			tower(corner[0], corner[0] + 6, corner[1], corner[1] + 6, y, 20, true);
		tower(hx - 4, hx + 4, z0 - 2, z0 + 6, y, 26, true);
		for (int x = hx - 3; x <= hx + 3; x++)
			for (int z = z0 - 1; z <= z0 + 5; z++)
				put(x, y + 21, z, Blocks.SPRUCE_PLANKS.defaultBlockState());
		put(hx, y + 22, z0 + 2, Blocks.BELL.defaultBlockState());
		// the clock tower stands over the entrance: open its front and the passages into the hall
		for (int x = -2; x <= 2; x++)
			for (int yy = y + 1; yy <= y + 5; yy++)
				put(hx + x, yy, z0 - 2, AIR);
		for (int z = z0 + 1; z <= z0 + 5; z++)
			for (int yy = y + 1; yy <= y + 4; yy++) {
				put(hx - 4, yy, z, AIR);
				put(hx + 4, yy, z, AIR);
			}
		nameBoard(hx, y + 7, z0 - 3, Direction.NORTH, name, null);
		sign(hx, y + 6, z0 - 3, Direction.NORTH, "", "Way Out", "Tickets", "");
		nameBoard(hx, y + 7, z1 + 1, Direction.SOUTH, name, null);
		sign(hx, y + 6, z1 - 1, Direction.NORTH, "", "Way Out", "", "");
		// between the window columns
		for (int x = x0 + 5; x <= x1 - 7; x += 8)
			if (Math.abs(x - hx) > 6) {
				banner(x, y + 9, z0 - 1, Direction.NORTH);
				banner(x, y + 9, z1 + 1, Direction.SOUTH);
			}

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
				chest(x, y + 1, z1 - 1, Direction.NORTH, STATION_LOOT);
				pot(x + 2, y + 1, z1 - 1, x);
			}
		for (int x = x0 + 6; x <= x1 - 6; x += 8)
			chandelier(x, y + 8, z0 + 12, 2);
		barrel(x0 + 4, y + 1, z0 + 10, FREIGHT_LOOT);
		barrel(x1 - 4, y + 1, z0 + 10, FREIGHT_LOOT);
		BlockPos board = new BlockPos(hx - 4, y + 7, z0 + 7);
		board(board, Direction.SOUTH, 9, 3, name);
		clock(hx, y + 8, z0 + 7, Direction.SOUTH);
		clock(hx, y + 9, z0 - 3, Direction.NORTH);
		clock(hx, y + 9, z1 + 1, Direction.SOUTH);
		return board;
	}

	/** A paved square with a fountain, lamps, seats and flower beds. */
	private void square(int x0, int x1, int z0, int z1, int y) {
		ground(x0, x1, z0, z1, y, 6);
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++)
				put(x, y, z, (x + z & 1) == 0 ? PLATFORM : st.floor());
		int cx = (x0 + x1) / 2;
		int cz = (z0 + z1) / 2;
		for (int x = cx - 3; x <= cx + 3; x++)
			for (int z = cz - 3; z <= cz + 3; z++) {
				boolean rim = Math.abs(x - cx) == 3 || Math.abs(z - cz) == 3;
				put(x, y, z, rim ? st.trim() : Blocks.WATER.defaultBlockState());
				if (rim)
					put(x, y + 1, z, slab(Blocks.SMOOTH_STONE_SLAB));
			}
		for (int yy = y + 1; yy <= y + 3; yy++)
			put(cx, yy, cz, st.trim());
		put(cx, y + 4, cz, Blocks.LANTERN.defaultBlockState());
		for (int x = x0 + 2; x <= x1 - 2; x += 8) {
			lamp(x, y + 1, z0 + 2);
			lamp(x, y + 1, z1 - 2);
			if (Math.abs(x - cx) > 6 && x + 5 < x1) {
				seat(x + 2, y + 1, z0 + 2);
				seat(x + 3, y + 1, z0 + 2);
				flowerBed(x + 2, x + 5, z1 - 3, y);
			}
		}
	}

	/**
	 * A roof of girder ribs and glass over platforms: flat at {@code eaves} above the track at the sides, rising by
	 * {@code rise} towards the middle; columns stand on the platforms at the given offsets, every {@code bay} blocks.
	 */
	private void trainShed(int x0, int x1, int z0, int z1, int y, int eaves, int rise, int[] columnRows, int bay) {
		int hz = (z0 + z1) / 2;
		int half = Math.max(1, (z1 - z0) / 2);
		BlockState glass = Palette.state("create:framed_glass", Blocks.GLASS);
		for (int z = z0; z <= z1; z++) {
			int top = y + eaves + (int) Math.round(rise * Math.cos(Math.PI / 2 * (z - hz) / half));
			for (int x = x0; x <= x1; x++) {
				boolean rib = (x - x0) % bay == 0 || x == x1;
				boolean edge = z == z0 || z == z1;
				if (rib)
					out.setConnected(x, top, z, girder(Direction.Axis.Z));
				else
					put(x, top, z, edge ? st.roofBlock() : glass);
			}
		}
		// columns only between the end bays, where the platform tracks run straight
		for (int z : columnRows) {
			int top = y + eaves + (int) Math.round(rise * Math.cos(Math.PI / 2 * z / (double) half));
			for (int x = x0 + bay; x <= x1 - bay; x += bay) {
				for (int yy = y + 1; yy < top; yy++)
					out.setConnected(x, yy, hz + z, girder(Direction.Axis.Y));
				if (x + bay <= x1 - bay)
					lantern(x + bay / 2, top - 1, hz + z);
			}
		}
	}

	/** A two-storey signal box with a lookout over the line. */
	private void signalBox(int x0, int y, int z0) {
		int x1 = x0 + 5, z1 = z0 + 5;
		ground(x0 - 1, x1 + 1, z0 - 1, z1 + 1, y, 11);
		shell(x0, x1, y, y + 3, z0, z1, st.wall(), st.trim());
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++) {
				put(x, y + 4, z, Blocks.SPRUCE_PLANKS.defaultBlockState());
				boolean side = x == x0 || x == x1 || z == z0 || z == z1;
				boolean corner = (x == x0 || x == x1) && (z == z0 || z == z1);
				for (int yy = y + 5; yy <= y + 7; yy++)
					put(x, yy, z, corner ? log(Blocks.STRIPPED_SPRUCE_LOG) : side
						? Blocks.SPRUCE_PLANKS.defaultBlockState() : AIR);
			}
		for (int x = x0 + 1; x <= x1 - 1; x++)
			for (int yy = y + 5; yy <= y + 6; yy++) {
				put(x, yy, z0, st.window());
				put(x, yy, z1, st.window());
			}
		gable(x0 - 1, x1 + 1, z0 - 1, z1 + 1, y + 8, st.roofStairs(), Blocks.SPRUCE_PLANKS.defaultBlockState());
		door(x0 + 2, y + 1, z1, Direction.NORTH);
		for (int yy = y + 1; yy <= y + 4; yy++)
			put(x1 - 1, yy, z1 - 1, ladder(Direction.NORTH));
		chest(x0 + 1, y + 5, z0 + 1, Direction.SOUTH, STATION_LOOT);
		for (int x = x0 + 2; x <= x1 - 2; x++)
			put(x, y + 5, z0 + 1, Blocks.LEVER.defaultBlockState()
				.setValue(BlockStateProperties.ATTACH_FACE, AttachFace.FLOOR)
				.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
		// the gable's stairs over this spot are at y + 11
		chandelier(x0 + 3, y + 10, z0 + 3, 3);
	}

	/** A water tower: a timber tank on four log legs. */
	private void waterTower(int x0, int y, int z0) {
		ground(x0 - 1, x0 + 5, z0 - 1, z0 + 5, y, 14);
		for (int[] leg : new int[][] { { 0, 0 }, { 4, 0 }, { 0, 4 }, { 4, 4 } })
			for (int yy = y; yy <= y + 6; yy++)
				put(x0 + leg[0], yy, z0 + leg[1], log(Blocks.STRIPPED_SPRUCE_LOG));
		for (int x = 0; x <= 4; x++)
			for (int z = 0; z <= 4; z++) {
				put(x0 + x, y + 7, z0 + z, Blocks.SPRUCE_PLANKS.defaultBlockState());
				boolean rim = x == 0 || x == 4 || z == 0 || z == 4;
				for (int yy = y + 8; yy <= y + 11; yy++)
					put(x0 + x, yy, z0 + z, rim ? (yy == y + 9 ? Blocks.IRON_BLOCK.defaultBlockState()
						: Blocks.SPRUCE_PLANKS.defaultBlockState()) : yy < y + 11 ? Blocks.WATER.defaultBlockState()
							: Blocks.SPRUCE_PLANKS.defaultBlockState());
			}
		pyramid(x0 - 1, x0 + 5, z0 - 1, z0 + 5, y + 12, Blocks.DARK_OAK_STAIRS);
		// up the corner leg and the tank's side
		for (int yy = y + 1; yy <= y + 11; yy++)
			put(x0 - 1, yy, z0, ladder(Direction.WEST));
	}

	/** A long goods shed of brick and timber with a loading dock, crates and barrels; ruined when decaying. */
	private void warehouse(int x0, int x1, int z0, int z1, int y, boolean ruined) {
		double saved = decay;
		if (ruined)
			decay = 1;
		ground(x0 - 1, x1 + 1, z0 - 1, z1 + 2, y, 12);
		shell(x0, x1, y, y + 6, z0, z1, Blocks.BRICKS.defaultBlockState(), log(Blocks.STRIPPED_SPRUCE_LOG));
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++)
				put(x, y, z, Blocks.SPRUCE_PLANKS.defaultBlockState());
		gable(x0 - 1, x1 + 1, z0 - 1, z1 + 1, y + 7, Blocks.DARK_OAK_STAIRS, Blocks.BRICKS.defaultBlockState());
		for (int x = x0 + 4; x <= x1 - 4; x += 8)
			for (int xx = x; xx <= x + 2; xx++)
				for (int yy = y + 1; yy <= y + 4; yy++)
					put(xx, yy, z1, AIR);
		windowsX(x0 + 2, x1 - 2, z0, y + 3, y + 5, 4, ironWindow());
		for (int x = x0; x <= x1; x++)
			put(x, y, z1 + 1, Palette.state("create:polished_cut_andesite", Blocks.POLISHED_ANDESITE));
		for (int x = x0 + 2; x <= x1 - 2; x += 3) {
			barrel(x, y + 1, z0 + 1, ruined ? ABANDONED_LOOT : FREIGHT_LOOT);
			put(x + 1, y + 1, z0 + 1, Blocks.HAY_BLOCK.defaultBlockState());
			if ((x - x0) % 6 == 2)
				put(x, y + 2, z0 + 1, Blocks.HAY_BLOCK.defaultBlockState());
		}
		chest((x0 + x1) / 2, y + 1, z0 + 2, Direction.SOUTH, ruined ? ABANDONED_LOOT : FREIGHT_LOOT);
		int mid = (z0 + z1) / 2;
		int roof = y + 7 + Math.min(mid - z0 + 1, z1 + 1 - mid);
		for (int x = x0 + 4; x <= x1 - 4; x += 8)
			chandelier(x, roof - 1, mid, roof - 1 - (y + 6));
		cobwebs(x0 + 1, x1 - 1, y + 1, y + 6, z0 + 1, z1 - 1);
		decay = saved;
	}

	/** A passing loop and sidings with a goods shed, a loading dock and stacked freight. */
	private void freight(Hub hub, List<HubPlan.StationSpot> stations) {
		int hx = hub.x();
		int y = hub.y();
		int hz = hub.z();
		int s = HubPlan.TRACK_SPACING;

		ground(hx - 14, hx + 14, hz - 4, hz - 2, y, 6);
		platform(hx - 14, hx + 14, hz - 4, hz - 2, y, hz - 2);
		warehouse(hx - 16, hx + 16, hz - 16, hz - 7, y, false);
		// on the goods shed between its doors, facing the platform
		BlockPos board = new BlockPos(hx - 1, y + 4, hz - 6);
		board(board, Direction.SOUTH, 4, 2, hub.name());
		displayLink(stations.getFirst(), true, board, stations.getFirst().name());
		clock(hx + 3, y + 4, hz - 6, Direction.SOUTH);

		ground(hx - 26, hx - 6, hz + s + 2, hz + s + 4, y, 4);
		platform(hx - 26, hx - 6, hz + s + 2, hz + s + 4, y, hz + s + 4);
		for (int x = -25; x <= -7; x += 3) {
			barrel(hx + x, y + 1, hz + s + 3, FREIGHT_LOOT);
			put(hx + x + 1, y + 1, hz + s + 3, Blocks.HAY_BLOCK.defaultBlockState());
		}

		int yard = hz + 3 * s + 3;
		ground(hx - 27, hx + 2, yard, yard + 7, y, 6);
		for (int x = -27; x <= -12; x += 3)
			for (int yy = y + 1; yy <= y + 2; yy++) {
				put(hx + x, yy, yard + 1, log(Blocks.OAK_LOG, Direction.Axis.X));
				put(hx + x + 1, yy, yard + 1, log(Blocks.OAK_LOG, Direction.Axis.X));
				put(hx + x, yy, yard + 3, Blocks.HAY_BLOCK.defaultBlockState());
			}
		int ox0 = hx - 8, ox1 = hx - 2, oz0 = yard + 1, oz1 = yard + 6;
		shell(ox0, ox1, y, y + 3, oz0, oz1, st.wall(), st.trim());
		gable(ox0 - 1, ox1 + 1, oz0 - 1, oz1 + 1, y + 4, st.roofStairs(), st.wall());
		door(hx - 5, y + 1, oz0, Direction.NORTH);
		nameBoard(hx - 5, y + 3, oz0 - 1, Direction.NORTH, hub.name(), null);
		windowsX(ox0 + 1, ox1 - 1, oz0, y + 2, y + 2, 5, st.window());
		chest(ox0 + 1, y + 1, oz1 - 1, Direction.NORTH, FREIGHT_LOOT);
		put(ox1 - 1, y + 1, oz1 - 1, Blocks.CRAFTING_TABLE.defaultBlockState());
		// the gable's stairs over this spot are at y + 7
		chandelier(hx - 5, y + 6, yard + 3, 3);
	}

	/** Sidings of the old yard, broken up, with a wrecked wagon; none of it joins the live track. */
	private void brokenYard(Hub hub) {
		int hx = hub.x();
		int y = hub.y();
		int hz = hub.z();
		for (int z : new int[] { hz - 9, hz - 14, hz - 19 })
			brokenTrack(hx - 24, z, Dir.E, 49, y);
		wagon(hx - 4, hz - 14, Dir.E, y);
	}

	// ---- architecture ---------------------------------------------------------------------------------------------

	/** Removes trees and plants over an area so a station stands in a clearing. */
	private void clearLot(int x0, int x1, int z0, int z1, int y) {
		for (int x = Math.max(x0, out.chunk.getMinBlockX()); x <= Math.min(x1, out.chunk.getMaxBlockX()); x++)
			for (int z = Math.max(z0, out.chunk.getMinBlockZ()); z <= Math.min(z1, out.chunk.getMaxBlockZ()); z++)
				for (int yy = y - 2; yy <= y + 24; yy++)
					// stripped logs are the generator's own timber trestles, not trees
					if (ChunkWriter.isVegetation(out.get(x, yy, z)) && !out.get(x, yy, z).is(Blocks.STRIPPED_SPRUCE_LOG))
						out.set(x, yy, z, AIR);
	}

	/** Platform surface at {@code y} with a smooth stone edge along {@code edgeZ}, or both long sides if none given. */
	private void platform(int x0, int x1, int z0, int z1, int y, int edgeZ) {
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++) {
				boolean edge = edgeZ == Integer.MIN_VALUE ? z == z0 || z == z1 : z == edgeZ;
				put(x, y, z, edge ? EDGE : PLATFORM);
			}
	}

	/** Walls from {@code y + 1} to {@code y1} with corner posts, a floor at {@code y} and air inside. */
	private void shell(int x0, int x1, int y, int y1, int z0, int z1, BlockState wall, BlockState corner) {
		ground(x0 - 1, x1 + 1, z0 - 1, z1 + 1, y, y1 - y + 1);
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++) {
				put(x, y, z, Blocks.SPRUCE_PLANKS.defaultBlockState());
				boolean side = x == x0 || x == x1 || z == z0 || z == z1;
				boolean isCorner = (x == x0 || x == x1) && (z == z0 || z == z1);
				for (int yy = y + 1; yy <= y1; yy++)
					put(x, yy, z, isCorner ? corner : side ? wall : AIR);
			}
	}

	/**
	 * A pitched roof over the box from {@code y}: stairs climb from the two long sides to a ridge, and the two short
	 * ends are closed with {@code gableFill}.
	 */
	private void gable(int x0, int x1, int z0, int z1, int y, Block stairs, BlockState gableFill) {
		boolean ridgeAlongX = x1 - x0 >= z1 - z0;
		int width = ridgeAlongX ? z1 - z0 : x1 - x0;
		for (int k = 0; k <= width / 2; k++) {
			int yy = y + k;
			boolean middle = 2 * k == width;
			if (ridgeAlongX) {
				for (int x = x0; x <= x1; x++) {
					put(x, yy, z0 + k, middle ? slab(Blocks.SPRUCE_SLAB) : stairs(stairs, Direction.SOUTH));
					if (!middle)
						put(x, yy, z1 - k, stairs(stairs, Direction.NORTH));
				}
				for (int z = z0 + k + 1; z <= z1 - k - 1; z++) {
					put(x0 + 1, yy, z, gableFill);
					put(x1 - 1, yy, z, gableFill);
				}
			} else {
				for (int z = z0; z <= z1; z++) {
					put(x0 + k, yy, z, middle ? slab(Blocks.SPRUCE_SLAB) : stairs(stairs, Direction.EAST));
					if (!middle)
						put(x1 - k, yy, z, stairs(stairs, Direction.WEST));
				}
				for (int x = x0 + k + 1; x <= x1 - k - 1; x++) {
					put(x, yy, z0 + 1, gableFill);
					put(x, yy, z1 - 1, gableFill);
				}
			}
		}
	}

	/** A hipped roof: stairs climb from all four sides; the flat top is covered with {@code cap}. */
	private void hip(int x0, int x1, int z0, int z1, int y, Block stairs, BlockState cap) {
		for (int k = 0; x0 + k <= x1 - k && z0 + k <= z1 - k; k++) {
			int yy = y + k;
			if (x1 - x0 - 2 * k <= 1 || z1 - z0 - 2 * k <= 1) {
				for (int x = x0 + k; x <= x1 - k; x++)
					for (int z = z0 + k; z <= z1 - k; z++)
						put(x, yy, z, cap);
				return;
			}
			for (int x = x0 + k; x <= x1 - k; x++) {
				put(x, yy, z0 + k, stairs(stairs, Direction.SOUTH));
				put(x, yy, z1 - k, stairs(stairs, Direction.NORTH));
			}
			for (int z = z0 + k + 1; z <= z1 - k - 1; z++) {
				put(x0 + k, yy, z, stairs(stairs, Direction.EAST));
				put(x1 - k, yy, z, stairs(stairs, Direction.WEST));
			}
		}
	}

	private void pyramid(int x0, int x1, int z0, int z1, int y, Block stairs) {
		hip(x0, x1, z0, z1, y, stairs, slab(Blocks.SPRUCE_SLAB));
	}

	/** A square tower from {@code y} up {@code height} blocks with windows and a spire, in the station's style. */
	private void tower(int x0, int x1, int z0, int z1, int y, int height, boolean onGround) {
		int top = y + height;
		if (onGround) {
			ground(x0, x1, z0, z1, y, 0);
			for (int x = x0; x <= x1; x++)
				for (int z = z0; z <= z1; z++)
					put(x, y, z, x == x0 || x == x1 || z == z0 || z == z1 ? st.wall() : st.floor());
		}
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++) {
				boolean side = x == x0 || x == x1 || z == z0 || z == z1;
				for (int yy = y + 1; yy <= top; yy++)
					if (side)
						put(x, yy, z, (x == x0 || x == x1) && (z == z0 || z == z1) ? st.trim() : st.wall());
			}
		int mx = (x0 + x1) / 2;
		int mz = (z0 + z1) / 2;
		for (int yy = top - 4; yy <= top - 2; yy++) {
			put(mx, yy, z0, st.window());
			put(mx, yy, z1, st.window());
			put(x0, yy, mz, st.window());
			put(x1, yy, mz, st.window());
		}
		hip(x0 - 1, x1 + 1, z0 - 1, z1 + 1, top + 1, st.roofStairs(), st.roofBlock());
		put(mx, top + 1 + (x1 - x0 + 2) / 2 + 1, mz, Blocks.LIGHTNING_ROD.defaultBlockState());
	}

	/** Windows set into a wall along x at {@code z}, every {@code step} blocks. */
	private void windowsX(int x0, int x1, int z, int y0, int y1, int step, BlockState pane) {
		for (int x = x0; x <= x1; x += step)
			for (int yy = y0; yy <= y1; yy++)
				put(x, yy, z, pane);
	}

	/** A lamp post: a three-block andesite post with a lantern on top. */
	private void lamp(int x, int y, int z) {
		for (int yy = y; yy <= y + 2; yy++)
			out.setConnected(x, yy, z, Palette.state("create:andesite_bars", Blocks.IRON_BARS));
		put(x, y + 3, z, Blocks.LANTERN.defaultBlockState());
	}

	private static BlockState ironWindow() {
		return Palette.state("create:industrial_iron_window", Blocks.GLASS);
	}

	private static BlockState ladder(Direction facing) {
		return Blocks.LADDER.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
	}

	private static BlockState girder(Direction.Axis axis) {
		BlockState state = AllBlocks.METAL_GIRDER.getDefaultState()
			.setValue(com.simibubi.create.content.decoration.girder.GirderBlock.AXIS, axis)
			.setValue(BlockStateProperties.WATERLOGGED, false);
		return switch (axis) {
		case X -> state.setValue(com.simibubi.create.content.decoration.girder.GirderBlock.X, true);
		case Z -> state.setValue(com.simibubi.create.content.decoration.girder.GirderBlock.Z, true);
		case Y -> state.setValue(com.simibubi.create.content.decoration.girder.GirderBlock.TOP, true)
			.setValue(com.simibubi.create.content.decoration.girder.GirderBlock.BOTTOM, true);
		};
	}

	// ---- departure boards and clocks -------------------------------------------------------------------------------

	/**
	 * A small board high above each station's own platform, facing east along it, for the trains due at that track;
	 * it spans the platform, so it hangs above the height of a train passing the platform edges.
	 */
	private void trackBoards(Hub hub, List<HubPlan.StationSpot> stations, int x) {
		for (HubPlan.StationSpot spot : stations) {
			int middle = spot.z() - Integer.signum(spot.targetDz());
			BlockPos board = new BlockPos(x, spot.y() + 6, middle + 1);
			board(board, Direction.EAST, 3, 2, "Track " + spot.name().substring(hub.name().length()).trim());
			displayLink(spot, true, board, spot.name());
		}
	}

	/**
	 * A Create display board facing {@code facing}, {@code width} by {@code height} blocks, whose top left block as a
	 * reader sees it is {@code topLeft}. Its first line shows {@code title} in glowing orange and display links fill
	 * the rest. It runs on the station's power, without rotation.
	 */
	private void board(BlockPos topLeft, Direction facing, int width, int height, String title) {
		Direction along = facing.getCounterClockWise();
		String id = BlockEntityType.getKey(AllBlockEntityTypes.FLAP_DISPLAY.get()).toString();
		for (int col = 0; col < width; col++)
			for (int row = 0; row < height; row++) {
				BlockPos pos = topLeft.relative(along, col).below(row);
				if (!out.contains(pos.getX(), pos.getY(), pos.getZ()))
					continue;
				out.set(pos.getX(), pos.getY(), pos.getZ(), AllBlocks.DISPLAY_BOARD.getDefaultState()
					.setValue(BlockStateProperties.HORIZONTAL_FACING, facing)
					.setValue(FlapDisplayBlock.UP, row > 0)
					.setValue(FlapDisplayBlock.DOWN, row < height - 1)
					.setValue(BlockStateProperties.WATERLOGGED, false));
				CompoundTag tag = new CompoundTag();
				tag.putString("id", id);
				tag.putBoolean(CreateRailgen.STATION_POWERED_BOARD, true);
				if (col == 0 && row == 0)
					boardController(tag, width, height, title);
				out.setBlockEntity(pos, tag);
			}
	}

	/** What a board's controller saves once it has found its size: the size and the lines, the first a title. */
	private void boardController(CompoundTag tag, int width, int height, String title) {
		tag.putBoolean("Controller", true);
		tag.putInt("XSize", width);
		tag.putInt("YSize", height);
		// FlapDisplayBlockEntity.getMaxCharCount
		int chars = (int) ((width * 16f - 2f) / 3.5f);
		for (int line = 0; line < 2 * height; line++) {
			FlapDisplayLayout layout = new FlapDisplayLayout(chars);
			if (line == 0)
				layout.getSections().getFirst().setText(Component.literal(title));
			tag.put("Display" + line, layout.write(out.level.registryAccess()));
		}
		NBTHelper.putMarker(tag, "CustomLine0");
		NBTHelper.putMarker(tag, "GlowingLine0");
		NBTHelper.writeEnum(tag, "Dye0", DyeColor.ORANGE);
	}

	/**
	 * A display link on the top or bottom face of a station block, listing the trains due at the stations matching
	 * {@code filter} on the board whose top left block is {@code board}, below its title. A filter ending in " *"
	 * covers all tracks of a station and adds a platform column.
	 */
	private void displayLink(HubPlan.StationSpot spot, boolean below, BlockPos board, String filter) {
		BlockPos link = below ? pos(spot).below() : pos(spot).above();
		if (!out.contains(link.getX(), link.getY(), link.getZ()))
			return;
		out.set(link.getX(), link.getY(), link.getZ(), AllBlocks.DISPLAY_LINK.getDefaultState()
			.setValue(BlockStateProperties.FACING, below ? Direction.DOWN : Direction.UP));
		ResourceLocation summary = CreateBuiltInRegistries.DISPLAY_SOURCE.getKey(AllDisplaySources.STATION_SUMMARY.get());
		CompoundTag source = new CompoundTag();
		source.putString("Id", summary.toString());
		source.putString("Filter", filter);
		source.putInt("NameColumn", 50);
		source.putInt("PlatformColumn", 3);
		CompoundTag tag = new CompoundTag();
		tag.putString("id", BlockEntityType.getKey(AllBlockEntityTypes.DISPLAY_LINK.get()).toString());
		tag.put("TargetOffset", NbtUtils.writeBlockPos(board.subtract(link)));
		tag.putInt("TargetLine", 1);
		tag.put("Source", source);
		out.setBlockEntity(link, tag);
	}

	/** A clock in an item frame on the wall behind (x, y, z), facing {@code facing}; it shows the time of day. */
	private void clock(int x, int y, int z, Direction facing) {
		if (decay > 0 || !out.contains(x, y, z) || !out.get(x, y, z).isAir())
			return;
		ItemFrame frame = new ItemFrame(out.level.getLevel(), new BlockPos(x, y, z), facing);
		frame.setSilent(true);
		frame.setItem(new ItemStack(Items.CLOCK), false);
		frame.setSilent(false);
		out.level.addFreshEntity(frame);
	}

	// ---- furnishings ----------------------------------------------------------------------------------------------

	/** Characters that fit on one line of a sign. */
	private static final int SIGN_LINE = 15;
	private static final Block[] POTS = { Blocks.POTTED_FERN, Blocks.POTTED_AZALEA, Blocks.POTTED_FLOWERING_AZALEA,
		Blocks.POTTED_RED_TULIP, Blocks.POTTED_SPRUCE_SAPLING, Blocks.POTTED_BAMBOO };
	private static final Block[] FLOWERS = { Blocks.POPPY, Blocks.DANDELION, Blocks.AZURE_BLUET, Blocks.OXEYE_DAISY,
		Blocks.CORNFLOWER, Blocks.ALLIUM };

	/** A board naming the station, with an optional line below such as the tracks beside a platform. */
	private void nameBoard(int x, int y, int z, Direction facing, String name, String extra) {
		List<String> lines = wrap(name);
		if (extra == null)
			sign(x, y, z, facing, "", lines.get(0), lines.size() > 1 ? lines.get(1) : "", "");
		else if (lines.size() == 1)
			sign(x, y, z, facing, "", lines.get(0), extra, "");
		else
			sign(x, y, z, facing, lines.get(0), lines.get(1), "", extra);
	}

	/** Splits text at spaces into at most two lines that fit on a sign. */
	static List<String> wrap(String text) {
		List<String> lines = new ArrayList<>();
		StringBuilder line = new StringBuilder();
		for (String word : text.split(" ")) {
			if (line.length() > 0 && line.length() + 1 + word.length() > SIGN_LINE) {
				lines.add(line.toString());
				line.setLength(0);
			}
			if (line.length() > 0)
				line.append(' ');
			line.append(word);
		}
		lines.add(line.toString());
		if (lines.size() > 2)
			return List.of(lines.get(0), String.join(" ", lines.subList(1, lines.size())));
		return lines;
	}

	/** A waxed wall sign in the station's wood, attached to the block behind it; light text on dark wood. */
	private void sign(int x, int y, int z, Direction facing, String... lines) {
		if (!supported(x, y, z, facing.getOpposite()))
			return;
		Block block = st.wallSign();
		put(x, y, z, block.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, facing));
		if (!out.contains(x, y, z) || !out.get(x, y, z).is(block))
			return;
		boolean dark = block == Blocks.DARK_OAK_WALL_SIGN;
		CompoundTag tag = new CompoundTag();
		tag.putString("id", "minecraft:sign");
		tag.put("front_text", signText(lines, dark));
		tag.put("back_text", signText(new String[0], dark));
		tag.putBoolean("is_waxed", true);
		out.setBlockEntity(new BlockPos(x, y, z), tag);
	}

	private static CompoundTag signText(String[] lines, boolean light) {
		ListTag messages = new ListTag();
		for (int i = 0; i < 4; i++)
			messages.add(StringTag.valueOf(new JsonPrimitive(i < lines.length ? lines[i] : "").toString()));
		CompoundTag text = new CompoundTag();
		text.put("messages", messages);
		text.putString("color", light ? "white" : "black");
		text.putBoolean("has_glowing_text", light);
		return text;
	}

	/** A wall banner in the station's colour with a white band and a black border. */
	private void banner(int x, int y, int z, Direction facing) {
		if (!supported(x, y, z, facing.getOpposite()))
			return;
		Block block = st.banner();
		put(x, y, z, block.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, facing));
		if (!out.contains(x, y, z) || !out.get(x, y, z).is(block))
			return;
		ListTag patterns = new ListTag();
		patterns.add(bannerLayer("minecraft:stripe_middle", "white"));
		patterns.add(bannerLayer("minecraft:border", "black"));
		CompoundTag tag = new CompoundTag();
		tag.putString("id", "minecraft:banner");
		tag.put("patterns", patterns);
		out.setBlockEntity(new BlockPos(x, y, z), tag);
	}

	private static CompoundTag bannerLayer(String pattern, String color) {
		CompoundTag layer = new CompoundTag();
		layer.putString("pattern", pattern);
		layer.putString("color", color);
		return layer;
	}

	private void seat(int x, int y, int z) {
		put(x, y, z, st.seat().defaultBlockState());
	}

	private void bin(int x, int y, int z) {
		put(x, y, z, Blocks.CAULDRON.defaultBlockState());
	}

	private void pot(int x, int y, int z, int k) {
		put(x, y, z, POTS[Math.floorMod(k, POTS.length)].defaultBlockState());
	}

	/** A row of flowers in the ground at {@code y}; dead bushes in dry country. */
	private void flowerBed(int x0, int x1, int z, int y) {
		boolean dry = "sandstone".equals(st.name());
		for (int x = x0; x <= x1; x++) {
			put(x, y, z, dry ? Blocks.COARSE_DIRT.defaultBlockState() : Blocks.GRASS_BLOCK.defaultBlockState());
			Block plant = dry ? Blocks.DEAD_BUSH : FLOWERS[(int) (hash(x, y, z, 13) * FLOWERS.length)];
			put(x, y + 1, z, plant.defaultBlockState());
		}
	}

	/** A lantern hanging on a chain of {@code length} blocks from {@code top} down. */
	private void chandelier(int x, int top, int z, int length) {
		if (decay > 0)
			return;
		for (int k = 0; k < length; k++)
			put(x, top - k, z, Blocks.CHAIN.defaultBlockState());
		lantern(x, top - length, z);
	}

	private void table(int x, int y, int z) {
		put(x, y, z, Blocks.SPRUCE_FENCE.defaultBlockState());
		put(x, y + 1, z, Blocks.SPRUCE_PRESSURE_PLATE.defaultBlockState());
	}

	/** A chair beside a table: stairs with their back away from it. */
	private void chair(int x, int y, int z, Direction toTable) {
		put(x, y, z, stairs(Blocks.SPRUCE_STAIRS, toTable.getOpposite()));
	}

	/** A counter along x at {@code z} with glazed ticket windows and a board, served from the far side. */
	private void ticketCounter(int x0, int x1, int z, int y, Direction facing) {
		for (int x = x0; x <= x1; x++) {
			put(x, y + 1, z, Blocks.SPRUCE_PLANKS.defaultBlockState());
			if ((x - x0) % 2 == 0)
				put(x, y + 2, z, Blocks.GLASS_PANE.defaultBlockState());
			else
				put(x, y + 2, z, AIR);
			put(x, y + 3, z, st.trim());
		}
		sign((x0 + x1) / 2, y + 3, z + facing.getStepZ(), facing, "", "Tickets", "", "");
	}

	/** A stall facing north under an awning: a newsstand with shelves, or a café counter with barrels. */
	private void kiosk(int x, int z, int y, boolean news) {
		for (int dx = -1; dx <= 1; dx++) {
			if (dx == 0)
				put(x, y + 1, z, Blocks.SPRUCE_PLANKS.defaultBlockState());
			else
				for (int yy = y + 1; yy <= y + 2; yy++)
					put(x + dx, yy, z, Blocks.SPRUCE_FENCE.defaultBlockState());
			for (int yy = y + 1; yy <= y + 2; yy++)
				put(x + dx, yy, z + 1, news ? Blocks.BOOKSHELF.defaultBlockState()
					: Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.NORTH));
			for (int dz = -1; dz <= 1; dz++)
				put(x + dx, y + 3, z + dz, slab(st.roofSlab()));
		}
		put(x, y + 2, z, Blocks.LANTERN.defaultBlockState());
		sign(x, y + 3, z - 2, Direction.NORTH, "", news ? "Newspapers" : "Café", "", "");
	}

	// ---- along the routes ----------------------------------------------------------------------------------------

	/** Wall and roof materials of lineman's huts, picked per hut. */
	private static final Block[] HUT_WALLS = { Blocks.COBBLESTONE, Blocks.BRICKS, Blocks.SPRUCE_PLANKS,
		Blocks.STONE_BRICKS, Blocks.MUD_BRICKS };
	private static final Block[] HUT_ROOFS = { Blocks.SPRUCE_SLAB, Blocks.DARK_OAK_SLAB, Blocks.STONE_BRICK_SLAB,
		Blocks.BRICK_SLAB, Blocks.MUD_BRICK_SLAB };
	private static final Block[] RUIN_WALLS = { Blocks.COBBLESTONE, Blocks.SPRUCE_PLANKS, Blocks.MUD_BRICKS };
	private static final Block[] LARGE_RUIN_WALLS = { Blocks.STONE_BRICKS, Blocks.BRICKS, Blocks.DEEPSLATE_BRICKS };

	void hut(Route.Hut hut) {
		Dir f = hut.facing();
		Dir s = f.rotate(2);
		int y = hut.y();
		int kind = (int) (hash(hut.x(), y, hut.z(), 21) * HUT_WALLS.length);
		BlockState wallBlock = HUT_WALLS[kind].defaultBlockState();
		BlockState roof = slab(HUT_ROOFS[(kind + (int) (hash(hut.x(), y, hut.z(), 22) * 2)) % HUT_ROOFS.length]);
		for (int u = -2; u <= 2; u++)
			for (int v = -2; v <= 2; v++) {
				int x = hut.x() + u * s.dx + v * f.dx;
				int z = hut.z() + u * s.dz + v * f.dz;
				foundation(x, y - 1, z, Blocks.COBBLESTONE.defaultBlockState(), 12);
				put(x, y - 1, z, Blocks.SPRUCE_PLANKS.defaultBlockState());
				boolean wall = Math.abs(u) == 2 || Math.abs(v) == 2;
				boolean corner = Math.abs(u) == 2 && Math.abs(v) == 2;
				for (int yy = y; yy <= y + 6; yy++) {
					BlockState state = AIR;
					if (yy <= y + 2 && wall)
						state = corner ? log(Blocks.STRIPPED_SPRUCE_LOG) : wallBlock;
					else if (yy == y + 3)
						state = roof;
					put(x, yy, z, state);
				}
			}
		Direction facing = direction(f);
		door(hut.x() + 2 * f.dx, y, hut.z() + 2 * f.dz, facing);
		put(hut.x() + 2 * s.dx, y + 1, hut.z() + 2 * s.dz, Blocks.GLASS_PANE.defaultBlockState());
		put(hut.x() - 2 * s.dx, y + 1, hut.z() - 2 * s.dz, Blocks.GLASS_PANE.defaultBlockState());
		chest(hut.x() - f.dx, y, hut.z() - f.dz, facing, HUT_LOOT);
		put(hut.x() + s.dx - f.dx, y, hut.z() + s.dz - f.dz, Blocks.CRAFTING_TABLE.defaultBlockState());
		lantern(hut.x(), y + 2, hut.z());
		// some huts have a chimney, a rain barrel by the door, or both
		if ((kind & 1) == 0) {
			put(hut.x() - s.dx - f.dx, y, hut.z() - s.dz - f.dz, Blocks.FURNACE.defaultBlockState()
				.setValue(BlockStateProperties.HORIZONTAL_FACING, facing));
			for (int yy = y + 3; yy <= y + 5; yy++)
				put(hut.x() - s.dx - f.dx, yy, hut.z() - s.dz - f.dz, Blocks.BRICKS.defaultBlockState());
		}
		if (kind >= 2 && out.contains(hut.x() + 3 * f.dx + s.dx, y, hut.z() + 3 * f.dz + s.dz)
			&& out.get(hut.x() + 3 * f.dx + s.dx, y, hut.z() + 3 * f.dz + s.dz).isAir()
			&& ChunkWriter.isGround(out.get(hut.x() + 3 * f.dx + s.dx, y - 1, hut.z() + 3 * f.dz + s.dz)))
			put(hut.x() + 3 * f.dx + s.dx, y, hut.z() + 3 * f.dz + s.dz, Blocks.WATER_CAULDRON.defaultBlockState()
				.setValue(BlockStateProperties.LEVEL_CAULDRON, 3));
	}

	void ruin(Route.Ruin ruin) {
		decay = 1;
		Dir f = ruin.facing();
		Dir s = f.rotate(2);
		int a = ruin.halfAlong();
		int c = ruin.halfAcross();
		int y = ruin.y();
		Block[] walls = ruin.large() ? LARGE_RUIN_WALLS : RUIN_WALLS;
		BlockState wallBlock = walls[(int) (hash(ruin.x(), y, ruin.z(), 23) * walls.length)].defaultBlockState();
		int height = ruin.large() ? 5 : 3;
		for (int u = -a; u <= a; u++)
			for (int v = -c; v <= c; v++) {
				int x = ruin.x() + u * s.dx + v * f.dx;
				int z = ruin.z() + u * s.dz + v * f.dz;
				foundation(x, y - 1, z, Blocks.COBBLESTONE.defaultBlockState(), 12);
				put(x, y - 1, z, ruin.large() ? Blocks.STONE_BRICKS.defaultBlockState()
					: Blocks.SPRUCE_PLANKS.defaultBlockState());
				boolean wall = Math.abs(u) == a || Math.abs(v) == c;
				boolean corner = Math.abs(u) == a && Math.abs(v) == c;
				for (int yy = y; yy <= y + height + 3; yy++) {
					BlockState state = AIR;
					if (yy < y + height && wall)
						state = corner ? log(Blocks.STRIPPED_SPRUCE_LOG) : wallBlock;
					else if (yy == y + height)
						state = slab(ruin.large() ? Blocks.DARK_OAK_SLAB : Blocks.SPRUCE_SLAB);
					put(x, yy, z, state);
				}
			}
		Direction facing = direction(f);
		door(ruin.x() + c * f.dx, y, ruin.z() + c * f.dz, facing);
		for (int u : new int[] { -a + 2, a - 2 })
			put(ruin.x() + u * s.dx + c * f.dx, y + 1, ruin.z() + u * s.dz + c * f.dz,
				Blocks.GLASS_PANE.defaultBlockState());
		chest(ruin.x() - (c - 1) * f.dx, y, ruin.z() - (c - 1) * f.dz, facing, ABANDONED_LOOT);
		if (ruin.large())
			for (int u = -a + 2; u <= a - 2; u += 2)
				barrel(ruin.x() + u * s.dx - (c - 1) * f.dx + f.dx, y, ruin.z() + u * s.dz - (c - 1) * f.dz + f.dz,
					FREIGHT_LOOT);
		int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
		for (int u : new int[] { -a, a })
			for (int v : new int[] { -c, c }) {
				minX = Math.min(minX, ruin.x() + u * s.dx + v * f.dx);
				maxX = Math.max(maxX, ruin.x() + u * s.dx + v * f.dx);
				minZ = Math.min(minZ, ruin.z() + u * s.dz + v * f.dz);
				maxZ = Math.max(maxZ, ruin.z() + u * s.dz + v * f.dz);
			}
		cobwebs(minX + 1, maxX - 1, y, y + height - 1, minZ + 1, maxZ - 1);
		decay = 0;
	}

	void spur(Route.Spur spur) {
		decay = 1;
		brokenTrack(spur.x(), spur.z(), spur.dir(), spur.length(), spur.y());
		if (hash(spur.x(), spur.y(), spur.z(), 7) < 0.6)
			wagon(spur.x() + spur.dir().dx * (spur.length() / 2 - 4), spur.z() + spur.dir().dz * (spur.length() / 2 - 4),
				spur.dir(), spur.y());
		decay = 0;
	}

	/** Straight track with missing stretches on an old bed; it never joins Create's graph by itself. */
	private void brokenTrack(int x0, int z0, Dir dir, int length, int y) {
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

	/** A wrecked wagon body standing on a siding: nine blocks long, three wide. */
	private void wagon(int x0, int z0, Dir dir, int y) {
		Dir across = dir.rotate(2);
		double saved = decay;
		decay = Math.max(decay, 0.6);
		for (int k = 0; k <= 8; k++)
			for (int w = -1; w <= 1; w++) {
				int x = x0 + dir.dx * k + across.dx * w;
				int z = z0 + dir.dz * k + across.dz * w;
				boolean end = k == 0 || k == 8;
				boolean side = Math.abs(w) == 1;
				put(x, y + 1, z, AllBlocks.ANDESITE_CASING.getDefaultState());
				for (int yy = y + 2; yy <= y + 3; yy++)
					put(x, yy, z, end || side ? Blocks.DARK_OAK_PLANKS.defaultBlockState() : AIR);
				put(x, y + 4, z, slab(Blocks.SPRUCE_SLAB));
			}
		chest(x0 + dir.dx * 6, y + 2, z0 + dir.dz * 6, direction(dir.opposite()), ABANDONED_LOOT);
		decay = saved;
	}

	// ---- building blocks -------------------------------------------------------------------------------------------

	/**
	 * Levels an area at height {@code y}: foundation below, air above up to {@code y + height}, and water or falling
	 * blocks left in the cut faces around it sealed so they cannot pour in.
	 */
	private void ground(int x0, int x1, int z0, int z1, int y, int height) {
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++) {
				foundation(x, y - 1, z, BRICKS, 24);
				for (int yy = y + 1; yy <= y + height; yy++)
					out.set(x, yy, z, AIR);
				seal(x, y + height + 1, z);
			}
		for (int x = x0 - 1; x <= x1 + 1; x++)
			for (int z = z0 - 1; z <= z1 + 1; z++)
				if (x < x0 || x > x1 || z < z0 || z > z1)
					for (int yy = y; yy <= y + height + 1; yy++)
						seal(x, yy, z);
	}

	private void seal(int x, int y, int z) {
		if (out.contains(x, y, z) && ChunkWriter.isUnstable(out.get(x, y, z)))
			out.set(x, y, z, BRICKS);
	}

	/** Fills the column below {@code top} down to the ground, so buildings do not float. */
	private void foundation(int x, int top, int z, BlockState state, int maxDepth) {
		if (!out.contains(x, z))
			return;
		for (int yy = top; yy >= Math.max(out.minY, top - maxDepth); yy--) {
			if (ChunkWriter.isGround(out.get(x, yy, z)))
				return;
			out.set(x, yy, z, state);
		}
	}

	private void cobwebs(int x0, int x1, int y0, int y1, int z0, int z1) {
		if (decay <= 0)
			return;
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++)
				for (int yy = y0; yy <= y1; yy++)
					if (hash(x, yy, z, 11) < 0.05 && out.contains(x, yy, z) && out.get(x, yy, z).isAir())
						out.set(x, yy, z, Blocks.COBWEB.defaultBlockState());
	}

	private void door(int x, int y, int z, Direction facing) {
		if (decay > 0 && hash(x, y, z, 5) < 0.5 * decay) {
			put(x, y, z, AIR);
			put(x, y + 1, z, AIR);
			return;
		}
		BlockState lower = Blocks.SPRUCE_DOOR.defaultBlockState().setValue(DoorBlock.FACING, facing);
		out.set(x, y, z, lower.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
		out.set(x, y + 1, z, lower.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
	}

	private void lantern(int x, int y, int z) {
		if (supported(x, y, z, Direction.UP))
			put(x, y, z, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
	}

	/** Whether something to hang from is there; only weathering removes supports, so intact buildings always are. */
	private boolean supported(int x, int y, int z, Direction towards) {
		if (decay <= 0)
			return true;
		int sx = x + towards.getStepX(), sy = y + towards.getStepY(), sz = z + towards.getStepZ();
		return !out.contains(sx, sy, sz) || !out.get(sx, sy, sz).isAir();
	}

	private void chest(int x, int y, int z, Direction facing, ResourceLocation loot) {
		out.set(x, y, z, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, facing));
		lootTag(x, y, z, "minecraft:chest", loot);
	}

	private void barrel(int x, int y, int z, ResourceLocation loot) {
		out.set(x, y, z, Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.UP));
		lootTag(x, y, z, "minecraft:barrel", loot);
	}

	private void lootTag(int x, int y, int z, String type, ResourceLocation loot) {
		CompoundTag tag = new CompoundTag();
		tag.putString("id", type);
		tag.putString("LootTable", loot.toString());
		tag.putLong("LootTableSeed", seed ^ BlockPos.asLong(x, y, z) * 0x9E3779B97F4A7C15L);
		out.setBlockEntity(new BlockPos(x, y, z), tag);
	}

	/**
	 * Places a block, weathered when building something abandoned. Panes, bars, fences, walls and stairs take their
	 * shape from their neighbours when the chunk loads.
	 */
	private void put(int x, int y, int z, BlockState state) {
		if (!out.contains(x, y, z))
			return;
		BlockState placed = decay > 0 ? weather(x, y, z, state) : state;
		Block block = placed.getBlock();
		if (block instanceof CrossCollisionBlock || block instanceof WallBlock || block instanceof StairBlock)
			out.setConnected(x, y, z, placed);
		else
			out.set(x, y, z, placed);
	}

	/** Missing, cracked and mossy blocks, decided per position from the world seed so every chunk agrees. */
	private BlockState weather(int x, int y, int z, BlockState state) {
		if (state.isAir())
			return state;
		double missing = state.is(Blocks.GLASS_PANE) || state.is(Blocks.GLASS) || state.is(Blocks.LANTERN) ? 0.75
			: state.getBlock() instanceof SlabBlock || state.getBlock() instanceof StairBlock
				|| state.is(Blocks.SPRUCE_PLANKS) || state.is(Blocks.DARK_OAK_PLANKS) ? 0.35 : 0.15;
		if (hash(x, y, z, 1) < missing * decay)
			return AIR;
		double roll = hash(x, y, z, 2);
		if (state.is(Blocks.STONE_BRICKS))
			return roll < 0.35 ? Blocks.MOSSY_STONE_BRICKS.defaultBlockState()
				: roll < 0.6 ? Blocks.CRACKED_STONE_BRICKS.defaultBlockState() : state;
		if (state.is(Blocks.STONE_BRICK_SLAB) && roll < 0.4)
			return Blocks.MOSSY_STONE_BRICK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE,
				state.getValue(SlabBlock.TYPE));
		if (state.is(Blocks.COBBLESTONE) && roll < 0.4)
			return Blocks.MOSSY_COBBLESTONE.defaultBlockState();
		if (state.is(Blocks.POLISHED_ANDESITE) && roll < 0.3)
			return Blocks.ANDESITE.defaultBlockState();
		if (state.is(Blocks.SMOOTH_STONE) && roll < 0.3)
			return Blocks.COBBLESTONE.defaultBlockState();
		return state;
	}

	private double hash(int x, int y, int z, int salt) {
		long h = mix(seed * 0x9E3779B97F4A7C15L + BlockPos.asLong(x, y, z) + salt * 0xC2B2AE3D27D4EB4FL);
		return (h >>> 11) * 0x1.0p-53;
	}

	private static long mix(long h) {
		h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
		h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
		return h ^ (h >>> 31);
	}

	private static boolean contains(int[] values, int v) {
		for (int value : values)
			if (value == v)
				return true;
		return false;
	}

	private static BlockState slab(Block block) {
		return block.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
	}

	private static BlockState stairs(Block block, Direction facing) {
		return block.defaultBlockState().setValue(StairBlock.FACING, facing);
	}

	private static BlockState log(Block block) {
		return log(block, Direction.Axis.Y);
	}

	private static BlockState log(Block block, Direction.Axis axis) {
		return block.defaultBlockState().setValue(RotatedPillarBlock.AXIS, axis);
	}

	private static Direction direction(Dir d) {
		return switch (d) {
		case E -> Direction.EAST;
		case W -> Direction.WEST;
		case N -> Direction.NORTH;
		case S -> Direction.SOUTH;
		default -> throw new IllegalArgumentException("structures face straight track only: " + d);
		};
	}
}
