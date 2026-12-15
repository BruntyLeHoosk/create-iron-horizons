package cz.brunty.railgen.network;

import cz.brunty.railgen.client.ClientHooks;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * The map's packets. Client handlers call into {@link ClientHooks} only from inside their lambdas, so a dedicated
 * server never loads a client class. They are optional: everything else the mod makes is Create track and vanilla
 * blocks, so players without the mod can join a server with it, and players with it can join servers without it; only
 * the map needs the mod on both sides, and every send checks that the other side has it.
 */
public final class RailgenNetwork {

	private static final String VERSION = "2";

	private RailgenNetwork() {}

	public static void register(RegisterPayloadHandlersEvent event) {
		PayloadRegistrar registrar = event.registrar(VERSION).optional();
		registrar.playToServer(MapRequest.TYPE, MapRequest.CODEC, MapService::onRequest);
		registrar.playToClient(MapStations.TYPE, MapStations.CODEC, (payload, context) -> ClientHooks.stations(payload));
		registrar.playToClient(MapRoute.TYPE, MapRoute.CODEC, (payload, context) -> ClientHooks.route(payload));
		registrar.playToServer(MapTrainsRequest.TYPE, MapTrainsRequest.CODEC, MapService::onTrainsRequest);
		registrar.playToClient(MapTrains.TYPE, MapTrains.CODEC, (payload, context) -> ClientHooks.trains(payload));
		registrar.playToClient(OpenMap.TYPE, OpenMap.CODEC, (payload, context) -> ClientHooks.open(payload));
	}
}
