package cz.brunty.railgen.network;

import cz.brunty.railgen.CreateRailgen;
import cz.brunty.railgen.plan.RouteSummary;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server to client: the route from the hub of cell (cellX, cellZ) to its neighbour east or south, or that there is
 * none ({@code summary} null).
 */
public record MapRoute(int cellX, int cellZ, boolean east, RouteSummary summary) implements CustomPacketPayload {

	public static final Type<MapRoute> TYPE = new Type<>(CreateRailgen.id("map_route"));
	public static final StreamCodec<FriendlyByteBuf, MapRoute> CODEC = StreamCodec.ofMember(MapRoute::write,
		MapRoute::read);

	public static long key(int cellX, int cellZ, boolean east) {
		return (((long) cellX << 32) ^ (cellZ & 0xFFFFFFFFL)) * 2 + (east ? 1 : 0);
	}

	public long key() {
		return key(cellX, cellZ, east);
	}

	private void write(FriendlyByteBuf buf) {
		buf.writeInt(cellX);
		buf.writeInt(cellZ);
		buf.writeBoolean(east);
		buf.writeBoolean(summary != null);
		if (summary == null)
			return;
		buf.writeVarInt(summary.length());
		buf.writeShort(summary.minY());
		buf.writeShort(summary.maxY());
		buf.writeVarInt(summary.bridged());
		buf.writeVarInt(summary.tunnelled());
		buf.writeVarInt(summary.huts());
		buf.writeVarIntArray(summary.line());
	}

	private static MapRoute read(FriendlyByteBuf buf) {
		int cellX = buf.readInt();
		int cellZ = buf.readInt();
		boolean east = buf.readBoolean();
		if (!buf.readBoolean())
			return new MapRoute(cellX, cellZ, east, null);
		return new MapRoute(cellX, cellZ, east, new RouteSummary(buf.readVarInt(), buf.readShort(), buf.readShort(),
			buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarIntArray(1 << 16)));
	}

	@Override
	public Type<MapRoute> type() {
		return TYPE;
	}
}
