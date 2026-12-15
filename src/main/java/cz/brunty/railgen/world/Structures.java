package cz.brunty.railgen.world;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
import cz.brunty.railgen.world.StationStyle.Roof;
import cz.brunty.railgen.world.StationStyle.Wood;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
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
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.neoforged.neoforge.common.Tags;

/**
 * Buildings of the network: stations of every hub kind, huts, ruins and derelict sidings along the routes. Each is
 * described in world coordinates and built only where it overlaps the chunk being generated; abandoned places are
 * built the same way and then weathered block by block from the world seed. A hub's buildings stand on a levelled lot
 * (see {@link Lots}).
 */
public final class Structures {

	static final ResourceLocation STATION_LOOT = CreateRailgen.id("chests/station");
	static final ResourceLocation FREIGHT_LOOT = CreateRailgen.id("chests/freight");
	static final ResourceLocation HUT_LOOT = CreateRailgen.id("chests/lineman_hut");
	static final ResourceLocation ABANDONED_LOOT = CreateRailgen.id("chests/abandoned");

	private static final BlockState AIR = Blocks.AIR.defaultBlockState();
	/** Lots slope into the terrain around them over this many blocks. */
	private static final int LOT_BAND = 10;
	/** The largest share of walls, floors and roofs that weathering takes away. */
	private static final double STRUCTURE_LOSS = 0.35;
	/** Salts of a hub's independent layout choices. */
	private static final int TWO_STOREY = 1, WATER_TOWER = 2, SIGNAL_BOX_SIDE = 3;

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
	private final Lots lots;
	/** Share of blocks weathered while building something abandoned; 0 builds everything intact. */
	private double decay;
	/** Materials of the building being built, from its biome and seed. */
	private StationStyle st = StationStyle.brick();
	/** Seed of the hub being built, for its layout choices. */
	private long hubSeed;

