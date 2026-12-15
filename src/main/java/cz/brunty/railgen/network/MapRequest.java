package cz.brunty.railgen.network;

import cz.brunty.railgen.CreateRailgen;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client to server: send the network of the square of cells {@code radius} around cell (cellX, cellZ). The server
 * answers with {@link MapStations} for the square and one cell more around it, then a {@link MapRoute} for every route
 * reaching into the square as each one is planned.
 */
public record MapRequest(int cellX, int cellZ, int radius) implements CustomPacketPayload {

	/** The largest square a client may ask for: 7 by 7 cells, some 7 by 7 kilometres. */
	public static final int MAX_RADIUS = 3;
	/**
	 * The most routes a client may be waiting for at once, more than the largest square has. The client asks for more
	 * only below it; the server leaves out what a request asks beyond it.
	 */
	public static final int MAX_PENDING_ROUTES = 128;
	/** The most requests a client sends a second; the server answers no more than that, with a short burst allowed. */
	public static final int MAX_PER_SECOND = 10;

	public static final Type<MapRequest> TYPE = new Type<>(CreateRailgen.id("map_request"));
	public static final StreamCodec<ByteBuf, MapRequest> CODEC = StreamCodec.composite(ByteBufCodecs.INT,
		MapRequest::cellX, ByteBufCodecs.INT, MapRequest::cellZ, ByteBufCodecs.VAR_INT, MapRequest::radius,
		MapRequest::new);

	@Override
	public Type<MapRequest> type() {
		return TYPE;
	}

	/** The routes keyed inside the square or leading into it from the west and north, as {cellX, cellZ, east ? 1 : 0}. */
	public static java.util.List<int[]> routes(int cellX, int cellZ, int radius) {
		java.util.List<int[]> keys = new java.util.ArrayList<>();
		for (int cx = cellX - radius - 1; cx <= cellX + radius; cx++)
			for (int cz = cellZ - radius - 1; cz <= cellZ + radius; cz++) {
				if (cz >= cellZ - radius)
					keys.add(new int[] { cx, cz, 1 });
				if (cx >= cellX - radius)
					keys.add(new int[] { cx, cz, 0 });
			}
		return keys;
	}
}
