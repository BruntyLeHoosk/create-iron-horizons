package cz.brunty.railgen.world;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Blocks looked up by id, so Create's decorative blocks need no compile-time reference to their registry fields. */
final class Palette {

	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");
	private static final Set<String> reported = ConcurrentHashMap.newKeySet();

	private Palette() {}

	/** The block with this id, or {@code fallback} with an error logged once if no mod provides it. */
	static Block block(String id, Block fallback) {
		Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
		if (block != Blocks.AIR)
			return block;
		if (reported.add(id))
			LOGGER.error("Block {} is missing; using {} instead", id, BuiltInRegistries.BLOCK.getKey(fallback));
		return fallback;
	}

	static BlockState state(String id, Block fallback) {
		return block(id, fallback).defaultBlockState();
	}

	/** Masonry of one route: its tunnels and stone viaducts share it. */
	record Masonry(BlockState block, BlockState wall) {}

	static Masonry masonry(int variant) {
		return switch (Math.floorMod(variant, 6)) {
		case 0 -> new Masonry(Blocks.STONE_BRICKS.defaultBlockState(), Blocks.STONE_BRICK_WALL.defaultBlockState());
		case 1 -> new Masonry(state("create:cut_andesite_bricks", Blocks.STONE_BRICKS),
			state("create:cut_andesite_brick_wall", Blocks.STONE_BRICK_WALL));
		case 2 -> new Masonry(state("create:cut_deepslate_bricks", Blocks.DEEPSLATE_BRICKS),
			state("create:cut_deepslate_brick_wall", Blocks.DEEPSLATE_BRICK_WALL));
		case 3 -> new Masonry(state("create:cut_granite_bricks", Blocks.STONE_BRICKS),
			state("create:cut_granite_brick_wall", Blocks.GRANITE_WALL));
		case 4 -> new Masonry(Blocks.BRICKS.defaultBlockState(), Blocks.BRICK_WALL.defaultBlockState());
		default -> new Masonry(state("create:cut_limestone_bricks", Blocks.SMOOTH_SANDSTONE),
			state("create:cut_limestone_brick_wall", Blocks.SANDSTONE_WALL));
		};
	}
}
