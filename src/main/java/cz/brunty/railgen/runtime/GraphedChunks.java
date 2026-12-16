package cz.brunty.railgen.runtime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * The chunks whose generated track is part of Create's track graph. It is kept in the overworld's data storage
 * beside Create's own graph ({@code create_tracks}), so both are always saved together and agree after a crash too,
 * and a graph walk can tell whether an unloaded chunk is on the graph without reading it from disk.
 *
 * <p>A world that already had generated track before this record existed starts {@linkplain #complete() incomplete}:
 * chunks it does not list may still be on the graph, and the saved chunk has to be asked. There, a chunk whose
 * connections were cut off is listed apart until it joins again, as its saved data says it has joined.
 */
public final class GraphedChunks extends SavedData {

	public static final String ID = "create_railgen_graphed_chunks";
	/**
	 * The version of the planning rules the network follows, kept here too: a world whose own record of it was lost
	 * must not be taken for one of the mod's version 0.1.0, which wrote this record without it.
	 */
	public static final String PLAN_VERSION = "plan_version";
	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");

	private final LongOpenHashSet chunks;
	private boolean complete;
	private final LongOpenHashSet rejoin;
	private int planVersion;

	private GraphedChunks(LongOpenHashSet chunks, boolean complete, LongOpenHashSet rejoin, int planVersion) {
		this.chunks = chunks;
		this.complete = complete;
		this.rejoin = rejoin;
		this.planVersion = planVersion;
	}

	/**
	 * This level's record; created complete only for a world that has not run yet, before any of its track can have
	 * joined the graph. Called first when the level loads.
	 */
	static GraphedChunks of(ServerLevel level) {
		return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(() -> {
			boolean fresh = level.getGameTime() == 0;
			LOGGER.info(fresh ? "Recording which chunks join Create's track graph from the start of this world"
				: "Recording which chunks join Create's track graph; track generated before is checked on disk once");
			return new GraphedChunks(new LongOpenHashSet(), fresh, new LongOpenHashSet(), 0);
		}, GraphedChunks::load), ID);
	}

	static GraphedChunks load(CompoundTag tag, HolderLookup.Provider registries) {
		return new GraphedChunks(new LongOpenHashSet(tag.getLongArray("chunks")), tag.getBoolean("complete"),
			new LongOpenHashSet(tag.getLongArray("rejoin")), tag.getInt(PLAN_VERSION));
	}

	/** Keeps the version of the planning rules the level's network follows. */
	public static void notePlanVersion(ServerLevel level, int version) {
		GraphedChunks record = of(level);
		if (record.planVersion != version) {
			record.planVersion = version;
			record.setDirty();
		}
	}

	@Override
	public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
		tag.putLongArray("chunks", chunks.toLongArray());
		tag.putBoolean("complete", complete);
		tag.putLongArray("rejoin", rejoin.toLongArray());
		if (planVersion > 0)
			tag.putInt(PLAN_VERSION, planVersion);
		return tag;
	}

	boolean contains(long chunk) {
		return chunks.contains(chunk);
	}

	void add(long chunk) {
		if (chunks.add(chunk) | rejoin.remove(chunk))
			setDirty();
	}

	/** Whether any chunk is listed. */
	boolean listsAny() {
		return !chunks.isEmpty();
	}

	/** The chunk's connections to its neighbours were cut off: it counts as off the graph until it joins again. */
	void cut(long chunk) {
		chunks.remove(chunk);
		if (!complete)
			rejoin.add(chunk);
		setDirty();
	}

	/** Whether the chunk was cut off and has to join again, whatever its saved data says. */
	boolean mustRejoin(long chunk) {
		return rejoin.contains(chunk);
	}

	/** Whether every chunk on the graph is listed, so a chunk that is not listed is certainly not on it. */
	boolean complete() {
		return complete;
	}

	/**
	 * Empties the record and returns what it listed. Every chunk then counts as off the graph, whatever its saved
	 * data says, so the record is complete from here on.
	 */
	long[] forget() {
		long[] listed = chunks.toLongArray();
		chunks.clear();
		rejoin.clear();
		complete = true;
		setDirty();
		return listed;
	}

	/** The number of chunks listed and whether the list is complete, for a status report. */
	public static String describe(ServerLevel level) {
		GraphedChunks record = of(level);
		return record.chunks.size() + (record.complete ? "" : "+");
	}
}
