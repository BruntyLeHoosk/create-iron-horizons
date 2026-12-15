package cz.brunty.railgen.network;

/**
 * How much map work one player may ask of the server: requests refill at {@link MapRequest#MAX_PER_SECOND} with a
 * burst of {@link #BURST}, and at most {@link MapRequest#MAX_PENDING_ROUTES} of the player's routes are planned at
 * once. A client that keeps to both is never refused; one that does not loses what it asked beyond them.
 */
final class MapThrottle {

	static final int BURST = 10;

	private double tokens = BURST;
	private long refilledAt = Long.MIN_VALUE;
	private int routes;

	/**
	 * Whether a request arriving at {@code millis} is answered; it uses up one of the burst if so. Measured in real time,
	 * not in ticks, as the client sends by the clock however slowly the server ticks.
	 */
	boolean request(long millis) {
		if (refilledAt != Long.MIN_VALUE)
			tokens = Math.min(BURST, tokens + (millis - refilledAt) * MapRequest.MAX_PER_SECOND / 1000.0);
		refilledAt = millis;
		if (tokens < 1)
			return false;
		tokens--;
		return true;
	}

	/** Whether one more route may be planned for the player; it counts until {@link #routeDone} if so. */
	boolean startRoute() {
		if (routes >= MapRequest.MAX_PENDING_ROUTES)
			return false;
		routes++;
		return true;
	}

	void routeDone() {
		routes--;
	}
}
