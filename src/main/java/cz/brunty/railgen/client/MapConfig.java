package cz.brunty.railgen.client;

import net.neoforged.neoforge.common.ModConfigSpec;

/** The map's settings on this computer: {@code config/create_railgen-client.toml}, also under Mods → Config in game. */
final class MapConfig {

	static final ModConfigSpec SPEC;
	static final ModConfigSpec.BooleanValue SHOW_LAND;
	static final ModConfigSpec.BooleanValue RECORD_LAND;
	static final ModConfigSpec.IntValue ZOOM;

	static {
		ModConfigSpec.Builder b = new ModConfigSpec.Builder();
		b.comment("The railway map, opened with N or /railgen map.").push("map");
		SHOW_LAND = b.comment("Whether the sketch of the land you have seen lies under the network; T on the map switches it.")
			.define("showLand", true);
		RECORD_LAND = b.comment("Whether the land around you is sketched while you play, for the map, into",
			"create_railgen/terrain/ of the game folder. Off, the map shows only what was sketched before.")
			.define("recordLand", true);
		ZOOM = b.comment("How many blocks across the map shows when it is first opened in a game; afterwards it opens at",
			"the zoom it was left at.").defineInRange("zoom", 2600, 300, 20000);
		b.pop();
		SPEC = b.build();
	}

	private MapConfig() {}
}