	Structures(ChunkWriter out, long seed, Biomes biomes, List<PathModel> paths) {
		this.out = out;
		this.seed = seed;
		this.biomes = biomes;
		this.lots = new Lots(out, paths, seed);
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
			halt(hub, plan.stations());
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
		ResourceLocation goods = decay > 0 ? ABANDONED_LOOT : FREIGHT_LOOT;
		boolean twoStorey = choose(TWO_STOREY, 2) == 1;

		platform(hx - 20, hx + 20, hz + 2, hz + 4, y, hz + 2);
		// the canopy starts a block back from the platform edge, clear of the loading gauge
		for (int x = -19; x <= 19; x++)
			for (int z = 3; z <= 5; z++)
				put(hx + x, y + 5, hz + z, slab(st.roof().slab()));
		for (int x : new int[] { -18, -12, 12, 18 })
			for (int yy = y + 1; yy <= y + 4; yy++)
				put(hx + x, yy, hz + 4, st.walls().trim());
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
		barrel(hx - 19, y + 1, hz + 4, goods);
		barrel(hx + 19, y + 1, hz + 4, goods);

		int x0 = hx - 7, x1 = hx + 7, z0 = hz + 5, z1 = twoStorey ? hz + 13 : hz + 11;
		int top = twoStorey ? y + 8 : y + 4;
		int mid = (z0 + z1) / 2;
		BlockState window = st.walls().window();
		shell(x0, x1, y, top, z0, z1);
		course(x0, x1, z0, z1, top, st.walls().accent());
		// the departure board hangs over the middle of the front, so the front's windows are at its ends
		for (int x : new int[] { x0 + 2, x1 - 3 })
			windowsX(x, x, z0, y + 2, y + 3, 1, window);
		windowsX(x0 + 2, x1 - 2, z1, y + 2, y + 3, 3, window);
		if (twoStorey) {
			for (int x = x0 + 1; x < x1; x++)
				for (int z = z0 + 1; z < z1; z++)
					put(x, y + 4, z, st.wood().planks().defaultBlockState());
			windowsX(x0 + 2, x1 - 2, z0, y + 6, y + 7, 3, window);
			windowsX(x0 + 2, x1 - 2, z1, y + 6, y + 7, 3, window);
			hip(x0 - 1, x1 + 1, z0 - 1, z1 + 1, top + 1, st.roof().stairs(), st.roof().block());
			// a ladder from the ticket office up to the stationmaster's room
			for (int yy = y + 1; yy <= y + 4; yy++)
				ladder(x0 + 1, yy, z1 - 1, Direction.NORTH);
			chest(x1 - 1, y + 5, z1 - 1, Direction.NORTH, loot);
			put(x1 - 1, y + 5, z0 + 1, Blocks.CRAFTING_TABLE.defaultBlockState());
			lantern(hx - 3, y + 3, mid);
			lantern(hx + 3, y + 3, mid);
			chandelier(hx, top + 5, mid, 5);
			shelter(x1 + 2, x1 + 8, z0, z0 + 4, y);
		} else {
			gable(x0 - 1, x1 + 1, z0 - 1, z1 + 1, top + 1, st.roof(), st.walls().wall());
			chandelier(hx, top + 4, mid, 4);
		}
		for (int yy = top + 1; yy <= top + 5; yy++)
			put(x1 - 2, yy, z1 - 1, st.walls().base());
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
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++) {
				put(x, y, z, floor(x, y, z));
				boolean wall = z != z0 && (z == z1 || x == x0 || x == x1);
				for (int yy = y + 1; yy <= y + 3; yy++)
					put(x, yy, z, wall ? st.walls().wall() : AIR);
				put(x, y + 4, z, slab(st.roof().slab()));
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
	 * terminal with corner towers and a clock tower facing a square with a fountain, and a goods depot.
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
		BlockPos board = new BlockPos(hx + 4, y + 5, z1 - 1);
		if (!out.overlaps(x0 - 2, z0 - 2, x1 + 2, z1 + 2))
			return board;
		shell(x0, x1, y, y + 6, z0, z1);
		course(x0, x1, z0, z1, y + 6, st.walls().accent());
		for (int x = x0 - 1; x <= x1 + 1; x++)
			for (int z = z0 - 1; z <= z1 + 1; z++)
				put(x, y + 7, z, x == x0 - 1 || x == x1 + 1 || z == z0 - 1 || z == z1 + 1 ? st.roof().block()
					: slab(st.roof().slab()));
		windowsX(x0 + 2, x1 - 2, z0, y + 2, y + 5, 3, st.walls().window());
		windowsX(x0 + 2, x1 - 2, z1, y + 2, y + 5, 3, st.walls().window());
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
				put(x, yy, z1, st.walls().wall());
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
		BlockPos board = new BlockPos(hx - 4, y + 7, z0 + 7);
		if (!out.overlaps(x0 - 3, z0 - 3, x1 + 3, z1 + 3))
			return board;
		BlockState planks = st.wood().planks().defaultBlockState();
		shell(x0, x1, y, y + 14, z0, z1);
		for (int x = x0 + 1; x < x1; x++)
			for (int z = z0 + 1; z < z1; z++) {
				if (x == x0 + 1 || x == x1 - 1 || z == z0 + 1 || z == z1 - 1)
					put(x, y, z, st.walls().trim());
				// the front of the hall is open to the roof; the upper floor starts behind it
				if (z > z0 + 6)
					put(x, y + 9, z, planks);
			}
		course(x0, x1, z0, z1, y + 5, st.walls().trim());
		course(x0, x1, z0, z1, y + 10, st.walls().accent());
		for (int x = x0 + 3; x <= x1 - 3; x += 4)
			for (int[] band : new int[][] { { y + 1, y + 4 }, { y + 6, y + 8 }, { y + 11, y + 13 } })
				for (int yy = band[0]; yy <= band[1]; yy++) {
					put(x, yy, z0, st.walls().window());
					put(x, yy, z1, st.walls().window());
				}
		for (int x = -2; x <= 2; x++)
			for (int yy = y + 1; yy <= y + 5; yy++) {
				put(hx + x, yy, z0, AIR);
				put(hx + x, yy, z1, AIR);
			}
		hip(x0 - 1, x1 + 1, z0 - 1, z1 + 1, y + 15, st.roof().stairs(), st.roof().block());
		for (int[] corner : new int[][] { { x0 - 2, z0 - 2 }, { x1 - 4, z0 - 2 }, { x0 - 2, z1 - 4 }, { x1 - 4, z1 - 4 } })
			tower(corner[0], corner[0] + 6, corner[1], corner[1] + 6, y, 20, true);
		tower(hx - 4, hx + 4, z0 - 2, z0 + 6, y, 26, true);
		for (int x = hx - 3; x <= hx + 3; x++)
			for (int z = z0 - 1; z <= z0 + 5; z++)
				put(x, y + 21, z, planks);
		put(hx, y + 22, z0 + 2, Blocks.BELL.defaultBlockState());
		put(hx + 2, y + 22, z0 + 4, Blocks.LANTERN.defaultBlockState());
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
		// the upper floor is lit by lanterns standing on it
		for (int x = x0 + 4; x <= x1 - 4; x += 8)
			for (int z = z0 + 9; z < z1 - 1; z += 6)
				put(x, y + 10, z, Blocks.LANTERN.defaultBlockState());
		barrel(x0 + 4, y + 1, z0 + 10, FREIGHT_LOOT);
		barrel(x1 - 4, y + 1, z0 + 10, FREIGHT_LOOT);
		board(board, Direction.SOUTH, 9, 3, name);
		clock(hx, y + 8, z0 + 7, Direction.SOUTH);
		clock(hx, y + 9, z0 - 3, Direction.NORTH);
		clock(hx, y + 9, z1 + 1, Direction.SOUTH);
		return board;
	}

