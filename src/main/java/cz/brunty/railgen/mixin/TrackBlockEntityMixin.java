package cz.brunty.railgen.mixin;

import java.util.Map;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackBlockEntity;

import cz.brunty.railgen.runtime.RailRuntime;
import net.createmod.catnip.data.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Keeps a curve from loading chunks. Every few seconds the track at the start of a curve looks at the block over each
 * column the curve crosses, to keep Create's invisible blocks there, and places one where it is missing, which tells
 * the blocks beside it. It reads them all through the level, which waits for a chunk that is not loaded, with the
 * whole server, until it is read from disk or generated. A curve reaches two chunks from its start, a ticking chunk
 * is only sure of the chunks next to it, and the generated network has curves everywhere. So the columns within two
 * blocks of a chunk that is not loaded are left out: a block beside the column that changes its shape, a fence or a
 * wall, tells the blocks beside it in turn. With TerraFirmaCraft so are the columns from which it would look into
 * such a chunk for what supports the ground told. They are looked after once those chunks are loaded.
 */
@Mixin(value = TrackBlockEntity.class, remap = false)
public abstract class TrackBlockEntityMixin {

	@WrapOperation(method = "manageFakeTracksAlong", at = @At(value = "INVOKE",
		target = "Lcom/simibubi/create/content/trains/track/BezierConnection;rasterise()Ljava/util/Map;"))
	private Map<Pair<Integer, Integer>, Double> create_railgen$onlyLoadedColumns(BezierConnection curve,
		Operation<Map<Pair<Integer, Integer>, Double>> original) {
		Map<Pair<Integer, Integer>, Double> columns = original.call(curve);
		if (((BlockEntity) (Object) this).getLevel() instanceof ServerLevel level) {
			BlockPos origin = curve.bePositions.getFirst();
			columns.keySet().removeIf(column -> !create_railgen$loadedAround(level, origin.getX() + column.getFirst(),
				origin.getZ() + column.getSecond()));
		}
		return columns;
	}

	@Unique
	private static boolean create_railgen$loadedAround(ServerLevel level, int x, int z) {
		for (int cx = (x - 2) >> 4; cx <= (x + 2) >> 4; cx++)
			for (int cz = (z - 2) >> 4; cz <= (z + 2) >> 4; cz++)
				if (level.getChunkSource().getChunkNow(cx, cz) == null)
					return false;
		return RailRuntime.supportsLoaded(level, x, z);
	}
}
