package cz.brunty.railgen.world;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The blocks of the station styles and buildings, looked up by id like {@link Palette}'s, with the ids no mod provides
 * remembered, so that a test and the self test can tell a style that is not whole.
 */
public final class Materials {

	private static final Set<String> missing = ConcurrentHashMap.newKeySet();

	private Materials() {}

	/** The block with this id, or {@code fallback} where no mod provides it. */
	static Block block(String id, Block fallback) {
		Block block = Palette.block(id, fallback);
		if (!BuiltInRegistries.BLOCK.getKey(block).toString().equals(id))
			missing.add(id);
		return block;
	}

	static BlockState state(String id, Block fallback) {
		return block(id, fallback).defaultBlockState();
	}

	/** A vanilla block whose id ends in {@code suffix} after a name, such as "spruce" and "_planks". */
	static Block vanilla(String name, String suffix, Block fallback) {
		return block("minecraft:" + name + suffix, fallback);
	}

	/** A block of Create. */
	static Block create(String name, Block fallback) {
		return block("create:" + name, fallback);
	}

	/** A vanilla block that comes in every dye colour, such as "_terracotta" or "_wool". */
	static Block dyed(DyeColor color, String suffix) {
		return vanilla(color.getName(), suffix, Blocks.WHITE_TERRACOTTA);
	}

	/** Ids that were asked for and that neither the game nor Create provides. */
	public static Set<String> missing() {
		return Set.copyOf(missing);
	}
}
