package cz.brunty.railgen.world;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.mojang.serialization.Codec;

import cz.brunty.railgen.CreateRailgen;
import cz.brunty.railgen.plan.HubPlan;
import cz.brunty.railgen.plan.Layout;
import cz.brunty.railgen.plan.NetworkPlan;
import cz.brunty.railgen.plan.Route;
import cz.brunty.railgen.runtime.RailChunkData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/**
 * Runs once per generated overworld chunk, after vegetation, and builds whatever part of the planned network lies
 * inside that chunk.
 */
public final class RailNetworkFeature extends Feature<NoneFeatureConfiguration> {

	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");

	public RailNetworkFeature(Codec<NoneFeatureConfiguration> codec) {
		super(codec);
	}

	@Override
	public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
		WorldGenLevel level = context.level();
		ServerLevel server = level.getLevel();
		NetworkPlan plan = Plans.get(server);
		if (plan == null)
			return false;
		ChunkPos chunk = new ChunkPos(context.origin());
		try {
			return build(level, server, plan, chunk);
		} catch (RuntimeException e) {
			LOGGER.error("Failed to build the railway network in chunk {}", chunk, e);
			return false;
		}
	}

	private static boolean build(WorldGenLevel level, ServerLevel server, NetworkPlan plan, ChunkPos chunk) {
		NetworkPlan.Nearby nearby = plan.nearby(chunk.getMinBlockX(), chunk.getMinBlockZ(), chunk.getMaxBlockX(),
			chunk.getMaxBlockZ());
		if (nearby.isEmpty())
			return false;

		List<PathModel> paths = new ArrayList<>();
		for (HubPlan hub : nearby.hubs())
			for (Layout layout : hub.paths())
				addIfNear(paths, layout, chunk);
		int yards = paths.size();
		for (Route route : nearby.routes())
			addIfNear(paths, route.layout(), chunk);

		ChunkWriter out = new ChunkWriter(level, chunk);
		Structures.Biomes biomes = Structures.biomes(server);
		TrackBuilder.Graph graph = paths.isEmpty() ? TrackBuilder.Graph.EMPTY
			: new TrackBuilder(out, paths, yards, biomes).build(buildings(nearby));

		List<RailChunkData.Station> stations = new ArrayList<>();
		for (HubPlan hubPlan : nearby.hubs())
			for (HubPlan.StationSpot station : hubPlan.stations())
				for (HubPlan.StationSpot spot : station.bothWays())
					if (out.contains(spot.x(), spot.z()))
						stations.add(new RailChunkData.Station(Structures.pos(spot).asLong(), spot.name()));
		// buildings are decoration; a failure there must not cost the track its connection to Create's graph
		try {
			Structures structures = new Structures(out, server.getSeed(), biomes, paths);
			for (HubPlan hubPlan : nearby.hubs())
				structures.hub(hubPlan);
			int midX = chunk.getMiddleBlockX();
			int midZ = chunk.getMiddleBlockZ();
			for (Route route : nearby.routes()) {
				for (Route.Hut hut : route.huts())
					if (near(hut.x(), hut.z(), hut.x(), hut.z(), Trackside.REACH, midX, midZ))
						structures.hut(hut);
				for (Route.Ruin ruin : route.ruins())
					if (near(ruin.x(), ruin.z(), ruin.x(), ruin.z(), ruin.halfAlong() + 1, midX, midZ))
						structures.ruin(ruin);
				for (Route.Spur spur : route.spurs()) {
					int endX = spur.x() + spur.dir().dx * (spur.length() - 1);
					int endZ = spur.z() + spur.dir().dz * (spur.length() - 1);
					if (near(spur.x(), spur.z(), endX, endZ, 3, midX, midZ))
						structures.spur(spur);
				}
			}
		} catch (RuntimeException e) {
			LOGGER.error("Failed to build the railway buildings in chunk {}", chunk, e);
		}

		// a chunk that a curve only passes over has no track block, but its gauge is swept of late leaves all the same,
		// and one that holds only a cess or a railing beside the gauge has it put back where it was carved away
		RailChunkData.Works works = out.works();
		if (out.placedTrack() || !stations.isEmpty() || !graph.gauge().isEmpty() || !works.runs().isEmpty()) {
			List<Long> starts = graph.starts().stream().map(BlockPos::asLong).distinct().toList();
			level.getChunk(chunk.x, chunk.z).setData(CreateRailgen.RAIL_CHUNK, new RailChunkData(starts, false,
				graph.gauge(), stations, graph.track(), works));
		}
		return true;
	}

	/** Room kept free of trackside furniture beside a building or a spur, and around a station. */
	private static final int BESIDE = 4;
	private static final int STATION = 12;

	/** The boxes, as {x0, z0, x1, z1}, in which stations and the buildings along the routes stand. */
	private static List<int[]> buildings(NetworkPlan.Nearby nearby) {
		List<int[]> boxes = new ArrayList<>();
		for (HubPlan hub : nearby.hubs())
			for (Layout layout : hub.paths())
				boxes.add(new int[] { layout.minX() - STATION, layout.minZ() - STATION, layout.maxX() + STATION,
					layout.maxZ() + STATION });
		for (Route route : nearby.routes()) {
			for (Route.Hut hut : route.huts())
				boxes.add(box(hut.x(), hut.z(), hut.x(), hut.z(), Route.Hut.HALF + BESIDE));
			for (Route.Ruin ruin : route.ruins())
				boxes.add(box(ruin.x(), ruin.z(), ruin.x(), ruin.z(), Math.max(ruin.halfAlong(), ruin.halfAcross()) + BESIDE));
			for (Route.Spur spur : route.spurs())
				boxes.add(box(spur.x(), spur.z(), spur.x() + spur.dir().dx * (spur.length() - 1),
					spur.z() + spur.dir().dz * (spur.length() - 1), BESIDE + 2));
		}
		return boxes;
	}

	private static int[] box(int x0, int z0, int x1, int z1, int margin) {
		return new int[] { Math.min(x0, x1) - margin, Math.min(z0, z1) - margin, Math.max(x0, x1) + margin,
			Math.max(z0, z1) + margin };
	}

	private static void addIfNear(List<PathModel> paths, Layout layout, ChunkPos chunk) {
		PathModel path = PathModel.of(layout);
		if (path.reaches(chunk))
			paths.add(path);
	}

	/** Whether the box spanned by two corners, grown by {@code margin}, reaches the chunk around (midX, midZ). */
	private static boolean near(int x0, int z0, int x1, int z1, int margin, int midX, int midZ) {
		return Math.min(x0, x1) - margin <= midX + 8 && Math.max(x0, x1) + margin >= midX - 8
			&& Math.min(z0, z1) - margin <= midZ + 8 && Math.max(z0, z1) + margin >= midZ - 8;
	}
}
