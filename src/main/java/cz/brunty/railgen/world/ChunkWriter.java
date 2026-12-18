package cz.brunty.railgen.world;

import cz.brunty.railgen.runtime.RailChunkData;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;

/** Block access limited to the one chunk being generated, so neighbouring chunks never depend on build order. */
final class ChunkWriter {

	final WorldGenLevel level;
	final ChunkPos chunk;
	final int minY;
	final int maxY;
	private final ChunkAccess own;
	private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
	/** What stands where this writer set a block, for {@link #works}, by {@link RailChunkData#cell}. */
	private final Int2ObjectMap<BlockState> built = new Int2ObjectOpenHashMap<>();
	/** The columns whose blocks {@link #works} keeps, by local x and z. */
	private final boolean[] formation = new boolean[256];
	private boolean placedTrack;

	ChunkWriter(WorldGenLevel level, ChunkPos chunk) {
		this.level = level;
		this.chunk = chunk;
		this.minY = level.getMinBuildHeight();
		this.maxY = level.getMaxBuildHeight() - 1;
		this.own = level.getChunk(chunk.x, chunk.z);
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
		cursor.set(x, y, z);
		return contains(x, z) ? own.getBlockState(cursor) : level.getBlockState(cursor);
	}

	/** The highest block of a column of this chunk that the heightmap counts, or below the world where it has none. */
	int top(Heightmap.Types type, int x, int z) {
		return own.getHeight(type, x & 15, z & 15);
	}

	void set(int x, int y, int z, BlockState state) {
		if (!contains(x, y, z))
			return;
		level.setBlock(cursor.set(x, y, z), state, Block.UPDATE_CLIENTS);
		int cell = RailChunkData.cell(x & 15, z & 15, y);
		if (state.blocksMotion() && !state.hasBlockEntity())
			built.put(cell, state);
		else
			built.remove(cell);
	}

	/**
	 * Marks a column of this chunk as one of the formation: of the bed with its cess, of a bridge's deck with its
	 * railing, or of a tunnel. What is built there is kept for {@link #works}.
	 */
	void formation(int x, int z) {
		if (contains(x, z))
			formation[(x & 15) | (z & 15) << 4] = true;
	}

	/**
	 * Every block this writer built in the columns of the formation that blocks motion and has no block entity, as
	 * {@link RailChunkData#works} keeps them. Gravel and sand it laid over a hollow are left out: they hang there by
	 * no doing of a neighbouring chunk.
	 */
	RailChunkData.Works works() {
		Int2ObjectMap<BlockState> kept = new Int2ObjectOpenHashMap<>();
		for (Int2ObjectMap.Entry<BlockState> block : built.int2ObjectEntrySet()) {
			int cell = block.getIntKey();
			int localX = RailChunkData.cellX(cell);
			int localZ = RailChunkData.cellZ(cell);
			if (formation[localX | localZ << 4] && rests(block.getValue(), get(chunk.getMinBlockX() + localX,
				RailChunkData.cellY(cell) - 1, chunk.getMinBlockZ() + localZ)))
				kept.put(cell, block.getValue());
		}
		return RailChunkData.Works.of(kept);
	}

	/** Whether a block stays where it was built on {@code below}: all but gravel and sand over a hollow. */
	static boolean rests(BlockState built, BlockState below) {
		return !(built.getBlock() instanceof Fallable) || below.blocksMotion();
	}

	/** Places a block whose shape depends on its neighbours (bars, walls, fences, girders); fixed when the chunk loads. */
	void setConnected(int x, int y, int z, BlockState state) {
		if (!contains(x, y, z))
			return;
		set(x, y, z, state);
		updateOnLoad(x, y, z);
	}

	/** Has a block of this chunk take its shape or state from its neighbours when the chunk loads. */
	void updateOnLoad(int x, int y, int z) {
		if (contains(x, y, z))
			own.markPosForPostprocessing(cursor.set(x, y, z));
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

	/** Natural ground that can carry track: not air, fluid, plants or anything a tree is made of. */
	static boolean isGround(BlockState state) {
		return !state.isAir() && state.getFluidState().isEmpty() && !state.canBeReplaced() && state.blocksMotion()
			&& !isTree(state);
	}

	/** Trees and plants: what trees are made of, and anything else that is replaceable and not fluid. */
	static boolean isVegetation(BlockState state) {
		return isTree(state) || !state.isAir() && state.canBeReplaced() && state.getFluidState().isEmpty();
	}

	/**
	 * What a tree, or a plant as tall as one, is made of: logs, leaves, vines, a nest of bees in its crown, the roots
	 * of mangroves with the moss on them, bamboo, huge mushrooms.
	 */
	static boolean isTree(BlockState state) {
		return state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS) || state.is(Blocks.VINE)
			|| state.is(Blocks.BEE_NEST) || state.is(Blocks.MANGROVE_ROOTS) || state.is(Blocks.MOSS_CARPET)
			|| state.is(Blocks.BAMBOO)
			|| state.is(Blocks.MUSHROOM_STEM) || state.is(Blocks.BROWN_MUSHROOM_BLOCK)
			|| state.is(Blocks.RED_MUSHROOM_BLOCK);
	}

	/** Blocks that would pour or fall into an opening next to them. */
	static boolean isUnstable(BlockState state) {
		return !state.getFluidState().isEmpty() || state.getBlock() instanceof Fallable;
	}
}
