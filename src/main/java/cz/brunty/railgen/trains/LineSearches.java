package cz.brunty.railgen.trains;

/**
 * Spaces out the searches for a line once they stop finding one. A search that had left out lines which failed before
 * is worth repeating soon, as the next one leaves none out. One that had left none out finds the same again until what
 * it looked for changes, so the wait doubles each time, up to an hour.
 *
 * @param <W> what a search looks for
 */
final class LineSearches<W> {

	static final int FIRST_WAIT_TICKS = 20 * 60 * 5;
	static final int LONGEST_WAIT_TICKS = 20 * 60 * 60;

	private W fruitlessFor;
	private int fruitless;

	/** A search for {@code wanted} found no line, {@code thorough} if it left none out; returns the ticks to wait. */
	int foundNone(W wanted, boolean thorough) {
		fruitlessFor = wanted;
		fruitless = thorough ? fruitless + 1 : 0;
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
