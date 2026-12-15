package cz.brunty.railgen.client;

import cz.brunty.railgen.network.MapRoute;
import cz.brunty.railgen.network.MapStations;
import cz.brunty.railgen.network.MapTrains;
import cz.brunty.railgen.network.OpenMap;
import net.minecraft.client.Minecraft;

/** Where the map's packets arrive on the client; called only from the client's packet handlers. */
public final class ClientHooks {

	private ClientHooks() {}

	public static void stations(MapStations payload) {
		ClientMapData.accept(payload);
	}

	public static void route(MapRoute payload) {
		ClientMapData.accept(payload);
	}

	public static void trains(MapTrains payload) {
		ClientTrainData.accept(payload);
	}

	/** Opens the map, or moves the open one, so a journey being picked there goes on with the station found. */
	public static void open(OpenMap payload) {
		Minecraft minecraft = Minecraft.getInstance();
		String select = payload.select().isEmpty() ? null : payload.select();
		if (minecraft.screen instanceof RailwayMapScreen map)
			map.jumpTo(payload.x() + 0.5, payload.z() + 0.5, select);
		else
			minecraft.setScreen(new RailwayMapScreen(payload.x() + 0.5, payload.z() + 0.5, select));
	}
}
