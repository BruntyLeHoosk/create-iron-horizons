package cz.brunty.railgen.trains;

/**
 * Spaces out the searches for a line once they stop finding one. A search finds the same again until what it looked
 * for changes, and one that had left out the lines which failed before is followed by one that tries them again, to
 * fail the same way once more: the wait after each search that found none doubles, up to an hour.
 *
 * @param <W> what a search looks for
 */
final class LineSearches<W> {

	static final int FIRST_WAIT_TICKS = 20 * 60 * 5;
	static final int LONGEST_WAIT_TICKS = 20 * 60 * 60;

	private W fruitlessFor;
	private int fruitless;

	/** A search for {@code wanted} found no line; returns the ticks to wait. */
	int foundNone(W wanted) {
		fruitlessFor = wanted;
		fruitless++;
		return Math.min(LONGEST_WAIT_TICKS, FIRST_WAIT_TICKS << Math.clamp(fruitless - 1, 0, 4));
	}

	/** Whether the wait is over early, because {@code wanted} is no longer what the last search found no line for. */
	boolean changed(W wanted) {
		if (fruitlessFor == null || fruitlessFor.equals(wanted))
			return false;
		forget();
		return true;
	}

	void forget() {
		fruitlessFor = null;
		fruitless = 0;
	}
}
