package cz.brunty.railgen.trains;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** The trains the mod runs, kept in the overworld's data storage beside Create's own record of all trains. */
public final class TrainRecords extends SavedData {

	public static final String ID = "create_railgen_trains";

	/**
	 * A train of the mod: Create's id for it, {@code number} 0 for the Colossus, the names of the stations it calls
	 * at in turn, the cells of their hubs, and the stop it waits at, in seconds, as its schedule was last written.
	 */
	public record Entry(UUID train, int number, List<String> stops, long[] cells, int dwell) {
		public boolean colossus() {
			return number == 0;
		}

		Entry withDwell(int seconds) {
			return new Entry(train, number, stops, cells, seconds);
		}
	}

	private final List<Entry> entries;

	private TrainRecords(List<Entry> entries) {
		this.entries = entries;
	}

	public static TrainRecords of(ServerLevel level) {
		return level.getServer().overworld().getDataStorage()
			.computeIfAbsent(new SavedData.Factory<>(() -> new TrainRecords(new ArrayList<>()), TrainRecords::load), ID);
	}

	private static TrainRecords load(CompoundTag tag, HolderLookup.Provider registries) {
		List<Entry> entries = new ArrayList<>();
		for (Tag t : tag.getList("trains", Tag.TAG_COMPOUND)) {
			CompoundTag c = (CompoundTag) t;
			List<String> stops = new ArrayList<>();
			for (Tag s : c.getList("stops", Tag.TAG_STRING))
				stops.add(s.getAsString());
			entries.add(new Entry(c.getUUID("train"), c.getInt("number"), List.copyOf(stops), c.getLongArray("cells"),
				c.getInt("dwell")));
		}
		return new TrainRecords(entries);
	}

	@Override
	public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
		ListTag list = new ListTag();
		for (Entry e : entries) {
			CompoundTag c = new CompoundTag();
			c.putUUID("train", e.train());
			c.putInt("number", e.number());
			ListTag stops = new ListTag();
			e.stops().forEach(s -> stops.add(StringTag.valueOf(s)));
			c.put("stops", stops);
			c.putLongArray("cells", e.cells());
			c.putInt("dwell", e.dwell());
			list.add(c);
		}
		tag.put("trains", list);
		return tag;
	}

	public List<Entry> entries() {
		return List.copyOf(entries);
	}

	public Entry find(UUID train) {
		for (Entry e : entries)
			if (e.train().equals(train))
				return e;
		return null;
	}

	void add(Entry entry) {
		entries.add(entry);
		setDirty();
	}

	void remove(Entry entry) {
		if (entries.remove(entry))
			setDirty();
	}

	void replace(Entry old, Entry updated) {
		int i = entries.indexOf(old);
		if (i >= 0) {
			entries.set(i, updated);
			setDirty();
		}
	}
}
