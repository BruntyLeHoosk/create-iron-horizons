package cz.brunty.railgen;

import net.neoforged.neoforge.common.ModConfigSpec;

/** The mod's settings: {@code config/create_railgen-common.toml}, also under Mods → Create: Iron Horizons → Config in game. */
public final class RailgenConfig {

	public static final ModConfigSpec SPEC;
	public static final ModConfigSpec.BooleanValue TRAINS;
	public static final ModConfigSpec.IntValue REGIONAL_TRAINS;
	public static final ModConfigSpec.BooleanValue COLOSSUS;
	public static final ModConfigSpec.IntValue DWELL_SECONDS;

	static {
		ModConfigSpec.Builder b = new ModConfigSpec.Builder();
		b.comment("Trains the mod runs on the network near the world spawn. Each has a line of its own, so they never",
			"meet. The track of a train's line is generated before the train is built. Changes apply while the game runs:",
			"trains are added or taken away within seconds.").push("trains");
		TRAINS = b.comment("Whether the mod runs trains at all; off takes away the trains it made.")
			.define("enabled", true);
		REGIONAL_TRAINS = b.comment("How many regional trains run, each along three stations in a row and back.")
			.defineInRange("regional", 2, 0, 12);
		COLOSSUS = b.comment("Whether the Colossus runs: a huge black and brass express calling at five stations in a row and back.")
			.define("colossus", true);
		DWELL_SECONDS = b.comment("How long the trains wait at each station, in seconds.")
			.defineInRange("dwellSeconds", 15, 3, 600);
		b.pop();
		SPEC = b.build();
	}

	private RailgenConfig() {}
}
