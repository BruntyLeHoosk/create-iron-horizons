package cz.brunty.railgen.trains;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import cz.brunty.railgen.command.Chat;
import cz.brunty.railgen.plan.Hub;
import cz.brunty.railgen.plan.NetworkPlan;
import cz.brunty.railgen.plan.PlanRules;
import cz.brunty.railgen.plan.SyntheticTerrain;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

class TrainServiceTest {

	@Test
	void trainNamesCarryTheirEnglishForAGameWithoutTheMod() {
		assertEquals("The Colossus", ((TranslatableContents) TrainService.name(0).getContents()).getFallback());
		assertEquals("Regional 3", TrainService.name(3).getString());
	}

	@Test
	void theStopsOfALineLinkToTheirStationsOnTheMap() {
		NetworkPlan plan = new NetworkPlan(12345L, new SyntheticTerrain(24), PlanRules.NEWEST);
		Lines.Line line = Lines.find(plan, 0, 0, false, Set.of(), Set.of());
		assertNotNull(line);
		Component stops = TrainService.stops(plan, line.names(), line.cells());
		assertEquals(2 * line.stops().size() - 1, stops.getSiblings().size(), "the stops and the dashes between them");
		for (int i = 0; i < line.stops().size(); i++) {
			Lines.Stop stop = line.stops().get(i);
			Hub hub = plan.hub(stop.cellX(), stop.cellZ());
			Component link = stops.getSiblings().get(2 * i);
			assertEquals(hub.name(), link.getString());
			assertEquals("/" + Chat.command("map", hub), link.getStyle().getClickEvent().getValue());
		}
	}

	@Test
	void aStationTheLineDoesNotKnowIsOnlyNamed() {
		NetworkPlan plan = new NetworkPlan(12345L, new SyntheticTerrain(24), PlanRules.NEWEST);
		Lines.Line line = Lines.find(plan, 0, 0, false, Set.of(), Set.of());
		assertNotNull(line);
		for (Component bare : List.of(TrainService.stop(plan, line.names(), line.cells(), "Somewhere Else"),
			TrainService.stop(null, line.names(), line.cells(), line.names().getFirst()),
			TrainService.stop(plan, line.names(), new long[0], line.names().getFirst())))
			assertNull(bare.getStyle().getClickEvent(), bare.getString());
	}
}
