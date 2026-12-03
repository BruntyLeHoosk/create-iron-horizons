package cz.brunty.railgen.runtime;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cz.brunty.railgen.CreateRailgen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.attachment.AttachmentHolder;

/**
 * While this mod builds Create's track graph, Create walks along the track reading blocks, and a walk into an
 * unloaded chunk would load or even generate it. During such a walk:
 * <ul>
 * <li>a chunk whose track is already part of the graph is loaded from disk, so the walk sees the real track and
 * never cuts an existing connection it cannot rebuild;</li>
 * <li>any other unloaded chunk looks empty: its track is not in the graph yet, and when that chunk is loaded for the
 * first time its own walk joins it to its neighbours.</li>
 * </ul>
 * Which chunks are on the graph comes from {@link GraphedChunks}, without touching the disk: reading a saved chunk on
 * the server thread waits behind all chunk saves queued for the disk, seconds while the world is being generated.
 */
public final class PropagationGuard {

	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");

	private static final boolean DEBUG = System.getProperty("railgen.debugGuard") != null;

	private static ServerLevel activeLevel;
	private static Thread activeThread;
	private static Map<Long, Boolean> readable;
	private static GraphedChunks graphed;

	private PropagationGuard() {}

	public static void run(ServerLevel level, Runnable action) {
		if (activeLevel != null)
			throw new IllegalStateException("graph propagation is already guarded");
		activeLevel = level;
		activeThread = Thread.currentThread();
		readable = new HashMap<>();
		graphed = GraphedChunks.of(level);
		try {
			action.run();
		} finally {
			activeLevel = null;
			activeThread = null;
			readable = null;
			graphed = null;
		}
	}

	/** {@code world} itself, or a view of it without ungraphed unloaded chunks while a guarded walk runs. */
	public static BlockGetter wrap(BlockGetter world) {
		ServerLevel level = activeLevel;
		if (level == null || Thread.currentThread() != activeThread || world != level)
			return world;
		return new Guarded(level);
	}

	private static boolean readable(ServerLevel level, BlockPos pos) {
		int cx = pos.getX() >> 4;
		int cz = pos.getZ() >> 4;
		if (level.getChunkSource().getChunkNow(cx, cz) != null)
			return true;
		return readable.computeIfAbsent(ChunkPos.asLong(cx, cz), key -> {
			boolean onGraph = graphed.contains(key);
			// a world from before the record: only the saved chunk knows, and what it says is kept
			if (!onGraph && !graphed.complete() && graphedOnDisk(level, new ChunkPos(key))) {
				graphed.add(key);
				onGraph = true;
			}
			if (DEBUG)
				LOGGER.info("Guarded walk reached unloaded chunk {}: {}", new ChunkPos(key), onGraph ? "loading it"
					: "treated as empty");
			if (!onGraph)
				return false;
			level.getChunk(cx, cz);
			return true;
		});
	}

	/** Whether the saved chunk says its generated track was built into Create's graph; for worlds older than the record. */
	private static boolean graphedOnDisk(ServerLevel level, ChunkPos pos) {
		Optional<CompoundTag> saved = level.getChunkSource().chunkMap.read(pos).join();
		if (saved.isEmpty())
			return false;
		CompoundTag attachments = saved.get().getCompound(AttachmentHolder.ATTACHMENTS_NBT_KEY);
		CompoundTag data = attachments.getCompound(CreateRailgen.RAIL_CHUNK_ID.toString());
		return data.getBoolean(RailChunkData.PROPAGATED);
	}

	private record Guarded(ServerLevel level) implements BlockGetter {

		@Override
		public BlockEntity getBlockEntity(BlockPos pos) {
			return readable(level, pos) ? level.getBlockEntity(pos) : null;
		}

		@Override
		public BlockState getBlockState(BlockPos pos) {
			return readable(level, pos) ? level.getBlockState(pos) : Blocks.AIR.defaultBlockState();
		}

		@Override
		public FluidState getFluidState(BlockPos pos) {
			return readable(level, pos) ? level.getFluidState(pos) : Fluids.EMPTY.defaultFluidState();
		}

		@Override
		public int getHeight() {
			return level.getHeight();
		}

		@Override
		public int getMinBuildHeight() {
			return level.getMinBuildHeight();
		}
	}
}
