package cz.brunty.railgen.plan;

import java.util.Arrays;

/**
 * The lowest cost found so far for each state of a search, by the state's key. A search asks and stores once per move
 * it tries, so keys and costs are kept unboxed in open-addressed arrays.
 */
public final class CostMap {

	/** Marks a free slot; no state has this key. */
	private static final long FREE = Long.MIN_VALUE;

	private long[] keys = new long[1 << 12];
	private double[] costs = new double[keys.length];
	private int size;

	public CostMap() {
		Arrays.fill(keys, FREE);
	}

	/** The cost stored for {@code key}, or positive infinity. */
	public double get(long key) {
		int slot = slot(keys, key);
		return keys[slot] == key ? costs[slot] : Double.POSITIVE_INFINITY;
	}

	public void put(long key, double cost) {
		if (key == FREE)
			throw new IllegalArgumentException("not a state's key: " + key);
		int slot = slot(keys, key);
		if (keys[slot] != key) {
			keys[slot] = key;
			size++;
		}
		costs[slot] = cost;
		if (2 * size > keys.length)
			grow();
	}

	public int size() {
		return size;
	}

	private static int slot(long[] keys, long key) {
		int mask = keys.length - 1;
		int slot = (int) ((key * 0x9E3779B97F4A7C15L) >>> 40) & mask;
		while (keys[slot] != FREE && keys[slot] != key)
			slot = (slot + 1) & mask;
		return slot;
	}

	private void grow() {
		long[] grownKeys = new long[keys.length * 2];
		double[] grownCosts = new double[grownKeys.length];
		Arrays.fill(grownKeys, FREE);
		for (int i = 0; i < keys.length; i++)
			if (keys[i] != FREE) {
				int slot = slot(grownKeys, keys[i]);
				grownKeys[slot] = keys[i];
				grownCosts[slot] = costs[i];
			}
		keys = grownKeys;
		costs = grownCosts;
	}
}