	/**
	 * A square paved in the style's pattern with a border and two cross axes in colour, a fountain, lamps, seats and
	 * flower beds, and steps down to the lot around it.
	 */
	private void square(int x0, int x1, int z0, int z1, int y) {
		if (!out.overlaps(x0 - 1, z0 - 1, x1 + 1, z1 + 1))
			return;
		int cx = (x0 + x1) / 2;
		int cz = (z0 + z1) / 2;
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++)
				put(x, y, z, x == x0 || x == x1 || z == z0 || z == z1 ? st.walls().trim()
					: x == cx || z == cz ? st.walls().accent() : pave(x, y, z));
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
		steps(x0 - 1, x1 + 1, z0 - 1, z1 + 1, y);
	}

	/**
	 * A roof of girder ribs and glass over platforms, shaped as {@code shed}; columns stand on the platforms' middle
	 * rows, given as offsets from the middle of the shed, every {@code bay} blocks.
	 */
	private void trainShed(int x0, int x1, Shed shed, int[] columnRows, int bay) {
		BlockState glass = Palette.state("create:framed_glass", Blocks.GLASS);
		for (int z = shed.z0(); z <= shed.z1(); z++) {
			int top = shed.top(z);
			for (int x = x0; x <= x1; x++) {
				boolean rib = (x - x0) % bay == 0 || x == x1;
				boolean edge = z == shed.z0() || z == shed.z1();
				if (rib)
					out.setConnected(x, top, z, girder(Direction.Axis.Z));
				else
					put(x, top, z, edge ? st.roof().block() : glass);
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

	/** A two-storey signal box with a lookout over the line. */
	private void signalBox(int x0, int y, int z0) {
		int x1 = x0 + 5, z1 = z0 + 5;
		if (!out.overlaps(x0 - 2, z0 - 2, x1 + 2, z1 + 2))
			return;
		Wood wood = st.wood();
		BlockState planks = wood.planks().defaultBlockState();
		shell(x0, x1, y, y + 3, z0, z1);
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++) {
				put(x, y + 4, z, planks);
				boolean side = x == x0 || x == x1 || z == z0 || z == z1;
				boolean corner = (x == x0 || x == x1) && (z == z0 || z == z1);
				for (int yy = y + 5; yy <= y + 7; yy++)
					put(x, yy, z, corner ? log(wood.strippedLog()) : side ? planks : AIR);
			}
		for (int x = x0 + 1; x <= x1 - 1; x++)
			for (int yy = y + 5; yy <= y + 6; yy++) {
				put(x, yy, z0, st.walls().window());
				put(x, yy, z1, st.walls().window());
			}
		gable(x0 - 1, x1 + 1, z0 - 1, z1 + 1, y + 8, st.roof(), planks);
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

	/** A water tower: a timber tank on four log legs; an abandoned one is dry and mossy inside. */
	private void waterTower(int x0, int y, int z0) {
		if (!out.overlaps(x0 - 2, z0 - 2, x0 + 6, z0 + 6))
			return;
		Wood wood = st.wood();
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
		pyramid(x0 - 1, x0 + 5, z0 - 1, z0 + 5, y + 12, wood.roof());
		// up the corner leg and the tank's side
		for (int yy = y + 1; yy <= y + 11; yy++)
			ladder(x0 - 1, yy, z0, Direction.WEST);
	}

	/** A long goods shed with a loading dock, crates and barrels; ruined when decaying. */
	private void warehouse(int x0, int x1, int z0, int z1, int y, boolean ruined) {
		if (!out.overlaps(x0 - 2, z0 - 2, x1 + 2, z1 + 3))
			return;
		double saved = decay;
		if (ruined)
			decay = 1;
		ResourceLocation goods = ruined ? ABANDONED_LOOT : FREIGHT_LOOT;
		shell(x0, x1, y, y + 6, z0, z1);
		course(x0, x1, z0, z1, y + 6, st.walls().accent());
		gable(x0 - 1, x1 + 1, z0 - 1, z1 + 1, y + 7, st.roof(), st.walls().wall());
		for (int x = x0 + 4; x <= x1 - 4; x += 8)
			for (int xx = x; xx <= x + 2; xx++)
				for (int yy = y + 1; yy <= y + 4; yy++)
					put(xx, yy, z1, AIR);
		windowsX(x0 + 2, x1 - 2, z0, y + 3, y + 5, 4, st.walls().window());
		for (int x = x0; x <= x1; x++)
			put(x, y, z1 + 1, pave(x, y, z1 + 1));
		steps(x0, x1, z1 + 2, z1 + 2, y);
		for (int x = x0 + 2; x <= x1 - 2; x += 3) {
			barrel(x, y + 1, z0 + 1, goods);
			put(x + 1, y + 1, z0 + 1, Blocks.HAY_BLOCK.defaultBlockState());
			if ((x - x0) % 6 == 2)
				put(x, y + 2, z0 + 1, Blocks.HAY_BLOCK.defaultBlockState());
		}
		chest((x0 + x1) / 2, y + 1, z0 + 2, Direction.SOUTH, goods);
		int mid = (z0 + z1) / 2;
		int roof = y + 7 + Math.min(mid - z0 + 1, z1 + 1 - mid);
		for (int x = x0 + 4; x <= x1 - 4; x += 8)
			chandelier(x, roof - 1, mid, roof - 1 - (y + 6));
		cobwebs(x0 + 1, x1 - 1, y + 1, y + 6, z0 + 1, z1 - 1);
		decay = saved;
	}

	/** A passing loop and sidings with a goods shed, a loading dock, a paved yard and stacked freight. */
	private void freight(Hub hub, List<HubPlan.StationSpot> stations) {
		int hx = hub.x();
		int y = hub.y();
		int hz = hub.z();
		int s = HubPlan.TRACK_SPACING;

		platform(hx - 14, hx + 14, hz - 5, hz - 2, y, hz - 2);
		warehouse(hx - 16, hx + 16, hz - 16, hz - 7, y, false);
		// on the goods shed between its doors, facing the platform, with the clock above it
		BlockPos board = new BlockPos(hx - 1, y + 4, hz - 6);
		board(board, Direction.SOUTH, 5, 2, hub.name());
		displayLink(stations.getFirst(), true, board, stations.getFirst().name());
		clock(hx + 1, y + 5, hz - 6, Direction.SOUTH);

		platform(hx - 26, hx - 6, hz + s + 2, hz + s + 4, y, Integer.MIN_VALUE);
		for (int x = -25; x <= -7; x += 3) {
			barrel(hx + x, y + 1, hz + s + 3, FREIGHT_LOOT);
			put(hx + x + 1, y + 1, hz + s + 3, Blocks.HAY_BLOCK.defaultBlockState());
		}

		int yard = hz + 3 * s + 3;
		for (int x = hx - 27; x <= hx + 2; x++)
			for (int z = yard; z <= yard + 7; z++)
				put(x, y, z, pave(x, y, z));
		for (int x = -27; x <= -12; x += 3)
			for (int yy = y + 1; yy <= y + 2; yy++) {
				put(hx + x, yy, yard + 1, log(st.wood().log(), Direction.Axis.X));
				put(hx + x + 1, yy, yard + 1, log(st.wood().log(), Direction.Axis.X));
				put(hx + x, yy, yard + 3, Blocks.HAY_BLOCK.defaultBlockState());
			}
		int ox0 = hx - 8, ox1 = hx - 2, oz0 = yard + 1, oz1 = yard + 6;
		shell(ox0, ox1, y, y + 3, oz0, oz1);
		course(ox0, ox1, oz0, oz1, y + 3, st.walls().accent());
		gable(ox0 - 1, ox1 + 1, oz0 - 1, oz1 + 1, y + 4, st.roof(), st.walls().wall());
		door(hx - 5, y + 1, oz0, Direction.NORTH);
		nameBoard(hx - 5, y + 3, oz0 - 1, Direction.NORTH, hub.name(), null);
		windowsX(ox0 + 1, ox1 - 1, oz0, y + 2, y + 2, 5, st.walls().window());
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

	/**
	 * Platform paving at {@code y} with a coloured edge along {@code edgeZ}, or both long sides if none given, and
	 * steps down at the ends of the rows behind the edge.
	 */
	private void platform(int x0, int x1, int z0, int z1, int y, int edgeZ) {
		for (int z = z0; z <= z1; z++) {
			boolean edge = edgeZ == Integer.MIN_VALUE ? z == z0 || z == z1 : z == edgeZ;
			for (int x = x0; x <= x1; x++)
				put(x, y, z, edge ? st.floors().edge() : pave(x, y, z));
			if (!edge) {
				steps(x0 - 1, x0 - 1, z, z, y);
				steps(x1 + 1, x1 + 1, z, z, y);
			}
		}
	}

	/** Steps down from {@code y} to the lot: slabs round the box wherever nothing stands on the ground. */
	private void steps(int x0, int x1, int z0, int z1, int y) {
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++)
				if ((x == x0 || x == x1 || z == z0 || z == z1) && out.contains(x, y, z) && out.get(x, y, z).isAir()
					&& ChunkWriter.isGround(out.get(x, y - 1, z)))
					put(x, y, z, slab(st.walls().step()));
	}

	/** The style's paving at a position. */
	private BlockState pave(int x, int y, int z) {
		StationStyle.Floors floors = st.floors();
		return floors.pattern().second(x, z, hash(x, y, z, 41)) ? floors.paveB() : floors.paveA();
	}

	/** The style's floor at a position, laid in herringbone. */
	private BlockState floor(int x, int y, int z) {
		StationStyle.Floors floors = st.floors();
		return Paving.HERRINGBONE.second(x, z, 0) ? floors.floorB() : floors.floorA();
	}

	/**
	 * Walls in the style from {@code y + 1} to {@code y1} with corner posts on a plinth of its masonry, a floor at
	 * {@code y} and air inside.
	 */
	private void shell(int x0, int x1, int y, int y1, int z0, int z1) {
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++) {
				boolean side = x == x0 || x == x1 || z == z0 || z == z1;
				boolean isCorner = (x == x0 || x == x1) && (z == z0 || z == z1);
				put(x, y, z, side ? st.walls().base() : floor(x, y, z));
				for (int yy = y + 1; yy <= y1; yy++)
					put(x, yy, z, isCorner ? st.walls().trim() : side ? st.walls().wall() : AIR);
			}
	}

	/** A band of {@code state} round the walls of a box at {@code y}, between its corner posts. */
	private void course(int x0, int x1, int z0, int z1, int y, BlockState state) {
		for (int x = x0 + 1; x < x1; x++) {
			put(x, y, z0, state);
			put(x, y, z1, state);
		}
		for (int z = z0 + 1; z < z1; z++) {
			put(x0, y, z, state);
			put(x1, y, z, state);
		}
	}

	/**
	 * A pitched roof over the box from {@code y}: stairs climb from the two long sides to a ridge of the roof's slabs,
	 * and the two short ends are closed with {@code gableFill}.
	 */
	private void gable(int x0, int x1, int z0, int z1, int y, Roof roof, BlockState gableFill) {
		boolean ridgeAlongX = x1 - x0 >= z1 - z0;
		int width = ridgeAlongX ? z1 - z0 : x1 - x0;
		for (int k = 0; k <= width / 2; k++) {
			int yy = y + k;
			boolean middle = 2 * k == width;
			if (ridgeAlongX) {
				for (int x = x0; x <= x1; x++) {
					put(x, yy, z0 + k, middle ? slab(roof.slab()) : stairs(roof.stairs(), Direction.SOUTH));
					if (!middle)
						put(x, yy, z1 - k, stairs(roof.stairs(), Direction.NORTH));
				}
				for (int z = z0 + k + 1; z <= z1 - k - 1; z++) {
					put(x0 + 1, yy, z, gableFill);
					put(x1 - 1, yy, z, gableFill);
				}
			} else {
				for (int z = z0; z <= z1; z++) {
					put(x0 + k, yy, z, middle ? slab(roof.slab()) : stairs(roof.stairs(), Direction.EAST));
					if (!middle)
						put(x1 - k, yy, z, stairs(roof.stairs(), Direction.WEST));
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

	/** A hipped roof capped with the roof's slabs. */
	private void pyramid(int x0, int x1, int z0, int z1, int y, Roof roof) {
		hip(x0, x1, z0, z1, y, roof.stairs(), slab(roof.slab()));
	}

	/**
	 * A square tower from {@code y} up {@code height} blocks with windows and a spire, in the station's style. One
	 * standing on the ground walls off a part of the rooms beside it, which is lit so monsters do not spawn there.
	 */
	private void tower(int x0, int x1, int z0, int z1, int y, int height, boolean onGround) {
		int top = y + height;
		if (onGround)
			for (int x = x0; x <= x1; x++)
				for (int z = z0; z <= z1; z++)
					put(x, y, z, x == x0 || x == x1 || z == z0 || z == z1 ? st.walls().base() : floor(x, y, z));
		for (int x = x0; x <= x1; x++)
			for (int z = z0; z <= z1; z++) {
				boolean side = x == x0 || x == x1 || z == z0 || z == z1;
				for (int yy = y + 1; yy <= top; yy++)
					if (side)
						put(x, yy, z, (x == x0 || x == x1) && (z == z0 || z == z1) ? st.walls().trim()
							: st.walls().wall());
			}
		int mx = (x0 + x1) / 2;
		int mz = (z0 + z1) / 2;
		for (int yy = top - 4; yy <= top - 2; yy++) {
			put(mx, yy, z0, st.walls().window());
			put(mx, yy, z1, st.walls().window());
			put(x0, yy, mz, st.walls().window());
			put(x1, yy, mz, st.walls().window());
		}
		hip(x0 - 1, x1 + 1, z0 - 1, z1 + 1, top + 1, st.roof().stairs(), st.roof().block());
		put(mx, top + 1 + (x1 - x0 + 2) / 2 + 1, mz, Blocks.LIGHTNING_ROD.defaultBlockState());
		if (onGround)
			for (int yy = y + 1; yy < top; yy += 6)
				for (int[] spot : new int[][] { { x0 + 1, z0 + 1 }, { x1 - 1, z0 + 1 }, { x0 + 1, z1 - 1 },
					{ x1 - 1, z1 - 1 }, { mx, mz } })
					light(spot[0], yy, spot[1]);
	}

	/** An invisible light source in an empty space. */
	private void light(int x, int y, int z) {
		if (out.contains(x, y, z) && out.get(x, y, z).isAir())
			out.set(x, y, z, Blocks.LIGHT.defaultBlockState());
	}

	/** Windows set into a wall along x at {@code z}, every {@code step} blocks. */
	private void windowsX(int x0, int x1, int z, int y0, int y1, int step, BlockState pane) {
		for (int x = x0; x <= x1; x += step)
			for (int yy = y0; yy <= y1; yy++)
				put(x, yy, z, pane);
	}

	/** A lamp post in the style: a three-block post with a lamp on top; a weathered one ends where it broke. */
	private void lamp(int x, int y, int z) {
		for (int yy = y; yy <= y + 2; yy++) {
			put(x, yy, z, st.dress().lampPost());
			if (out.contains(x, yy, z) && out.get(x, yy, z).isAir())
				return;
		}
		put(x, y + 3, z, st.dress().lampHead());
	}

	/** A ladder on the block behind it; left out where weathering took that block away. */
	private void ladder(int x, int y, int z, Direction facing) {
		if (supported(x, y, z, facing.getOpposite()))
			put(x, y, z, Blocks.LADDER.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, facing));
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
	 * it spans the platform, so it hangs above the loading gauge of the tracks at the platform edges, two rows high
	 * where the shed's roof leaves room and one row where it comes down low.
	 */
	private void trackBoards(Hub hub, List<HubPlan.StationSpot> stations, int x, Shed shed) {
		for (HubPlan.StationSpot spot : stations) {
			int middle = spot.z() - Integer.signum(spot.targetDz());
			int bottom = spot.y() + TrackBuilder.CLEARANCE + 1;
			int height = shed.above(middle - 1, middle + 1, bottom + 1) ? 2 : 1;
			BlockPos board = new BlockPos(x, bottom + height - 1, middle + 1);
			board(board, Direction.EAST, 3, height, "Track " + spot.name().substring(hub.name().length()).trim());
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
		Block block = st.wood().wallSign();
		put(x, y, z, block.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, facing));
		if (!out.contains(x, y, z) || !out.get(x, y, z).is(block))
			return;
		boolean light = st.wood().lightText();
		CompoundTag tag = new CompoundTag();
		tag.putString("id", "minecraft:sign");
		tag.put("front_text", signText(lines, light));
		tag.put("back_text", signText(new String[0], light));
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

	/** A wall banner in the station's colours and design. */
	private void banner(int x, int y, int z, Direction facing) {
		if (!supported(x, y, z, facing.getOpposite()))
			return;
		Block block = st.dress().banner();
		put(x, y, z, block.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, facing));
		if (!out.contains(x, y, z) || !out.get(x, y, z).is(block))
			return;
		ListTag patterns = new ListTag();
		for (StationStyle.BannerLayer layer : st.dress().bannerLayers()) {
			CompoundTag tag = new CompoundTag();
			tag.putString("pattern", layer.pattern());
			tag.putString("color", layer.color());
			patterns.add(tag);
		}
		CompoundTag tag = new CompoundTag();
		tag.putString("id", "minecraft:banner");
		tag.put("patterns", patterns);
		out.setBlockEntity(new BlockPos(x, y, z), tag);
	}

	private void seat(int x, int y, int z) {
		put(x, y, z, st.dress().seat().defaultBlockState());
	}

	private void bin(int x, int y, int z) {
		put(x, y, z, Blocks.CAULDRON.defaultBlockState());
	}

	private void pot(int x, int y, int z, int k) {
		List<Block> pots = st.garden().pots();
		put(x, y, z, pots.get(Math.floorMod(k, pots.size())).defaultBlockState());
	}

	/** A raised bed of the style's soil and flowers along x at {@code z}; no flower where the soil has gone. */
	private void flowerBed(int x0, int x1, int z, int y) {
		for (int x = x0; x <= x1; x++) {
			put(x, y, z, st.garden().soil());
			if (out.contains(x, y, z) && !out.get(x, y, z).isAir())
				put(x, y + 1, z, pick(x, y, z, 13, st.garden().flowers()).defaultBlockState());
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
		put(x, y, z, st.wood().fence().defaultBlockState());
		put(x, y + 1, z, st.wood().pressurePlate().defaultBlockState());
	}

	/** A chair beside a table: stairs with their back away from it. */
	private void chair(int x, int y, int z, Direction toTable) {
		put(x, y, z, stairs(st.wood().stairs(), toTable.getOpposite()));
	}

	/** A counter along x at {@code z} with glazed ticket windows and a board, served from the far side. */
	private void ticketCounter(int x0, int x1, int z, int y, Direction facing) {
		for (int x = x0; x <= x1; x++) {
			put(x, y + 1, z, st.wood().planks().defaultBlockState());
			if ((x - x0) % 2 == 0)
				put(x, y + 2, z, Blocks.GLASS_PANE.defaultBlockState());
			else
				put(x, y + 2, z, AIR);
			put(x, y + 3, z, st.walls().trim());
		}
		sign((x0 + x1) / 2, y + 3, z + facing.getStepZ(), facing, "", "Tickets", "", "");
	}

	/** A stall facing north under an awning: a newsstand with shelves, or a café counter with barrels. */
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
				put(x + dx, y + 3, z + dz, slab(st.roof().slab()));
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

	/** The style of the biome at a building along a route, for its wood and masonry. */
	private StationStyle localStyle(int x, int y, int z) {
		return StationStyle.pick(biomes.at(x, y, z), mix(seed ^ BlockPos.asLong(x, y, z)), false);
	}

	void hut(Route.Hut hut) {
		Dir f = hut.facing();
		Dir s = f.rotate(2);
		int y = hut.y();
		st = localStyle(hut.x(), y, hut.z());
		Wood wood = st.wood();
		int kind = (int) (hash(hut.x(), y, hut.z(), 21) * HUT_WALLS.length);
		BlockState wallBlock = HUT_WALLS[kind].defaultBlockState();
		BlockState roof = slab(HUT_ROOFS[(kind + (int) (hash(hut.x(), y, hut.z(), 22) * 2)) % HUT_ROOFS.length]);
		for (int u = -2; u <= 2; u++)
			for (int v = -2; v <= 2; v++) {
				int x = hut.x() + u * s.dx + v * f.dx;
				int z = hut.z() + u * s.dz + v * f.dz;
				foundation(x, y - 1, z, st.walls().base(), 12);
				put(x, y - 1, z, wood.planks().defaultBlockState());
				boolean wall = Math.abs(u) == 2 || Math.abs(v) == 2;
				boolean corner = Math.abs(u) == 2 && Math.abs(v) == 2;
				for (int yy = y; yy <= y + 6; yy++) {
					BlockState state = AIR;
					if (yy <= y + 2 && wall)
						state = corner ? log(wood.strippedLog()) : wallBlock;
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
				put(hut.x() - s.dx - f.dx, yy, hut.z() - s.dz - f.dz, st.walls().base());
		}
		if (kind >= 2 && out.contains(hut.x() + 3 * f.dx + s.dx, y, hut.z() + 3 * f.dz + s.dz)
			&& out.get(hut.x() + 3 * f.dx + s.dx, y, hut.z() + 3 * f.dz + s.dz).isAir()
			&& ChunkWriter.isGround(out.get(hut.x() + 3 * f.dx + s.dx, y - 1, hut.z() + 3 * f.dz + s.dz)))
			put(hut.x() + 3 * f.dx + s.dx, y, hut.z() + 3 * f.dz + s.dz, Blocks.WATER_CAULDRON.defaultBlockState()
				.setValue(BlockStateProperties.LEVEL_CAULDRON, 3));
		lots.snow(hut.x() - Route.Hut.HALF - 1, hut.z() - Route.Hut.HALF - 1, hut.x() + Route.Hut.HALF + 1,
			hut.z() + Route.Hut.HALF + 1);
	}

	void ruin(Route.Ruin ruin) {
		decay = 1;
		Dir f = ruin.facing();
		Dir s = f.rotate(2);
		int a = ruin.halfAlong();
		int c = ruin.halfAcross();
		int y = ruin.y();
		st = localStyle(ruin.x(), y, ruin.z());
		Wood wood = st.wood();
		Block[] walls = ruin.large() ? LARGE_RUIN_WALLS : RUIN_WALLS;
		BlockState wallBlock = walls[(int) (hash(ruin.x(), y, ruin.z(), 23) * walls.length)].defaultBlockState();
		int height = ruin.large() ? 5 : 3;
		for (int u = -a; u <= a; u++)
			for (int v = -c; v <= c; v++) {
				int x = ruin.x() + u * s.dx + v * f.dx;
				int z = ruin.z() + u * s.dz + v * f.dz;
				foundation(x, y - 1, z, st.walls().base(), 12);
				put(x, y - 1, z, ruin.large() ? Blocks.STONE_BRICKS.defaultBlockState()
					: wood.planks().defaultBlockState());
				boolean wall = Math.abs(u) == a || Math.abs(v) == c;
				boolean corner = Math.abs(u) == a && Math.abs(v) == c;
				for (int yy = y; yy <= y + height + 3; yy++) {
					BlockState state = AIR;
					if (yy < y + height && wall)
						state = corner ? log(wood.strippedLog()) : wallBlock;
					else if (yy == y + height)
						state = slab(wood.slab());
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
					ABANDONED_LOOT);
		int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
		for (int u : new int[] { -a, a })
			for (int v : new int[] { -c, c }) {
				minX = Math.min(minX, ruin.x() + u * s.dx + v * f.dx);
				maxX = Math.max(maxX, ruin.x() + u * s.dx + v * f.dx);
				minZ = Math.min(minZ, ruin.z() + u * s.dz + v * f.dz);
				maxZ = Math.max(maxZ, ruin.z() + u * s.dz + v * f.dz);
			}
		cobwebs(minX + 1, maxX - 1, y, y + height - 1, minZ + 1, maxZ - 1);
		lots.snow(minX - 1, minZ - 1, maxX + 1, maxZ + 1);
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

	/** A door in the style's wood; a weathered doorway may have lost it, and has where its sill is gone. */
	private void door(int x, int y, int z, Direction facing) {
		if (decay > 0 && (chance(x, y, z, 5, 0.5 * decay) || out.contains(x, y, z) && out.get(x, y - 1, z).isAir())) {
			put(x, y, z, AIR);
			put(x, y + 1, z, AIR);
			return;
		}
		BlockState lower = st.wood().door().defaultBlockState().setValue(DoorBlock.FACING, facing);
		out.set(x, y, z, lower.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
		out.set(x, y + 1, z, lower.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
	}

	private void lantern(int x, int y, int z) {
		if (supported(x, y, z, Direction.UP))
			put(x, y, z, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
	}

	/**
	 * Whether something to hang from is there. Only weathering removes supports, so intact buildings always are; a
	 * weathered one is told from the roll that takes blocks away, which is the same in every chunk, so a support in
	 * the next chunk need not be read: where the roll would take away any kind of block, nothing hangs.
	 */
	private boolean supported(int x, int y, int z, Direction towards) {
		if (decay <= 0)
			return true;
		int sx = x + towards.getStepX(), sy = y + towards.getStepY(), sz = z + towards.getStepZ();
		return !lost(sx, sy, sz, STRUCTURE_LOSS) && (!out.contains(sx, sy, sz) || !out.get(sx, sy, sz).isAir());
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

	/** Missing and aged blocks, decided per position from the world seed so every chunk agrees. */
	private BlockState weather(int x, int y, int z, BlockState state) {
		if (state.isAir())
			return state;
		if (lost(x, y, z, fragility(state)))
			return AIR;
		Aging aging = Aging.TABLE.get(state.getBlock());
		if (aging == null || !chance(x, y, z, 2, aging.share()))
			return state;
		return pick(x, y, z, 3, aging.into()).withPropertiesOf(state);
	}

	/** Whether weathering takes the block at a position away, where it takes this share of the blocks of its kind. */
	private boolean lost(int x, int y, int z, double share) {
		return chance(x, y, z, 1, share * decay);
	}

	/**
	 * Share of the blocks of this kind that weathering takes away: glass and lamps break first, wood before stone.
	 * Nothing that could carry a sign, a banner, a lantern or a ladder goes more often than {@link #STRUCTURE_LOSS}.
	 */
	private static double fragility(BlockState state) {
		Block block = state.getBlock();
		if (block instanceof LanternBlock || block instanceof TransparentBlock || state.is(Tags.Blocks.GLASS_PANES))
			return 0.75;
		if (block instanceof SlabBlock || block instanceof StairBlock || state.is(BlockTags.PLANKS))
			return STRUCTURE_LOSS;
		return 0.15;
	}

	/** How weathering ages a block: this share of them turn into one of {@code into}, keeping their shape. */
	private record Aging(double share, List<Block> into) {

		static final Map<Block, Aging> TABLE = table();

		private static Map<Block, Aging> table() {
			Map<Block, Aging> table = new HashMap<>();
			table.put(Blocks.STONE_BRICKS, new Aging(0.6, List.of(Blocks.MOSSY_STONE_BRICKS, Blocks.CRACKED_STONE_BRICKS)));
			table.put(Blocks.STONE_BRICK_SLAB, new Aging(0.4, List.of(Blocks.MOSSY_STONE_BRICK_SLAB)));
			table.put(Blocks.STONE_BRICK_STAIRS, new Aging(0.4, List.of(Blocks.MOSSY_STONE_BRICK_STAIRS)));
			table.put(Blocks.STONE_BRICK_WALL, new Aging(0.4, List.of(Blocks.MOSSY_STONE_BRICK_WALL)));
			table.put(Blocks.COBBLESTONE, new Aging(0.4, List.of(Blocks.MOSSY_COBBLESTONE)));
			table.put(Blocks.COBBLESTONE_SLAB, new Aging(0.4, List.of(Blocks.MOSSY_COBBLESTONE_SLAB)));
			table.put(Blocks.COBBLESTONE_STAIRS, new Aging(0.4, List.of(Blocks.MOSSY_COBBLESTONE_STAIRS)));
			table.put(Blocks.COBBLESTONE_WALL, new Aging(0.4, List.of(Blocks.MOSSY_COBBLESTONE_WALL)));
			table.put(Blocks.POLISHED_ANDESITE, new Aging(0.3, List.of(Blocks.ANDESITE)));
			table.put(Blocks.SMOOTH_STONE, new Aging(0.3, List.of(Blocks.COBBLESTONE)));
			table.put(Blocks.DEEPSLATE_BRICKS, new Aging(0.3, List.of(Blocks.CRACKED_DEEPSLATE_BRICKS)));
			table.put(Blocks.DEEPSLATE_TILES, new Aging(0.3, List.of(Blocks.CRACKED_DEEPSLATE_TILES)));
			table.put(Blocks.POLISHED_BLACKSTONE_BRICKS, new Aging(0.3,
				List.of(Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS)));
			Block rusted = Palette.block("create:weathered_iron_block", Blocks.IRON_BLOCK);
			table.put(Blocks.IRON_BLOCK, new Aging(0.7, List.of(rusted)));
			table.put(Palette.block("create:industrial_iron_block", Blocks.IRON_BLOCK), new Aging(0.7, List.of(rusted)));
			for (String window : new String[] { "window", "window_pane" })
				table.put(Palette.block("create:industrial_iron_" + window, Blocks.GLASS), new Aging(0.6,
					List.of(Palette.block("create:weathered_iron_" + window, Blocks.GLASS))));
			for (String copper : new String[] { "copper_shingles", "copper_shingle_slab", "copper_shingle_stairs",
				"copper_tiles", "copper_tile_slab", "copper_tile_stairs" })
				table.put(Palette.block("create:" + copper, Blocks.COPPER_BLOCK), new Aging(0.8, List.of(
					Palette.block("create:weathered_" + copper, Blocks.WEATHERED_COPPER),
					Palette.block("create:oxidized_" + copper, Blocks.OXIDIZED_COPPER))));
			return Map.copyOf(table);
		}
	}

	/** One of {@code options}, picked per position. */
	private <T> T pick(int x, int y, int z, int salt, List<T> options) {
		return options.get((int) (hash(x, y, z, salt) * options.size()));
	}

	private boolean chance(int x, int y, int z, int salt, double share) {
		return hash(x, y, z, salt) < share;
	}

	/** One of {@code n} layouts for the hub being built; every salt chooses independently of the others. */
	private int choose(int salt, int n) {
		return (int) Math.floorMod(mix(hubSeed + salt * 0x9E3779B97F4A7C15L), (long) n);
	}

	private double hash(int x, int y, int z, int salt) {
		return hash(seed, x, y, z, salt);
	}

	/** A number in [0, 1) from the world seed and a position, the same in every chunk. */
	static double hash(long seed, int x, int y, int z, int salt) {
		long h = mix(seed * 0x9E3779B97F4A7C15L + BlockPos.asLong(x, y, z) + salt * 0xC2B2AE3D27D4EB4FL);
		return (h >>> 11) * 0x1.0p-53;
	}

	private static long mix(long h) {
		h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
		h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
		return h ^ (h >>> 31);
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
