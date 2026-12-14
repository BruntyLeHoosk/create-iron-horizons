package cz.brunty.railgen.network;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MapThrottleTest {

	@Test
	void aBurstIsAnsweredThenRequestsRefillAtTheRate() {
		MapThrottle throttle = new MapThrottle();
		for (int i = 0; i < MapThrottle.BURST; i++)
			assertTrue(throttle.request(5000), "request " + i + " of the burst");
		assertFalse(throttle.request(5000), "beyond the burst");
		assertFalse(throttle.request(5050), "half a request refilled");
		assertTrue(throttle.request(5100), "one refilled after a tenth of a second");
		assertFalse(throttle.request(5100));
	}

	@Test
	void aClientKeepingToTheRateIsNeverRefused() {
		MapThrottle throttle = new MapThrottle();
		long every = 1000 / MapRequest.MAX_PER_SECOND;
		for (long millis = 0; millis < 60_000; millis += every)
			assertTrue(throttle.request(millis), "at " + millis + " ms");
	}

	@Test
	void aClientAskingEveryFrameIsHeldToTheRate() {
		MapThrottle throttle = new MapThrottle();
		int answered = 0;
		for (long millis = 0; millis < 60_000; millis += 16)
			if (throttle.request(millis))
				answered++;
		assertTrue(answered <= MapThrottle.BURST + 60 * MapRequest.MAX_PER_SECOND, "answered " + answered);
		assertTrue(answered >= 60 * MapRequest.MAX_PER_SECOND, "answered " + answered);
	}

	@Test
	void routesBeingPlannedAreCapped() {
		MapThrottle throttle = new MapThrottle();
		for (int i = 0; i < MapRequest.MAX_PENDING_ROUTES; i++)
			assertTrue(throttle.startRoute());
		assertFalse(throttle.startRoute());
		throttle.routeDone();
		assertTrue(throttle.startRoute());
		assertFalse(throttle.startRoute());
	}
}
