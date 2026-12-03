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

	public static void open(OpenMap payload) {
		Minecraft.getInstance().setScreen(new RailwayMapScreen(payload.x() + 0.5, payload.z() + 0.5,
			payload.select().isEmpty() ? null : payload.select()));
	}
}
