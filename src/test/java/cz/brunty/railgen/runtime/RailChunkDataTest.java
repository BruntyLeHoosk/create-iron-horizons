package cz.brunty.railgen.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import cz.brunty.railgen.plan.HubPlan;
import cz.brunty.railgen.plan.NetworkPlan;
import cz.brunty.railgen.plan.PlanRules;
import cz.brunty.railgen.plan.SyntheticTerrain;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;

class RailChunkDataTest {

	@Test
	void everyStationOfAHubIsFoundInItsChunkWithItsName() {
		NetworkPlan plan = new NetworkPlan(12345L, new SyntheticTerrain(24), PlanRules.NEWEST);
		int stations = 0;
		for (int cx = -1; cx <= 1; cx++)
			for (int cz = -1; cz <= 1; cz++) {
				HubPlan hub = plan.hubPlan(cx, cz);
				if (hub == null)
					continue;
				for (HubPlan.StationSpot station : hub.stations())
					for (HubPlan.StationSpot spot : station.bothWays()) {
						List<RailChunkData.Station> found = RailChunkData.stationsIn(hub, spot.x() >> 4, spot.z() >> 4);
						long pos = new BlockPos(spot.x(), spot.y(), spot.z()).asLong();
						assertTrue(found.contains(new RailChunkData.Station(pos, spot.name())), spot.toString());
						stations++;
					}
				int chunkX = (hub.hub().x() >> 4) + 20;
				assertTrue(RailChunkData.stationsIn(hub, chunkX, hub.hub().z() >> 4).isEmpty(), hub.hub().name());
			}
		assertTrue(stations > 0, "no stations near the origin");
	}

	@Test
	void stationsAreAddedOnceAndOnlyWhenMissing() {
		RailChunkData.Station a = new RailChunkData.Station(1, "A");
		RailChunkData.Station b = new RailChunkData.Station(2, "B");
		RailChunkData data = new RailChunkData(List.of(), true, List.of(), List.of(a), List.of(),
			RailChunkData.Works.NONE);
		assertSame(data, data.withStations(List.of(a)));
		RailChunkData with = data.withStations(List.of(b, a, b));
		assertEquals(List.of(a, b), with.stations());
		assertEquals(List.of(a), with.withoutStation(2).stations());
		assertEquals(List.of(b), data.withoutStation(1).withStations(List.of(b)).stations());
	}

