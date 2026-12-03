package cz.brunty.railgen.network;

import java.util.List;
import java.util.UUID;

import cz.brunty.railgen.CreateRailgen;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Server to client: every train in the overworld, where its carriages are and where it is going. */
public record MapTrains(List<Train> trains) implements CustomPacketPayload {

	public static final Type<MapTrains> TYPE = new Type<>(CreateRailgen.id("map_trains"));
	public static final StreamCodec<RegistryFriendlyByteBuf, MapTrains> CODEC = Train.CODEC
		.apply(ByteBufCodecs.list()).map(MapTrains::new, MapTrains::trains);

	/**
	 * A train: {@code color} its RGB on the map, {@code ours} whether the mod runs it, {@code speed} in blocks a
	 * second, {@code at} the station it stands at and {@code to} the one it heads for, each empty if none, and
	 * {@code points} x and z of the front and the back wheels of each carriage in turn, front carriage first.
	 */
	public record Train(UUID id, Component name, int color, boolean ours, float speed, String at, String to,
		boolean derailed, float[] points) {

		/** The longest station name sent; the server cuts longer ones short. */
		public static final int MAX_TEXT = 128;
		/** The most wheel coordinates sent for one train, four a carriage; the server leaves out further carriages. */
		public static final int MAX_POINTS = 4 * 256;

		static final StreamCodec<RegistryFriendlyByteBuf, Train> CODEC = StreamCodec.ofMember(Train::write, Train::read);

		private void write(RegistryFriendlyByteBuf buf) {
			UUIDUtil.STREAM_CODEC.encode(buf, id);
			ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buf, name);
			buf.writeInt(color);
			buf.writeBoolean(ours);
			buf.writeFloat(speed);
			buf.writeUtf(at, MAX_TEXT);
			buf.writeUtf(to, MAX_TEXT);
			buf.writeBoolean(derailed);
			buf.writeVarInt(points.length);
			for (float p : points)
				buf.writeFloat(p);
		}

		private static Train read(RegistryFriendlyByteBuf buf) {
			UUID id = UUIDUtil.STREAM_CODEC.decode(buf);
			Component name = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(buf);
			int color = buf.readInt();
			boolean ours = buf.readBoolean();
			float speed = buf.readFloat();
			String at = buf.readUtf(MAX_TEXT);
			String to = buf.readUtf(MAX_TEXT);
			boolean derailed = buf.readBoolean();
			int n = buf.readVarInt();
			if (n < 0 || n > MAX_POINTS)
				throw new IllegalArgumentException("a train with " + n + " wheel coordinates");
			float[] points = new float[n];
			for (int i = 0; i < n; i++)
				points[i] = buf.readFloat();
			return new Train(id, name, color, ours, speed, at, to, derailed, points);
		}
	}

	@Override
	public Type<MapTrains> type() {
		return TYPE;
	}
}
