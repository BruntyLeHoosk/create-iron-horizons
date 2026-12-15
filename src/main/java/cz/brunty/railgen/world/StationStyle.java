package cz.brunty.railgen.world;

import java.util.List;

import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The materials of one station's buildings: two or three kinds of masonry and wood, and two colours of paint that
 * come back on the platform edge, the awnings, the banners, the seats and the string courses. {@link StationStyles}
 * holds the styles and picks one for each station from its biome and seed.
 */
record StationStyle(String name, Walls walls, Floors floors, Roof roof, Roof spire, Wood wood, Paint paint, Dress dress,
	Garden garden, Ground ground) {

	/**
	 * Outer walls: the wall and the courses that band a long one, the masonry of plinths and foundations with a slab
	 * of it for steps, the posts and pilasters with stairs for the cornice, the coloured course under the eaves, and
	 * the windows.
	 */
	record Walls(BlockState wall, BlockState band, BlockState base, Block step, BlockState trim, Block cornice,
		BlockState accent, BlockState window) {}

	/** Floors indoors in herringbone of two blocks; paving outdoors in the style's pattern, with a coloured edge. */
	record Floors(BlockState floorA, BlockState floorB, BlockState paveA, BlockState paveB, BlockState edge,
		Paving pattern) {}

	/** How a roof is laid: in stairs, in stairs upside down whose flat tops carry snow, or stepped in whole blocks. */
	enum Lay {
		SLOPED, SNOWED, STEPPED
	}

	record Roof(Block stairs, Block slab, BlockState block, Lay lay) {

		Roof(Block stairs, Block slab, BlockState block) {
			this(stairs, slab, block, Lay.SLOPED);
		}

		/** This roof where snow falls: laid so that the snow lies on it; a stepped roof carries it anyway. */
		Roof snowed() {
			return lay == Lay.SLOPED ? new Roof(stairs, slab, block, Lay.SNOWED) : this;
		}
	}

	/** One wood for floors, furniture and timber work; signs on dark wood get light text. */
	record Wood(Block planks, Block slab, Block stairs, Block fence, Block door, Block trapdoor, Block log,
		Block strippedLog, Block wallSign, Block pressurePlate, boolean lightText) {

		/** The vanilla wood family of this name, such as "spruce" or "dark_oak". */
		static Wood of(String name) {
			return new Wood(Materials.vanilla(name, "_planks", Blocks.OAK_PLANKS), Materials.vanilla(name, "_slab",
				Blocks.OAK_SLAB), Materials.vanilla(name, "_stairs", Blocks.OAK_STAIRS), Materials.vanilla(name, "_fence",
					Blocks.OAK_FENCE), Materials.vanilla(name, "_door", Blocks.OAK_DOOR), Materials.vanilla(name,
						"_trapdoor", Blocks.OAK_TRAPDOOR), Materials.vanilla(name, "_log", Blocks.OAK_LOG), Materials
							.vanilla("stripped_" + name, "_log", Blocks.STRIPPED_OAK_LOG), Materials.vanilla(name,
								"_wall_sign", Blocks.OAK_WALL_SIGN), Materials.vanilla(name, "_pressure_plate",
									Blocks.OAK_PRESSURE_PLATE), name.equals("dark_oak") || name.equals("mangrove"));
		}

		/** A roof all of this wood. */
		Roof roof() {
			return new Roof(stairs, slab, planks.defaultBlockState());
		}
	}

	/**
	 * The station's two colours and what comes in them: seats and carpets in the main one, cloth for awnings in both
	 * by turns as wool and as Create's sails, and stained glass in a tint of its own.
	 */
	record Paint(DyeColor main, DyeColor second, List<BlockState> wool, List<BlockState> sails, BlockState glass,
		BlockState concrete, BlockState carpet, Block seat) {

		static Paint of(DyeColor main, DyeColor second, DyeColor tint) {
			return new Paint(main, second, List.of(dyed(main, "_wool"), dyed(second, "_wool")), List.of(sail(main), sail(
				second)), dyed(tint, "_stained_glass"), dyed(main, "_concrete"), dyed(main, "_carpet"), Materials.create(main
					.getName() + "_seat", Blocks.OAK_SLAB));
		}

		private static BlockState dyed(DyeColor color, String suffix) {
			return Materials.dyed(color, suffix).defaultBlockState();
		}

		private static BlockState sail(DyeColor color) {
			return Materials.create(color.getName() + "_sail", Blocks.WHITE_WOOL).defaultBlockState();
		}

		/** The cloth of an awning's stripe: the main colour and the second by turns. */
		static <T> T stripe(List<T> cloth, int index) {
			return cloth.get(Math.floorMod(index, cloth.size()));
		}
	}

	/** A layer of a banner's design: a pattern id and a dye colour. */
	record BannerLayer(String pattern, DyeColor color) {}

	/**
	 * What dresses the station: its banner and the design on it, lamp posts (a post three blocks high with a lamp on
	 * top), and the joinery of doors and of shutters; {@code shutter} is {@code null} where windows have none.
	 */
	record Dress(Block banner, List<BannerLayer> bannerLayers, BlockState lampPost, BlockState lampHead, Block door,
		Block shutter) {}

	/**
	 * Potted plants, flowers for the beds and the soil they grow in, leaves for hedges, and what hangs from canopies;
	 * the last two are {@code null} where nothing of the kind grows.
	 */
	record Garden(List<Block> pots, List<BlockState> flowers, BlockState soil, BlockState hedge, BlockState hanging) {

		/** Whether the place is too dry for moss and creepers. */
		boolean dry() {
			return soil.is(Blocks.SAND) || soil.is(Blocks.RED_SAND);
		}
	}

	/** The levelled ground around the station: its surface and what it is filled up with. */
	record Ground(BlockState surface, BlockState fill) {}

	/** The same style under roofs that carry snow. */
	StationStyle snowed() {
		return new StationStyle(name, walls, floors, roof.snowed(), spire.snowed(), wood, paint, dress, garden, ground);
	}

	/** The same style with another wood and windows framed in it. */
	StationStyle in(Wood other, BlockState window) {
		return new StationStyle(name, new Walls(walls.wall(), walls.band(), walls.base(), walls.step(), walls.trim(),
			walls.cornice(), walls.accent(), window), floors, roof, spire, other, paint, dress, garden, ground);
	}
}
