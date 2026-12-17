package cz.brunty.railgen.trains;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.simibubi.create.Create;
import com.simibubi.create.content.contraptions.AssemblyException;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.decoration.copycat.CopycatBlockEntity;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.station.GlobalStation;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.ITrackBlock;
import com.simibubi.create.infrastructure.config.AllConfigs;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * Builds a {@link TrainDesign} on the track in front of a station and has Create assemble it, as a player would with
 * the station's assembly button. Whatever goes wrong, the blocks are taken away again and the reason is thrown.
 */
public final class TrainAssembler {

	/** Placed without notifying neighbours, so a door half or a hanging lantern is not checked before its support. */
	private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
	private static final Field LAST_EXCEPTION = lastExceptionField();
	private static final Logger LOGGER = LoggerFactory.getLogger("create_railgen");

	public static final class Failure extends Exception {
		Failure(String message) {
			super(message, null, false, false);
		}
	}

	private TrainAssembler() {}

	/**
	 * The chunk of {@code pos} if it is loaded. Reading a block through the level instead waits for a chunk that has
	 * a ticket but is still being generated, with the whole server, for as long as that takes.
	 */
	static LevelChunk loadedChunk(ServerLevel level, BlockPos pos) {
		return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
	}

	/** The station block entity at {@code pos} once it has joined the track graph, or null. */
	public static StationBlockEntity station(ServerLevel level, BlockPos pos) {
		LevelChunk chunk = loadedChunk(level, pos);
		if (chunk == null || !(chunk.getBlockEntity(pos) instanceof StationBlockEntity sbe))
			return null;
		return sbe.getStation() == null || loadedChunk(level, sbe.edgePoint.getGlobalPosition()) == null
			|| !sbe.edgePoint.hasValidTrack() ? null : sbe;
	}

	/**
	 * Blocks of straight track that follow the station's own track block in its assembly direction, as far as the
	 * chunks are loaded and Create's longest train reaches.
	 */
	public static int straight(ServerLevel level, StationBlockEntity sbe) {
		BlockPos track = sbe.edgePoint.getGlobalPosition();
		BlockState trackState = sbe.edgePoint.getTrackBlockState();
		ITrackBlock block = sbe.edgePoint.getTrack();
		Direction dir = sbe.getAssemblyDirection();
		int n = 0;
		int max = maxLength() - 1;
		while (n < max) {
			BlockPos next = track.relative(dir, n + 1);
			LevelChunk chunk = loadedChunk(level, next);
			if (chunk == null || !block.trackEquals(trackState, chunk.getBlockState(next)))
				break;
			n++;
		}
		return n;
	}

	/**
	 * The first chunk Create would read when it assembles a train at the station that is not loaded, or null. Create
	 * looks for the train's bogeys along all the straight track ahead of the station, as far as its longest train
	 * reaches, and reads through the level, which waits for such a chunk with the whole server.
	 */
	static ChunkPos unloadedAhead(ServerLevel level, StationBlockEntity sbe) {
		int straight = straight(level, sbe);
		if (straight == maxLength() - 1)
			return null;
		BlockPos beyond = sbe.edgePoint.getGlobalPosition().relative(sbe.getAssemblyDirection(), straight + 1);
		return loadedChunk(level, beyond) == null ? new ChunkPos(beyond) : null;
	}

	/** Builds and assembles the train; it stands at the station, named and coloured, without a schedule yet. */
	public static Train assemble(ServerLevel level, StationBlockEntity sbe, TrainDesign design, Component name,
		int mapColorIndex) throws Failure {
		GlobalStation station = sbe.getStation();
		if (station == null)
			throw new Failure("the station has not joined the track graph yet");
		if (station.getPresentTrain() != null || station.getImminentTrain() != null)
			throw new Failure("another train is at or heading to " + station.name);
		int straight = straight(level, sbe);
		String limit = beyondLimits(design);
		if (limit != null)
			throw new Failure(limit);
		if (straight < design.length() - 1)
			throw new Failure("only " + straight + " blocks of straight track at " + station.name + ", the train needs "
				+ (design.length() - 1));

		BlockPos track = sbe.edgePoint.getGlobalPosition();
		Direction dir = sbe.getAssemblyDirection();
		Rotation rotation = rotation(dir);
		List<BlockPos> placed = new ArrayList<>();
		for (TrainDesign.Part part : design.parts()) {
			BlockPos pos = at(track, dir, part.a(), part.h(), part.s());
			// Create reads the blocks beside every part as it gathers the train
			for (Direction side : Direction.Plane.HORIZONTAL)
				if (loadedChunk(level, pos.relative(side)) == null)
					throw new Failure("the chunk at " + pos.relative(side).toShortString() + " beside the track at "
						+ station.name + " is not loaded");
			LevelChunk chunk = loadedChunk(level, pos);
			if (chunk == null)
				throw new Failure("the chunk at " + pos.toShortString() + " beside the track at " + station.name
					+ " is not loaded");
			BlockState there = chunk.getBlockState(pos);
			if (!there.canBeReplaced() || !there.getFluidState().isEmpty())
				throw new Failure("the track at " + station.name + " is blocked by " + there.getBlock().getName()
					.getString() + " at " + pos.toShortString());
		}
		List<SuperGlueEntity> glue = new ArrayList<>();
		try {
			for (TrainDesign.Part part : design.parts()) {
				BlockPos pos = at(track, dir, part.a(), part.h(), part.s());
				place(level, pos, part, rotation);
				placed.add(pos);
			}
			for (TrainDesign.Carriage c : design.carriages()) {
				SuperGlueEntity entity = new SuperGlueEntity(level, SuperGlueEntity.span(
					at(track, dir, c.from(), 1, -1), at(track, dir, c.to(), TrainDesign.HEIGHT, 1)));
				level.addFreshEntity(entity);
				glue.add(entity);
			}

			Set<UUID> before = new HashSet<>(Create.RAILWAYS.trains.keySet());
			sbe.lastDisassembledTrainName = name;
			sbe.lastDisassembledMapColorIndex = mapColorIndex;
			sbe.assemble(null);
			// cancelling the assembly clears the reason it failed
			String reason = lastException(sbe);
			sbe.cancelAssembly();
			for (Train train : Create.RAILWAYS.trains.values())
				if (!before.contains(train.id)) {
					long left = placed.stream().filter(pos -> !level.getBlockState(pos).isAir()).count();
					if (left > 0)
						LOGGER.warn("Create left {} of the {} blocks of {} behind at {}; they are taken away", left,
							placed.size(), name.getString(), station.name);
					return train;
				}
			throw new Failure("Create did not assemble the train at " + station.name + ": " + reason);
		} catch (RuntimeException e) {
			throw new Failure("assembling the train at " + station.name + " crashed: " + e);
		} finally {
			// else the next train a player assembles here would take this one's name
			sbe.lastDisassembledTrainName = null;
			sbe.lastDisassembledMapColorIndex = 0;
			// on success the contraptions took the blocks and the glue; anything left belongs to a failed attempt
			for (SuperGlueEntity entity : glue)
				if (entity.isAlive())
					entity.discard();
			for (BlockPos pos : placed)
				if (!level.getBlockState(pos).isAir())
					remove(level, pos);
		}
	}

