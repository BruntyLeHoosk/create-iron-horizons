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
}
