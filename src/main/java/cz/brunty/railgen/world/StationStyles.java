package cz.brunty.railgen.world;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import cz.brunty.railgen.plan.Hub;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;

/** The styles stations are built in, by name, and the style of each station. */
public final class StationStyles {

	private static final Map<String, Supplier<StationStyle>> STYLES = Map.of("brick", StationStyle::brick, "slate",
		StationStyle::slate, "industrial", StationStyle::industrial, "timber", StationStyle::timber, "gothic",
		StationStyle::gothic, "sandstone", StationStyle::sandstone);
	/** Styles the style show put onto the stations of cells, whatever their biome; empty in a game. */
	private static final Map<Long, String> shown = new ConcurrentHashMap<>();

	private StationStyles() {}

	public static List<String> names() {
		return STYLES.keySet().stream().sorted().toList();
	}

	/** Builds the station of a cell in the style of this name, for the style show; chunks generated before keep theirs. */
	public static void show(int cellX, int cellZ, String style) {
		if (!STYLES.containsKey(style))
			throw new IllegalArgumentException("no station style called " + style + ": " + names());
		shown.put(ChunkPos.asLong(cellX, cellZ), style);
	}

	/** The name of the style the station gets from its biome and the world's seed. */
	public static String natural(ServerLevel level, Hub hub) {
		Holder<Biome> biome = Structures.biomes(level).at(hub.x(), hub.y(), hub.z());
		return pick(hub, biome, Structures.hubSeed(level.getSeed(), hub)).name();
	}

	static StationStyle of(Hub hub, Holder<Biome> biome, long hubSeed) {
		String style = shown.get(ChunkPos.asLong(hub.cellX(), hub.cellZ()));
		return style != null ? STYLES.get(style).get() : pick(hub, biome, hubSeed);
	}

	private static StationStyle pick(Hub hub, Holder<Biome> biome, long hubSeed) {
		boolean monumental = hub.kind() == Hub.Kind.GRAND || hub.kind() == Hub.Kind.MEGA;
		return StationStyle.pick(biome, hubSeed, monumental);
	}
}
