package cz.brunty.railgen.client;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import cz.brunty.railgen.network.MapTrains;
import cz.brunty.railgen.network.MapTrainsRequest;
import net.minecraft.Util;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The trains the map shows. The map asks for them a few times a second and draws each between where it was and
 * where it is now, so the trains glide instead of jumping.
 */
final class ClientTrainData {

	static final long INTERVAL_MS = 250;

	private static List<MapTrains.Train> trains = List.of();
	private static Map<UUID, float[]> previous = Map.of();
	private static long receivedAt;
	private static long requestedAt;

	private ClientTrainData() {}

	static void request() {
		long now = Util.getMillis();
		if (now - requestedAt < INTERVAL_MS || !ClientMapData.serverHasMap())
			return;
		requestedAt = now;
		PacketDistributor.sendToServer(MapTrainsRequest.INSTANCE);
	}

	static void accept(MapTrains payload) {
		Map<UUID, float[]> before = new HashMap<>();
		long now = Util.getMillis();
		for (MapTrains.Train t : trains)
			before.put(t.id(), points(t, now));
		previous = before;
		trains = payload.trains();
		receivedAt = now;
	}

	static List<MapTrains.Train> trains() {
		return trains;
	}

	/** The train's wheels as drawn at {@code now}: on their way from where they were drawn to where they are. */
	static float[] points(MapTrains.Train train, long now) {
		float[] to = train.points();
		float[] from = previous.get(train.id());
		if (from == null || from.length != to.length)
			return to;
		float t = Math.min(1, (now - receivedAt) / (float) INTERVAL_MS);
		float[] at = new float[to.length];
		for (int i = 0; i < to.length; i++)
			at[i] = from[i] + (to[i] - from[i]) * t;
		return at;
	}

	static MapTrains.Train find(UUID id) {
		for (MapTrains.Train t : trains)
			if (t.id().equals(id))
				return t;
		return null;
	}

	static void clear() {
		trains = List.of();
		previous = Map.of();
		receivedAt = 0;
		requestedAt = 0;
	}
}
