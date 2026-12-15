package cz.brunty.railgen.world;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.level.block.state.BlockState;

/** Block access limited to the one chunk being generated, so neighbouring chunks never depend on build order. */
final class ChunkWriter {

	final WorldGenLevel level;
	final ChunkPos chunk;
	final int minY;
	final int maxY;
	private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
	private boolean placedTrack;

	ChunkWriter(WorldGenLevel level, ChunkPos chunk) {
		this.level = level;
		this.chunk = chunk;
		this.minY = level.getMinBuildHeight();
		this.maxY = level.getMaxBuildHeight() - 1;
	}

	boolean contains(int x, int z) {
		return (x >> 4) == chunk.x && (z >> 4) == chunk.z;
	}

	boolean contains(int x, int y, int z) {
		return contains(x, z) && y >= minY && y <= maxY;
	}

	/** Whether the box spanned by two corners reaches into this chunk. */
	boolean overlaps(int x0, int z0, int x1, int z1) {
		return x0 <= chunk.getMaxBlockX() && x1 >= chunk.getMinBlockX() && z0 <= chunk.getMaxBlockZ()
			&& z1 >= chunk.getMinBlockZ();
	}

	BlockState get(int x, int y, int z) {
		if (y < minY || y > maxY)
			return Blocks.AIR.defaultBlockState();
		return level.getBlockState(cursor.set(x, y, z));
	}

	void set(int x, int y, int z, BlockState state) {
		if (!contains(x, y, z))
			return;
		level.setBlock(cursor.set(x, y, z), state, Block.UPDATE_CLIENTS);
	}

	/** Places a block whose shape depends on its neighbours (bars, walls, fences, girders); fixed when the chunk loads. */
	void setConnected(int x, int y, int z, BlockState state) {
		if (!contains(x, y, z))
			return;
		set(x, y, z, state);
		level.getChunk(cursor.set(x, y, z)).markPosForPostprocessing(cursor.immutable());
	}

	/** Replaces the pending block entity data of a block placed in this chunk. */
	void setBlockEntity(BlockPos pos, CompoundTag tag) {
		if (!contains(pos.getX(), pos.getY(), pos.getZ()))
			return;
		tag.putInt("x", pos.getX());
		tag.putInt("y", pos.getY());
		tag.putInt("z", pos.getZ());
		level.getChunk(pos).setBlockEntityNbt(tag);
	}

	/** Worldgen reserves block entity data for all track blocks; straight track has none and would warn on load. */
	void clearBlockEntity(BlockPos pos) {
		if (contains(pos.getX(), pos.getY(), pos.getZ()))
			level.getChunk(pos).removeBlockEntity(pos);
	}

	void markTrackPlaced() {
		placedTrack = true;
	}

	boolean placedTrack() {
		return placedTrack;
	}

	/** Natural ground that can carry track: not air, fluid, plants, leaves or logs. */
	static boolean isGround(BlockState state) {
		return !state.isAir() && state.getFluidState().isEmpty() && !state.canBeReplaced() && state.blocksMotion()
			&& !state.is(BlockTags.LEAVES) && !state.is(BlockTags.LOGS);
	}

	/** Trees and plants: logs, leaves, vines, and anything else that is replaceable and not fluid. */
	static boolean isVegetation(BlockState state) {
		return state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS) || state.is(Blocks.VINE)
			|| !state.isAir() && state.canBeReplaced() && state.getFluidState().isEmpty();
	}

	/** Blocks that would pour or fall into an opening next to them. */
	static boolean isUnstable(BlockState state) {
		return !state.getFluidState().isEmpty() || state.getBlock() instanceof Fallable;
	}
}
