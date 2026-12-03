package cz.brunty.railgen.network;

import cz.brunty.railgen.CreateRailgen;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client to server: where are the trains now? Sent a few times a second while the map is open. */
public record MapTrainsRequest() implements CustomPacketPayload {

	public static final MapTrainsRequest INSTANCE = new MapTrainsRequest();
	public static final Type<MapTrainsRequest> TYPE = new Type<>(CreateRailgen.id("map_trains_request"));
	public static final StreamCodec<ByteBuf, MapTrainsRequest> CODEC = StreamCodec.unit(INSTANCE);

	@Override
	public Type<MapTrainsRequest> type() {
		return TYPE;
	}
}
