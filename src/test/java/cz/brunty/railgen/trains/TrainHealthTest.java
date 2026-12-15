package cz.brunty.railgen.trains;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class TrainHealthTest {

	private static final int DWELL = 20 * 15;

	@Test
	void aTrainOnItsWayIsWell() {
		TrainHealth health = new TrainHealth();
		long now = 0;
		// a stop every two minutes, far longer than any real leg
		for (int stop = 0; stop < 30; stop++)
			for (int i = 0; i < 120; i++, now += 20)
				assertNull(health.ailment(now, false, null, stop % 4, DWELL));
	}

	@Test
	void aTrainOffTheTrackForAMinuteIsReplaced() {
		TrainHealth health = new TrainHealth();
		assertNull(health.ailment(1000, false, null, 0, DWELL));
		assertNull(health.ailment(1020, true, null, 0, DWELL));
		assertNull(health.ailment(1020 + TrainHealth.OFF_TRACK_TICKS - 20, true, null, 0, DWELL));
		assertEquals("has been off the track for a minute",
			health.ailment(1020 + TrainHealth.OFF_TRACK_TICKS, true, null, 0, DWELL));
	}

	@Test
	void aTrainBackOnTheTrackStartsAfresh() {
		TrainHealth health = new TrainHealth();
		assertNull(health.ailment(0, true, null, 0, DWELL));
		assertNull(health.ailment(TrainHealth.OFF_TRACK_TICKS - 20, true, null, 0, DWELL));
		assertNull(health.ailment(TrainHealth.OFF_TRACK_TICKS, false, null, 1, DWELL));
		assertNull(health.ailment(TrainHealth.OFF_TRACK_TICKS + 20, true, null, 1, DWELL));
		assertNull(health.ailment(2 * TrainHealth.OFF_TRACK_TICKS, true, null, 1, DWELL));
	}

	@Test
	void aLineThatLostAStationIsGivenFiveMinutes() {
		TrainHealth health = new TrainHealth();
		assertNull(health.ailment(0, false, "Kingsdale Halt", 0, DWELL));
		assertNull(health.ailment(TrainHealth.MISSING_STOP_TICKS - 20, false, "Kingsdale Halt", 0, DWELL));
		assertEquals("has had no station called Kingsdale Halt on its line for 5 minutes",
			health.ailment(TrainHealth.MISSING_STOP_TICKS, false, "Kingsdale Halt", 0, DWELL));
	}

	@Test
	void aTrainThatStaysAtOneStopIsStuck() {
		TrainHealth health = new TrainHealth();
		assertNull(health.ailment(0, false, null, 2, DWELL));
		assertNull(health.ailment(DWELL + TrainHealth.STUCK_TICKS - 20, false, null, 2, DWELL));
		assertNotNull(health.ailment(DWELL + TrainHealth.STUCK_TICKS, false, null, 2, DWELL));
	}

	@Test
	void aLongerWaitAtStationsAllowsALongerStay() {
		TrainHealth health = new TrainHealth();
		int dwell = 20 * 600;
		assertNull(health.ailment(0, false, null, 2, dwell));
		assertNull(health.ailment(DWELL + TrainHealth.STUCK_TICKS, false, null, 2, dwell));
		assertNotNull(health.ailment(dwell + TrainHealth.STUCK_TICKS, false, null, 2, dwell));
	}
}
