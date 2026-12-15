package cz.brunty.railgen.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class HubTest {

	@Test
	void portDistanceIsHowFarThePortLies() {
		for (Hub.Kind kind : Hub.Kind.values()) {
			Hub hub = new Hub(0, 0, 500, 70, 480, "Test", kind);
			for (Dir side : new Dir[] { Dir.N, Dir.E, Dir.S, Dir.W }) {
				Cursor port = hub.port(side);
				assertEquals(Math.abs(port.x() - hub.x()) + Math.abs(port.z() - hub.z()), kind.portDistance(side),
					kind + " " + side);
			}
		}
	}
}
