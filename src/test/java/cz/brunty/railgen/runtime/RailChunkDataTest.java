package cz.brunty.railgen.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import cz.brunty.railgen.plan.HubPlan;
import cz.brunty.railgen.plan.NetworkPlan;
import cz.brunty.railgen.plan.PlanRules;
import cz.brunty.railgen.plan.SyntheticTerrain;
import net.minecraft.core.BlockPos;

class RailChunkDataTest {

	@Test
	void everyStationOfAHubIsFoundInItsChunkWithItsName() {
		NetworkPlan plan = new NetworkPlan(12345L, new SyntheticTerrain(24), PlanRules.NEWEST);
		int stations = 0;
		for (int cx = -1; cx <= 1; cx++)
			for (int cz = -1; cz <= 1; cz++) {
				HubPlan hub = plan.hubPlan(cx, cz);
				if (hub == null)
					continue;
				for (HubPlan.StationSpot station : hub.stations())
					for (HubPlan.StationSpot spot : station.bothWays()) {
						List<RailChunkData.Station> found = RailChunkData.stationsIn(hub, spot.x() >> 4, spot.z() >> 4);
						long pos = new BlockPos(spot.x(), spot.y(), spot.z()).asLong();
						assertTrue(found.contains(new RailChunkData.Station(pos, spot.name())), spot.toString());
						stations++;
					}
				int chunkX = (hub.hub().x() >> 4) + 20;
				assertTrue(RailChunkData.stationsIn(hub, chunkX, hub.hub().z() >> 4).isEmpty(), hub.hub().name());
			}
		assertTrue(stations > 0, "no stations near the origin");
	}

	@Test
	void stationsAreAddedOnceAndOnlyWhenMissing() {
		RailChunkData.Station a = new RailChunkData.Station(1, "A");
		RailChunkData.Station b = new RailChunkData.Station(2, "B");
		RailChunkData data = new RailChunkData(List.of(), true, List.of(), List.of(a), List.of());
		assertSame(data, data.withStations(List.of(a)));
		RailChunkData with = data.withStations(List.of(b, a, b));
		assertEquals(List.of(a, b), with.stations());
		assertEquals(List.of(a), with.withoutStation(2).stations());
		assertEquals(List.of(b), data.withoutStation(1).withStations(List.of(b)).stations());
	}
}
