package cz.brunty.railgen.network;

import cz.brunty.railgen.CreateRailgen;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server to client: open the railway map centred on (x, z), with the station called {@code select} picked once it is
 * known, or none if it is empty.
 */
public record OpenMap(int x, int z, String select) implements CustomPacketPayload {

	public static final Type<OpenMap> TYPE = new Type<>(CreateRailgen.id("open_map"));
	public static final StreamCodec<ByteBuf, OpenMap> CODEC = StreamCodec.composite(ByteBufCodecs.INT, OpenMap::x,
		ByteBufCodecs.INT, OpenMap::z, ByteBufCodecs.stringUtf8(64), OpenMap::select, OpenMap::new);

	@Override
	public Type<OpenMap> type() {
		return TYPE;
	}
}
