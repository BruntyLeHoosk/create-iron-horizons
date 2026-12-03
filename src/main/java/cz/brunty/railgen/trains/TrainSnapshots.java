package cz.brunty.railgen.trains;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;

import cz.brunty.railgen.network.MapTrains;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Where every train of the overworld is, for the railway map. */
public final class TrainSnapshots {

	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");
	/** Trains of other players: drawn in the colour of plain track. */
	private static final int OTHER_COLOR = 0xE6EDF3;
	private static boolean warned;

	private TrainSnapshots() {}

	public static MapTrains of(ServerLevel level) {
		TrainRecords records = TrainRecords.of(level);
		List<MapTrains.Train> trains = new ArrayList<>();
		for (Train train : Create.RAILWAYS.trains.values()) {
			if (train.invalid || train.carriages.isEmpty())
				continue;
			try {
				float[] points = points(train);
				if (points == null)
					continue;
				TrainRecords.Entry entry = records.find(train.id);
				int color = entry == null ? OTHER_COLOR
					: entry.colossus() ? TrainDesign.COLOSSUS_COLOR : TrainDesign.regionalColor(entry.number());
				String at = train.getCurrentStation() == null ? "" : clip(train.getCurrentStation().name);
				String to = train.navigation.destination == null ? "" : clip(train.navigation.destination.name);
				trains.add(new MapTrains.Train(train.id, train.name, color, entry != null,
					(float) train.speed * 20, at, to, train.derailed, points));
			} catch (RuntimeException e) {
				// one odd train must not hide the others; Create's state can be in between while a train changes
				if (!warned)
					LOGGER.warn("Could not find where train {} is for the map", train.name.getString(), e);
				warned = true;
			}
		}
		return new MapTrains(trains);
	}

	/** Station names are a player's to choose; Create only limits their length in its own screen. */
	private static String clip(String name) {
		return name.length() <= MapTrains.Train.MAX_TEXT ? name : name.substring(0, MapTrains.Train.MAX_TEXT);
	}

	/** x and z of each carriage's front and back wheels, or null if the train is not in the overworld. */
	private static float[] points(Train train) {
		int carriages = Math.min(train.carriages.size(), MapTrains.Train.MAX_POINTS / 4);
		float[] points = new float[carriages * 4];
		int i = 0;
		for (Carriage c : train.carriages.subList(0, carriages)) {
			TravellingPoint front = c.getLeadingPoint();
			TravellingPoint back = c.getTrailingPoint();
			if (front.node1 == null || front.edge == null || back.node1 == null || back.edge == null
				|| front.node1.getLocation().getDimension() != Level.OVERWORLD)
				return null;
			Vec3 f = front.getPosition(train.graph);
			Vec3 b = back.getPosition(train.graph);
			points[i++] = (float) f.x;
			points[i++] = (float) f.z;
			points[i++] = (float) b.x;
			points[i++] = (float) b.z;
		}
		return points;
	}
}