	/**
	 * Sets the part's block at {@code pos}, turned as the train stands, and has a copycat take the look of its
	 * material. A copycat keeps its material only together with the item it was made with.
	 */
	public static void place(ServerLevel level, BlockPos pos, TrainDesign.Part part, Rotation rotation) {
		level.setBlock(pos, part.state().rotate(rotation), FLAGS);
		if (part.material() == null)
			return;
		if (!(level.getBlockEntity(pos) instanceof CopycatBlockEntity copycat))
			throw new IllegalStateException("no copycat at " + pos.toShortString() + " for " + part);
		copycat.setMaterial(part.material().rotate(rotation));
		copycat.setConsumedItem(new ItemStack(part.material().getBlock()));
	}

	/** Takes a block of a train away again; a copycat leaves nothing of what it was made with behind. */
	public static void remove(ServerLevel level, BlockPos pos) {
		level.removeBlockEntity(pos);
		level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
	}

	/** The chunks the design stands in once it is built in front of the station. */
	public static Set<Long> chunksUnder(StationBlockEntity sbe, TrainDesign design) {
		BlockPos track = sbe.edgePoint.getGlobalPosition();
		Direction dir = sbe.getAssemblyDirection();
		Set<Long> chunks = new HashSet<>();
		for (int a = design.consist().front(); a <= design.consist().end(); a++)
			for (int s = -1; s <= 1; s++)
				chunks.add(ChunkPos.asLong(at(track, dir, a, 0, s)));
		return chunks;
	}

	/** Why Create's config does not let the design be assembled anywhere, or null if it does. */
	public static String beyondLimits(TrainDesign design) {
		if (design.length() > maxLength())
			return "the train takes " + design.length() + " blocks of track beyond the station, more than Create's "
				+ "maxAssemblyLength of " + maxLength();
		if (design.consist().bogeys() > maxBogeys())
			return "the train has " + design.consist().bogeys() + " bogeys, more than Create's maxBogeyCount of "
				+ maxBogeys();
		if (design.largestCarriage() > maxBlocks())
			return "a carriage of the train has " + design.largestCarriage() + " blocks, more than Create's "
				+ "maxBlocksMoved of " + maxBlocks();
		return null;
	}

	/** Create's limit on the blocks of one contraption, which a carriage is. */
	static int maxBlocks() {
		return AllConfigs.server().kinetics.maxBlocksMoved.get();
	}

	/** Create's limit on the blocks of track a train is assembled on. */
	static int maxLength() {
		return AllConfigs.server().trains.maxAssemblyLength.get();
	}

	/** Create's limit on the bogeys of one train. */
	public static int maxBogeys() {
		return AllConfigs.server().trains.maxBogeyCount.get();
	}

	/** The design's position {@code a} along the track, {@code h} above it and {@code s} to the right. */
	public static BlockPos at(BlockPos track, Direction dir, int a, int h, int s) {
		return track.relative(dir, a).above(h).relative(dir.getClockWise(), s);
	}

	/** The designs face east. */
	static Rotation rotation(Direction dir) {
		return switch (dir) {
		case SOUTH -> Rotation.CLOCKWISE_90;
		case WEST -> Rotation.CLOCKWISE_180;
		case NORTH -> Rotation.COUNTERCLOCKWISE_90;
		default -> Rotation.NONE;
		};
	}

	private static String lastException(StationBlockEntity sbe) {
		if (LAST_EXCEPTION == null)
			return "no reason given";
		try {
			Object e = LAST_EXCEPTION.get(sbe);
			return e instanceof AssemblyException ae && ae.component != null ? ae.component.getString()
				: "no reason given";
		} catch (IllegalAccessException e) {
			return "no reason given";
		}
	}

	private static Field lastExceptionField() {
		try {
			Field f = StationBlockEntity.class.getDeclaredField("lastException");
			f.setAccessible(true);
			return f;
		} catch (ReflectiveOperationException | RuntimeException e) {
			return null;
		}
	}
}
