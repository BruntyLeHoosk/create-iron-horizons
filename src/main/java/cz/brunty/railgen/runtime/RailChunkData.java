package cz.brunty.railgen.runtime;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import cz.brunty.railgen.plan.HubPlan;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Stored on every chunk that received generated track, and saved with the chunk itself so it can never disagree
 * with the blocks. A chunk that received only works beside the gauge holds it until it is first loaded.
 *
 * @param starts     track blocks from which Create's graph is built, one per piece of track in the chunk
 * @param propagated whether the graph has been built from this chunk's track
 * @param gauge      columns of the cleared loading gauge, see {@link #gaugeColumn}, swept once more when the chunk
 *                   is first loaded because neighbouring chunks may still grow trees into it
 * @param stations   station blocks with the names the plan gives them; kept, because Create holds a station's name
 *                   only in its graph and a station that joins the graph anew has lost it. Version 0.1.0 dropped a
 *                   station once it was named; such stations are looked up in the plan again
 * @param track      every track block of the chunk as generated ({@code pos}, {@code state} and the block entity data
 *                   {@code be} where it has some), restored when the chunk is first loaded if a neighbouring chunk's
 *                   features, generated later, built over it
 * @param works      every block the generator built in the columns of the formation (the bed with its cess, a
 *                   bridge's deck with its railing, a tunnel) that blocks motion and has no block entity, but for
 *                   gravel and sand it laid over a hollow; put back when the chunk is first loaded where a
 *                   neighbouring chunk, generated later, carved it away: with a lake, or with the hollow around a
 *                   ruined portal, which is built whole from the chunk of its middle
 */
public record RailChunkData(List<Long> starts, boolean propagated, List<Integer> gauge, List<Station> stations,
	List<CompoundTag> track, Works works) {

	/** Key of the attachment in saved chunk data, read directly from disk for unloaded chunks. */
	public static final String PROPAGATED = "propagated";

	public record Station(long pos, String name) {
		static final Codec<Station> CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.LONG.fieldOf("pos").forGetter(Station::pos),
			Codec.STRING.fieldOf("name").forGetter(Station::name)
		).apply(i, Station::new));
	}

	/**
	 * Blocks of a chunk as generated: their states, as {@link NbtUtils} writes them, and the runs of blocks of one
	 * state up a column, see {@link RailChunkData#run}, those of a column from the bottom up.
	 */
	public record Works(List<CompoundTag> states, LongList runs) {

		public static final Works NONE = new Works(List.of(), LongList.of());

		static final Codec<Works> CODEC = RecordCodecBuilder.create(i -> i.group(
			CompoundTag.CODEC.listOf().fieldOf("states").forGetter(Works::states),
			Codec.LONG_STREAM.<LongList>xmap(runs -> LongArrayList.wrap(runs.toArray()), LongList::longStream)
				.fieldOf("runs").forGetter(Works::runs)
		).apply(i, Works::new));

		/** The states, in their order; air for the block of a mod that is gone. */
		public List<BlockState> blockStates() {
			return states.stream().map(state -> NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), state))
				.toList();
		}

		/** Packs the blocks of a chunk, each at its {@link RailChunkData#cell}. */
		public static Works of(Int2ObjectMap<BlockState> blocks) {
			int[] cells = blocks.keySet().toIntArray();
			Arrays.sort(cells);
			List<CompoundTag> states = new ArrayList<>();
			Map<BlockState, Integer> indices = new IdentityHashMap<>();
			LongList runs = new LongArrayList();
			int from = 0;
			while (from < cells.length) {
				BlockState state = blocks.get(cells[from]);
				int to = from + 1;
				// the cell after the top of a column is the bottom of the next
				while (to < cells.length && cells[to] == cells[to - 1] + 1 && cellY(cells[to]) > cellY(cells[from])
					&& blocks.get(cells[to]) == state)
					to++;
				Integer index = indices.get(state);
				if (index == null) {
					index = states.size();
					indices.put(state, index);
					states.add(NbtUtils.writeBlockState(state));
				}
				runs.add(run(cells[from], to - from, index));
				from = to;
			}
			return new Works(List.copyOf(states), runs);
		}
	}

	public static final RailChunkData EMPTY = new RailChunkData(List.of(), false, List.of(), List.of(), List.of(),
		Works.NONE);

	public static final Codec<RailChunkData> CODEC = RecordCodecBuilder.create(i -> i.group(
		Codec.LONG.listOf().fieldOf("starts").forGetter(RailChunkData::starts),
		Codec.BOOL.fieldOf(PROPAGATED).forGetter(RailChunkData::propagated),
		Codec.INT.listOf().optionalFieldOf("gauge", List.of()).forGetter(RailChunkData::gauge),
		Station.CODEC.listOf().optionalFieldOf("stations", List.of()).forGetter(RailChunkData::stations),
		CompoundTag.CODEC.listOf().optionalFieldOf("track", List.of()).forGetter(RailChunkData::track),
		Works.CODEC.optionalFieldOf("works", Works.NONE).forGetter(RailChunkData::works)
	).apply(i, RailChunkData::new));

	/** Packs a column (local x and z in 0..15), the bottom of the track there and the cleared height above it. */
	public static int gaugeColumn(int localX, int localZ, int y, int height) {
		return localX | (localZ << 4) | (height << 8) | ((y + 4096) << 12);
	}

	public static int gaugeX(int column) {
		return column & 15;
	}

	public static int gaugeZ(int column) {
		return (column >> 4) & 15;
	}

	public static int gaugeHeight(int column) {
		return (column >> 8) & 15;
	}

	public static int gaugeY(int column) {
		return (column >>> 12) - 4096;
	}

	private static final int CELL_Y = 12;
	private static final int Y_OFFSET = 1 << CELL_Y - 1;
	private static final int RUN_LENGTH = 20;
	private static final int RUN_STATE = 32;

	/** Packs a block of a chunk (local x and z in 0..15), so that cells count up a column. */
	public static int cell(int localX, int localZ, int y) {
		return (localX | (localZ << 4)) << CELL_Y | (y + Y_OFFSET);
	}

	public static int cellX(int cell) {
		return cell >> CELL_Y & 15;
	}

	public static int cellZ(int cell) {
		return cell >> CELL_Y + 4 & 15;
	}

	public static int cellY(int cell) {
		return (cell & (1 << CELL_Y) - 1) - Y_OFFSET;
	}

	/** Packs a run of blocks up a column from a cell, with the index of their state in {@link Works#states}. */
	static long run(int cell, int length, int state) {
		return cell | (long) (length - 1) << RUN_LENGTH | (long) state << RUN_STATE;
	}

	public static int runX(long run) {
		return cellX((int) run);
	}

	public static int runZ(long run) {
		return cellZ((int) run);
	}

	/** The lowest block of a run. */
	public static int runY(long run) {
		return cellY((int) run);
	}

	public static int runLength(long run) {
		return ((int) (run >> RUN_LENGTH) & (1 << RUN_STATE - RUN_LENGTH) - 1) + 1;
	}

	public static int runState(long run) {
		return (int) (run >>> RUN_STATE);
	}

	/** Whether the chunk holds nothing of the network but works to put back: no track, no gauge and no station. */
	public boolean onlyWorks() {
		return starts.isEmpty() && track.isEmpty() && gauge.isEmpty() && stations.isEmpty() && !works.runs().isEmpty();
	}

	public RailChunkData withPropagated() {
		return new RailChunkData(starts, true, List.of(), stations, List.of(), Works.NONE);
	}

	public RailChunkData withoutStation(long pos) {
		return new RailChunkData(starts, propagated, gauge, stations.stream().filter(s -> s.pos() != pos).toList(), track,
			works);
	}

	/** This data with those of {@code more} that it does not list yet; itself if it lists them all. */
	public RailChunkData withStations(List<Station> more) {
		List<Station> all = new ArrayList<>(stations);
		for (Station station : more)
			if (all.stream().noneMatch(s -> s.pos() == station.pos()))
				all.add(station);
		return all.size() == stations.size() ? this
			: new RailChunkData(starts, propagated, gauge, List.copyOf(all), track, works);
	}

	/** The stations of the hub, for trains bound either way, that stand in chunk (chunkX, chunkZ). */
	public static List<Station> stationsIn(HubPlan hub, int chunkX, int chunkZ) {
		List<Station> found = new ArrayList<>();
		for (HubPlan.StationSpot station : hub.stations())
			for (HubPlan.StationSpot spot : station.bothWays())
				if (spot.x() >> 4 == chunkX && spot.z() >> 4 == chunkZ)
					found.add(new Station(BlockPos.asLong(spot.x(), spot.y(), spot.z()), spot.name()));
		return found;
	}
}
