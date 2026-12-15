package cz.brunty.railgen.plan;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Station names. Create's train schedules address stations by name, so two hubs must not share one: the first part
 * of a name comes from the cell's x and the second from its z, which keeps names unique within 48 by 36 cells.
 */
public final class StationNames {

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

	public static String name(long seed, int cellX, int cellZ, Hub.Kind kind) {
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

	/** Cells in which the names repeat: the first part comes back every 48 cells in x, the second every 36 in z. */
	static final int CYCLE_X = FIRST.length;
	static final int CYCLE_Z = SECOND.length;

	/** What a station name says: the kind of station, and its cell's x modulo {@link #CYCLE_X} and z modulo {@link #CYCLE_Z}. */
	record Parsed(Hub.Kind kind, int cellX, int cellZ) {}

	/**
	 * Takes a station's name apart, ignoring case, spacing and a platform's own number ("Kingsdale Central 2"); null if
	 * no station of this world can be called that.
	 */
	static Parsed parse(long seed, String text) {
		String t = text.trim().replaceAll("\\s+", " ").replaceFirst(" \\d+$", "");
		String lower = t.toLowerCase(Locale.ROOT);
		Hub.Kind kind;
		String base;
		if (lower.startsWith("old ")) {
			kind = Hub.Kind.ABANDONED;
			base = lower.substring(4);
		} else {
			kind = null;
			base = null;
			for (Hub.Kind k : Hub.Kind.values()) {
				String suffix = suffix(k);
				if (suffix != null && lower.endsWith(suffix)) {
					kind = k;
					base = lower.substring(0, lower.length() - suffix.length());
				}
			}
			if (kind == null)
				return null;
		}
		for (int f = 0; f < FIRST.length; f++) {
			String first = FIRST[f].toLowerCase(Locale.ROOT);
			if (!base.startsWith(first))
				continue;
			String rest = base.substring(first.length());
			for (int s = 0; s < SECOND.length; s++)
				if (SECOND[s].equals(rest))
					return new Parsed(kind, indexOf(order(seed, FIRST.length, 1), f), indexOf(order(seed, SECOND.length, 2), s));
		}
		return null;
	}

	/** The lower-case ending of a kind's names, or null for abandoned stations, which start with "Old " instead. */
	private static String suffix(Hub.Kind kind) {
		return switch (kind) {
		case HALT -> " halt";
		case GRAND -> " central";
		case FREIGHT -> " yard";
		case MEGA -> " terminal";
		case ABANDONED -> null;
		};
	}

	private static int indexOf(int[] values, int v) {
		for (int i = 0; i < values.length; i++)
			if (values[i] == v)
				return i;
		throw new IllegalStateException("not a permutation");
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
