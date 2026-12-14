package cz.brunty.railgen.runtime;

import java.util.List;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.nbt.CompoundTag;

/**
 * Stored on every chunk that received generated track, and saved with the chunk itself so it can never disagree
 * with the blocks.
 *
 * @param starts     track blocks from which Create's graph is built, one per piece of track in the chunk
 * @param propagated whether the graph has been built from this chunk's track
 * @param gauge      columns of the cleared loading gauge, see {@link #gaugeColumn}, swept once more when the chunk
 *                   is first loaded because neighbouring chunks may still grow trees into it
 * @param stations   station blocks with the names the plan gives them; kept, because Create holds a station's name
 *                   only in its graph and a station that joins the graph anew has lost it
 * @param track      every track block of the chunk as generated ({@code pos}, {@code state} and the block entity data
 *                   {@code be} where it has some), restored when the chunk is first loaded if a neighbouring chunk's
 *                   features, generated later, built over it
 */
public record RailChunkData(List<Long> starts, boolean propagated, List<Integer> gauge, List<Station> stations,
	List<CompoundTag> track) {

	/** Key of the attachment in saved chunk data, read directly from disk for unloaded chunks. */
	public static final String PROPAGATED = "propagated";

	public record Station(long pos, String name) {
		static final Codec<Station> CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.LONG.fieldOf("pos").forGetter(Station::pos),
			Codec.STRING.fieldOf("name").forGetter(Station::name)
		).apply(i, Station::new));
	}

	public static final RailChunkData EMPTY = new RailChunkData(List.of(), false, List.of(), List.of(), List.of());

	public static final Codec<RailChunkData> CODEC = RecordCodecBuilder.create(i -> i.group(
		Codec.LONG.listOf().fieldOf("starts").forGetter(RailChunkData::starts),
		Codec.BOOL.fieldOf(PROPAGATED).forGetter(RailChunkData::propagated),
		Codec.INT.listOf().optionalFieldOf("gauge", List.of()).forGetter(RailChunkData::gauge),
		Station.CODEC.listOf().optionalFieldOf("stations", List.of()).forGetter(RailChunkData::stations),
		CompoundTag.CODEC.listOf().optionalFieldOf("track", List.of()).forGetter(RailChunkData::track)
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

	public RailChunkData withPropagated() {
		return new RailChunkData(starts, true, List.of(), stations, List.of());
	}

	public RailChunkData withoutStation(long pos) {
		return new RailChunkData(starts, propagated, gauge, stations.stream().filter(s -> s.pos() != pos).toList(), track);
	}
}
