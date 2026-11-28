package cz.brunty.railgen.plan;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Station names. Create's train schedules address stations by name, so two hubs must not share one: the first part
 * of a name comes from the cell's x and the second from its z, which keeps names unique within 48 by 36 cells.
 */
final class StationNames {

	private static final String[] FIRST = { "Ash", "Birch", "Brook", "Cinder", "Copper", "Brass", "Zinc", "Cog",
		"Crane", "Dun", "Elm", "Fern", "Flint", "Gale", "Glen", "Hart", "Hazel", "Iron", "Kings", "Lark", "Marsh",
		"Mill", "North", "Oak", "Pike", "Quarry", "Raven", "Red", "Rook", "Rush", "Sand", "Shire", "Silver", "Stone",
		"South", "Thorn", "Under", "Vale", "West", "East", "Wolf", "Yew", "Alder", "Bracken", "Heather", "Holly",
		"Moss", "Rowan" };
	private static final String[] SECOND = { "ford", "field", "wick", "ton", "dale", "moor", "bury", "stead", "holm",
		"wood", "gate", "bridge", "haven", "cliff", "worth", "mere", "ridge", "hollow", "combe", "cross", "end", "fold",
		"garth", "hurst", "ley", "minster", "ness", "port", "shaw", "stow", "thorpe", "well", "wold", "water", "bank",
		"heath" };

	private StationNames() {}

	static String name(long seed, int cellX, int cellZ, Hub.Kind kind) {
		String base = FIRST[order(seed, FIRST.length, 1)[Math.floorMod(cellX, FIRST.length)]]
			+ SECOND[order(seed, SECOND.length, 2)[Math.floorMod(cellZ, SECOND.length)]];
		return switch (kind) {
		case HALT -> base + " Halt";
		case GRAND -> base + " Central";
		case FREIGHT -> base + " Yard";
		case ABANDONED -> "Old " + base;
		case MEGA -> base + " Terminal";
		};
	}

	/** A permutation of 0..size-1 fixed by the world seed, so neighbouring cells do not get similar names. */
	private static int[] order(long seed, int size, int salt) {
		List<Integer> indices = new ArrayList<>(size);
		for (int i = 0; i < size; i++)
			indices.add(i);
		Collections.shuffle(indices, new Random(seed * 31 + salt));
		int[] result = new int[size];
		for (int i = 0; i < size; i++)
			result[i] = indices.get(i);
		return result;
	}
}
