package cz.brunty.railgen.plan;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.concurrent.atomic.AtomicIntegerArray;

/**
 * The terrain columns on a coarse lattice, kept for all planning of one world: sampling the generator costs about two
 * milliseconds per column, and searches of neighbouring routes and the siting of their hubs ask for the same nodes.
 * Nodes are held in tiles of {@value #TILE} by {@value #TILE}, sampled as they are asked for; beyond a limit the
 * tiles least recently used are dropped.
 *
 * <p>Thread safe. A tile is an array of atomic integers, each holding one column or {@link #UNKNOWN}; two threads
 * asking for the same unknown node at once both sample it and store the same value.
 */
final class Lattice {

	static final int TILE = 32;
	/** Tiles kept for a world: with nodes 32 blocks apart a tile covers a cell of the network. */
	static final int MAX_TILES = 512;
	private static final int UNKNOWN = Integer.MIN_VALUE;

	private final Terrain terrain;
	private final int step;
	private final int maxTiles;
	private final LinkedHashMap<Long, AtomicIntegerArray> tiles = new LinkedHashMap<>(64, 0.75f, true);

	Lattice(Terrain terrain, int step, int maxTiles) {
		this.terrain = terrain;
		this.step = step;
		this.maxTiles = maxTiles;
	}

	Terrain terrain() {
		return terrain;
	}

	/** Blocks between neighbouring nodes. */
	int step() {
		return step;
	}

	/** The tile holding the nodes (tx * TILE, tz * TILE) to (tx * TILE + TILE - 1, tz * TILE + TILE - 1). */
	synchronized AtomicIntegerArray tile(int tx, int tz) {
		long key = ((long) tx << 32) ^ (tz & 0xFFFFFFFFL);
		AtomicIntegerArray tile = tiles.get(key);
		if (tile == null) {
			tile = new AtomicIntegerArray(TILE * TILE);
			for (int i = 0; i < tile.length(); i++)
				tile.setPlain(i, UNKNOWN);
			tiles.put(key, tile);
			Iterator<AtomicIntegerArray> eldest = tiles.values().iterator();
			while (tiles.size() > maxTiles) {
				eldest.next();
				eldest.remove();
			}
		}
		return tile;
	}

	/** Node (nx, nz), which lies in {@code tile}, as {@link #surface} and {@link #floor} read it. */
	int node(AtomicIntegerArray tile, int nx, int nz) {
		int index = Math.floorMod(nz, TILE) * TILE + Math.floorMod(nx, TILE);
		int packed = tile.get(index);
		if (packed == UNKNOWN) {
			int[] column = terrain.column(nx * step, nz * step);
			packed = (column[0] << 16) | (column[1] & 0xFFFF);
			tile.set(index, packed);
		}
		return packed;
	}

	static int surface(int packed) {
		return packed >> 16;
	}

	static int floor(int packed) {
		return (short) packed;
	}

	/** Nodes sampled and kept. */
	synchronized int size() {
		int size = 0;
		for (AtomicIntegerArray tile : tiles.values())
			for (int i = 0; i < tile.length(); i++)
				if (tile.get(i) != UNKNOWN)
					size++;
		return size;
	}
}