	private static final BlockState STONE = Blocks.STONE_BRICKS.defaultBlockState();
	private static final BlockState GRAVEL = Blocks.GRAVEL.defaultBlockState();
	private static final BlockState SLAB = Blocks.ANDESITE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);

	/** The blocks of the runs, as "x y z state", in the order the runs give them. */
	private static List<String> unpacked(RailChunkData.Works works) {
		List<String> blocks = new ArrayList<>();
		List<BlockState> states = works.blockStates();
		for (long run : works.runs()) {
			BlockState state = states.get(RailChunkData.runState(run));
			for (int y = RailChunkData.runY(run); y < RailChunkData.runY(run) + RailChunkData.runLength(run); y++)
				blocks.add(RailChunkData.runX(run) + " " + y + " " + RailChunkData.runZ(run) + " " + state);
		}
		return blocks;
	}

	@Test
	void aRunKeepsItsColumnItsHeightItsLengthAndItsState() {
		for (int[] run : new int[][] { { 0, 0, -2032, 1, 0 }, { 15, 15, 2031, 1, 70000 }, { 7, 9, -2032, 4064, 3 },
			{ 15, 0, 63, 17, 255 }, { 0, 15, -1, 2, 1 } }) {
			long packed = RailChunkData.run(RailChunkData.cell(run[0], run[1], run[2]), run[3], run[4]);
			assertEquals(run[0], RailChunkData.runX(packed));
			assertEquals(run[1], RailChunkData.runZ(packed));
			assertEquals(run[2], RailChunkData.runY(packed));
			assertEquals(run[3], RailChunkData.runLength(packed));
			assertEquals(run[4], RailChunkData.runState(packed));
		}
	}

	@Test
	void blocksOfOneStateUpAColumnArePackedAsOneRunAndColumnsFromTheBottomUp() {
		Int2ObjectMap<BlockState> blocks = new Int2ObjectOpenHashMap<>();
		blocks.put(RailChunkData.cell(3, 5, 64), GRAVEL);
		for (int y = 60; y < 64; y++)
			blocks.put(RailChunkData.cell(3, 5, y), STONE);
		blocks.put(RailChunkData.cell(3, 5, 70), STONE);
		blocks.put(RailChunkData.cell(4, 5, 64), GRAVEL);
		blocks.put(RailChunkData.cell(4, 5, 65), SLAB);
		RailChunkData.Works works = RailChunkData.Works.of(blocks);
		assertEquals(5, works.runs().size());
		assertEquals(3, works.states().size());
		assertEquals(List.of("3 60 5 " + STONE, "3 61 5 " + STONE, "3 62 5 " + STONE, "3 63 5 " + STONE,
			"3 64 5 " + GRAVEL, "3 70 5 " + STONE, "4 64 5 " + GRAVEL, "4 65 5 " + SLAB), unpacked(works));
	}

	/** The top of the world in one column and its bottom in the next are neighbours as cells count, and no run. */
	@Test
	void aRunEndsWithItsColumn() {
		Int2ObjectMap<BlockState> blocks = new Int2ObjectOpenHashMap<>();
		blocks.put(RailChunkData.cell(3, 5, 2047), STONE);
		blocks.put(RailChunkData.cell(4, 5, -2048), STONE);
		assertEquals(List.of("3 2047 5 " + STONE, "4 -2048 5 " + STONE), unpacked(RailChunkData.Works.of(blocks)));
		assertEquals(2, RailChunkData.Works.of(blocks).runs().size());
	}

	@Test
	void theWorksAreSavedWithTheChunkAndAChunkSavedWithoutThemHasNone() {
		Int2ObjectMap<BlockState> blocks = new Int2ObjectOpenHashMap<>();
		for (int y = -3; y < 2; y++)
			blocks.put(RailChunkData.cell(15, 0, y), y < 1 ? STONE : SLAB);
		RailChunkData data = new RailChunkData(List.of(7L), false, List.of(RailChunkData.gaugeColumn(15, 0, 2, 5)),
			List.of(), List.of(), RailChunkData.Works.of(blocks));
		Tag saved = RailChunkData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow();
		assertEquals(data, RailChunkData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow());
		((CompoundTag) saved).remove("works");
		RailChunkData old = RailChunkData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
		assertEquals(RailChunkData.Works.NONE, old.works());
		CompoundTag gone = new CompoundTag();
		gone.putString("Name", "some_mod:block");
		assertEquals(List.of(Blocks.AIR.defaultBlockState(), SLAB), new RailChunkData.Works(List.of(gone, NbtUtils
			.writeBlockState(SLAB)), data.works().runs()).blockStates());
		assertEquals(data.gauge(), old.gauge());
	}

	@Test
	void onlyAChunkWithoutTrackGaugeAndStationsHoldsWorksAlone() {
		Int2ObjectMap<BlockState> blocks = new Int2ObjectOpenHashMap<>();
		blocks.put(RailChunkData.cell(0, 0, 64), STONE);
		RailChunkData.Works works = RailChunkData.Works.of(blocks);
		assertTrue(new RailChunkData(List.of(), false, List.of(), List.of(), List.of(), works).onlyWorks());
		assertFalse(new RailChunkData(List.of(), false, List.of(RailChunkData.gaugeColumn(0, 0, 65, 5)), List.of(),
			List.of(), works).onlyWorks());
		assertFalse(new RailChunkData(List.of(1L), false, List.of(), List.of(), List.of(), works).onlyWorks());
		assertFalse(new RailChunkData(List.of(), false, List.of(), List.of(), List.of(new CompoundTag()), works)
			.onlyWorks());
		assertFalse(new RailChunkData(List.of(), false, List.of(), List.of(new RailChunkData.Station(1, "A")), List.of(),
			works).onlyWorks());
		assertFalse(new RailChunkData(List.of(), false, List.of(RailChunkData.gaugeColumn(0, 0, 65, 5)), List.of(),
			List.of(), works).withPropagated().onlyWorks());
	}
}
