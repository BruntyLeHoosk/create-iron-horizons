package cz.brunty.railgen.network;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.plan.RouteSummary;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

class MapPayloadsTest {

	private static <T> T roundTrip(StreamCodec<? super FriendlyByteBuf, T> codec, T payload) {
		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		codec.encode(buf, payload);
		T read = codec.decode(buf);
		assertEquals(0, buf.readableBytes(), "everything written is read back");
		return read;
	}

	@Test
	void routesRoundTrip() {
		RouteSummary summary = new RouteSummary(1234, 61, 98, 40, 120, 2, new int[] { -2000, 512, 0, -1500, 530, 2,
			-900, 600, 1 });
		MapRoute route = roundTrip(MapRoute.CODEC, new MapRoute(-3, 7, true, summary));
		assertEquals(-3, route.cellX());
		assertEquals(7, route.cellZ());
		assertEquals(true, route.east());
		assertEquals(summary.length(), route.summary().length());
		assertEquals(summary.minY(), route.summary().minY());
		assertEquals(summary.maxY(), route.summary().maxY());
		assertEquals(summary.bridged(), route.summary().bridged());
		assertEquals(summary.tunnelled(), route.summary().tunnelled());
		assertEquals(summary.huts(), route.summary().huts());
		assertArrayEquals(summary.line(), route.summary().line());
		MapRoute none = roundTrip(MapRoute.CODEC, new MapRoute(5, -1, false, null));
		assertEquals(new MapRoute(5, -1, false, null), none);
		assertNull(none.summary());
	}

	@Test
	void stationsRoundTrip() {
		MapStations stations = new MapStations(List.of(new MapStations.Station(1, -2, 1500, 70, -1600, "Kladno Central",
			Hub.Kind.GRAND), new MapStations.Station(-4, 0, -3700, 64, 512, "Řevnice", Hub.Kind.ABANDONED)), List.of(
				MapStations.cell(3, 3), MapStations.cell(-1, -9)));
		assertEquals(stations, roundTrip(MapStations.CODEC, stations));
	}

	@Test
	void requestsAndOpeningRoundTrip() {
		MapRequest request = new MapRequest(-12, 40, MapRequest.MAX_RADIUS);
		assertEquals(request, roundTrip(MapRequest.CODEC, request));
		OpenMap open = new OpenMap(-1234, 5678, "Kladno Central");
		assertEquals(open, roundTrip(OpenMap.CODEC, open));
	}

	@Test
	void aSquareAsksForEveryRouteTouchingItOnce() {
		int cx = 2;
		int cz = -5;
		int r = 2;
		Set<Long> expected = new HashSet<>();
		for (int x = cx - r; x <= cx + r; x++)
			for (int z = cz - r; z <= cz + r; z++) {
				// the route east of the cell and the one from its west neighbour, south and from the north neighbour
				expected.add(MapRoute.key(x, z, true));
				expected.add(MapRoute.key(x - 1, z, true));
				expected.add(MapRoute.key(x, z, false));
				expected.add(MapRoute.key(x, z - 1, false));
			}
		Set<Long> asked = new HashSet<>();
		List<int[]> routes = MapRequest.routes(cx, cz, r);
		for (int[] key : routes)
			asked.add(MapRoute.key(key[0], key[1], key[2] == 1));
		assertEquals(routes.size(), asked.size(), "no route twice");
		assertEquals(expected, asked);
	}
}
