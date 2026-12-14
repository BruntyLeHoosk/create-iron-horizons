package cz.brunty.railgen.trains;

/**
 * Watches one train of the mod and tells when it has been in trouble for too long to mend itself: off the track, on a
 * line that has lost one of its stations, or no further through its schedule. Times are game ticks.
 */
final class TrainHealth {

	/** A train that lost the track because the graph changed under it is back within seconds; a crashed one never. */
	static final int OFF_TRACK_TICKS = 20 * 60;
	/** A station is off the graph for a moment whenever track beside it joins the graph anew. */
	static final int MISSING_STOP_TICKS = 20 * 60 * 5;
	/** How long a train may take from one stop of its schedule to the next, on top of its wait there. */
	static final int STUCK_TICKS = 20 * 60 * 10;

	private static final long NEVER = -1;

	private long offTrackSince = NEVER;
	private long missingSince = NEVER;
	private int entry = -1;
	private long entrySince;

	/**
	 * Looks at the train at tick {@code now}: whether it is {@code offTrack}, a stop its line has lost if any, the
	 * {@code entry} of its schedule it is at, and how long it waits at a stop. Returns what is wrong with it, to go
	 * after the train's name, once that has lasted too long; null while the train is well or may still recover.
	 */
	String ailment(long now, boolean offTrack, String missingStop, int entry, int dwellTicks) {
		offTrackSince = since(offTrack, offTrackSince, now);
		missingSince = since(missingStop != null, missingSince, now);
		if (entry != this.entry) {
			this.entry = entry;
			entrySince = now;
		}
		if (offTrack && now - offTrackSince >= OFF_TRACK_TICKS)
			return "has been off the track for " + minutes(now - offTrackSince);
		if (missingStop != null && now - missingSince >= MISSING_STOP_TICKS)
			return "has had no station called " + missingStop + " on its line for " + minutes(now - missingSince);
		if (now - entrySince >= dwellTicks + STUCK_TICKS)
			return "has not reached the next stop for " + minutes(now - entrySince);
		return null;
	}

	private static long since(boolean holds, long since, long now) {
		return !holds ? NEVER : since == NEVER ? now : since;
	}

	private static String minutes(long ticks) {
		long minutes = ticks / (20 * 60);
		return minutes == 1 ? "a minute" : minutes + " minutes";
	}
}
