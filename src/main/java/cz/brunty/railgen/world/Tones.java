package cz.brunty.railgen.world;

import cz.brunty.railgen.world.StationStyles.Climate;

/**
 * The masonry, the timber and the ballast of a stretch of line, chosen from the land it runs through: sandstone in
 * deserts, red stone in badlands, mossy stone under dark trees and in swamps, deepslate and spruce on a bed of dark
 * tuff in the snow. The path's seed chooses among the few that suit a climate, so neighbouring lines differ and a
 * line keeps its character.
 */
record Tones(Masonry masonry, Wood wood, Ballast ballast) {

	/** A family of masonry blocks: bricks with their wall, slab and stairs, an accent and a variation. */
	enum Masonry {
		STONE_BRICK, MOSSY, BRICK, MUD, SANDSTONE, RED_SANDSTONE, ANDESITE, DEEPSLATE, GRANITE, LIMESTONE, TUFF, DIORITE,
		OCHRUM, CRIMSITE, VERIDIUM, CALCITE
	}

	enum Wood { OAK, SPRUCE, BIRCH, JUNGLE, ACACIA, DARK_OAK, MANGROVE, CHERRY }

	/** What the track is bedded in: gravel, as in the stations, or crushed tuff where snow lies. */
	enum Ballast { GRAVEL, TUFF }

	static Tones of(Climate climate, int seed) {
		Masonry[] masonry = masonry(climate);
		Wood[] wood = wood(climate);
		return new Tones(masonry[Math.floorMod(seed >> 4, masonry.length)], wood[Math.floorMod(seed >> 12, wood.length)],
			ballast(climate));
	}

	static Ballast ballast(Climate climate) {
		return climate == Climate.SNOWY || climate == Climate.MOUNTAIN ? Ballast.TUFF : Ballast.GRAVEL;
	}

	static Masonry[] masonry(Climate climate) {
		return switch (climate) {
		case DESERT -> new Masonry[] { Masonry.SANDSTONE, Masonry.LIMESTONE, Masonry.OCHRUM };
		case BEACH -> new Masonry[] { Masonry.LIMESTONE, Masonry.CALCITE, Masonry.SANDSTONE };
		case BADLANDS -> new Masonry[] { Masonry.RED_SANDSTONE, Masonry.CRIMSITE, Masonry.GRANITE };
		case SAVANNA -> new Masonry[] { Masonry.GRANITE, Masonry.OCHRUM, Masonry.BRICK };
		case SNOWY -> new Masonry[] { Masonry.DEEPSLATE, Masonry.TUFF };
		case TAIGA, MOUNTAIN -> new Masonry[] { Masonry.ANDESITE, Masonry.TUFF, Masonry.DEEPSLATE };
		case JUNGLE -> new Masonry[] { Masonry.MOSSY, Masonry.VERIDIUM };
		case SWAMP -> new Masonry[] { Masonry.MOSSY, Masonry.MUD };
		case SPOOKY -> new Masonry[] { Masonry.MOSSY, Masonry.TUFF };
		case MUSHROOM -> new Masonry[] { Masonry.CALCITE, Masonry.DIORITE };
		case CHERRY, MEADOW, FLORAL, BIRCH, TEMPERATE ->
			new Masonry[] { Masonry.STONE_BRICK, Masonry.ANDESITE, Masonry.BRICK };
		};
	}

	static Wood[] wood(Climate climate) {
		return switch (climate) {
		case DESERT, BADLANDS, SAVANNA -> new Wood[] { Wood.ACACIA };
		case SNOWY, TAIGA, MOUNTAIN -> new Wood[] { Wood.SPRUCE };
		case JUNGLE -> new Wood[] { Wood.JUNGLE };
		case SWAMP -> new Wood[] { Wood.MANGROVE, Wood.DARK_OAK };
		case SPOOKY, MUSHROOM -> new Wood[] { Wood.DARK_OAK };
		case CHERRY -> new Wood[] { Wood.CHERRY };
		case BIRCH -> new Wood[] { Wood.BIRCH };
		case BEACH, MEADOW, FLORAL, TEMPERATE -> new Wood[] { Wood.OAK, Wood.SPRUCE };
		};
	}
}
