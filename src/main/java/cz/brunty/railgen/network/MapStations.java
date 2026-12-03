package cz.brunty.railgen.network;

import java.util.List;

import cz.brunty.railgen.CreateRailgen;
import cz.brunty.railgen.plan.Hub;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Server to client: the stations of some cells. A cell that is sent without a station has none. */
public record MapStations(List<Station> stations, List<Long> emptyCells) implements CustomPacketPayload {

	public static final Type<MapStations> TYPE = new Type<>(CreateRailgen.id("map_stations"));
	public static final StreamCodec<FriendlyByteBuf, MapStations> CODEC = StreamCodec.composite(
		Station.CODEC.apply(ByteBufCodecs.list()), MapStations::stations,
		ByteBufCodecs.VAR_LONG.apply(ByteBufCodecs.list()), MapStations::emptyCells, MapStations::new);

	/** A station as the map shows it. */
	public record Station(int cellX, int cellZ, int x, int y, int z, String name, Hub.Kind kind) {

		static final StreamCodec<FriendlyByteBuf, Station> CODEC = StreamCodec.ofMember(Station::write, Station::read);

		public static Station of(Hub hub) {
			return new Station(hub.cellX(), hub.cellZ(), hub.x(), hub.y(), hub.z(), hub.name(), hub.kind());
		}

		private void write(FriendlyByteBuf buf) {
			buf.writeInt(cellX);
			buf.writeInt(cellZ);
			buf.writeInt(x);
			buf.writeShort(y);
			buf.writeInt(z);
			buf.writeUtf(name, 64);
			buf.writeEnum(kind);
		}

		private static Station read(FriendlyByteBuf buf) {
			return new Station(buf.readInt(), buf.readInt(), buf.readInt(), buf.readShort(), buf.readInt(), buf.readUtf(64),
				buf.readEnum(Hub.Kind.class));
		}
	}

	public static long cell(int cellX, int cellZ) {
		return ((long) cellX << 32) ^ (cellZ & 0xFFFFFFFFL);
	}

	@Override
	public Type<MapStations> type() {
		return TYPE;
	}
}
