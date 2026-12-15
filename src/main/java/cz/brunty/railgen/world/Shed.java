package cz.brunty.railgen.world;

/**
 * The vaulted roof of a train shed across z0 to z1: {@code eaves} above the track at the two sides, rising by
 * {@code rise} towards the middle.
 */
record Shed(int z0, int z1, int y, int eaves, int rise) {

	int middle() {
		return (z0 + z1) / 2;
	}

	/** Height of the roof over z. */
	int top(int z) {
		int half = Math.max(1, (z1 - z0) / 2);
		return y + eaves + (int) Math.round(rise * Math.cos(Math.PI / 2 * (z - middle()) / half));
	}

	/** Whether the roof from {@code from} to {@code to} stays above {@code height} with room for a hanging lantern. */
	boolean above(int from, int to, int height) {
		for (int z = from; z <= to; z++)
			if (top(z) <= height + 2)
				return false;
		return true;
	}
}
