package cz.brunty.railgen.world;

/** What graded ground is made of, chosen from the kind of ground the column had on top. */
final class Cover {

	/** The top of a column before the earthworks. */
	enum Kind { TURF, EARTH, SAND, RED_SAND, GRAVEL, SNOW, TERRACOTTA, ROCK }

	/** The new top block: the column's own, coarse dirt, or whatever the cut laid bare. */
	enum Surface { OWN, EARTH, BARE }

	/** What is filled in under the surface; {@code OWN} repeats the column's top block. */
	enum Core { DIRT, SANDSTONE, RED_SANDSTONE, RUBBLE, OWN }

	/** The strip beside the ballast: the column's own top, trodden earth, the ballast's stone or a path. */
	enum Cess { OWN, EARTH, GRAVEL, PATH }

	private static final int PATCH = 3;

	private Cover() {}

	/** A cut into soil is covered again with what grew on the column; rock stays bare. */
	static Surface onCut(Kind top, boolean soilExposed) {
		return soilExposed && top != Kind.ROCK ? Surface.OWN : Surface.BARE;
	}

	/** A fill is covered with what the column had on top; where that was rock, with earth. */
	static Surface onFill(Kind top) {
		return top == Kind.ROCK ? Surface.EARTH : Surface.OWN;
	}

	static Core core(Kind top) {
		return switch (top) {
		case TURF, EARTH, SNOW -> Core.DIRT;
		case SAND -> Core.SANDSTONE;
		case RED_SAND -> Core.RED_SANDSTONE;
		case TERRACOTTA -> Core.OWN;
		case GRAVEL, ROCK -> Core.RUBBLE;
		};
	}

	/** Whether the top block of such ground falls when nothing carries it. */
	static boolean loose(Kind top) {
		return top == Kind.SAND || top == Kind.RED_SAND || top == Kind.GRAVEL;
	}

	/**
	 * The cess at a column whose top was of kind {@code top}: its shoulder with patches of gravel and, on earth, of
	 * path, each a few blocks long so the strip does not flicker; under snow no path, which cannot carry snow.
	 */
	static Cess cess(Kind top, int x, int z, boolean snowy) {
		long h = (Math.floorDiv(x, PATCH) * 0x9E3779B97F4A7C15L) ^ (Math.floorDiv(z, PATCH) * 0xC2B2AE3D27D4EB4FL);
		h = (h ^ (h >>> 29)) * 0xBF58476D1CE4E5B9L;
		int roll = (int) Long.remainderUnsigned(h ^ (h >>> 32), 100);
		if (roll < 60)
			return shoulder(top);
		return roll < 85 || snowy || shoulder(top) == Cess.OWN && top != Kind.TURF ? Cess.GRAVEL : Cess.PATH;
	}

	/**
	 * The shoulder of the line takes the top of the land it runs through, grass, sand, snow or clay; on bare earth,
	 * gravel and rock it is trodden earth.
	 */
	static Cess shoulder(Kind top) {
		return switch (top) {
		case TURF, SAND, RED_SAND, SNOW, TERRACOTTA -> Cess.OWN;
		case EARTH, GRAVEL, ROCK -> Cess.EARTH;
		};
	}
}
