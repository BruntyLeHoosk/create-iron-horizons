package cz.brunty.railgen.mixin;

import java.util.Map;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.trains.track.BezierConnection;
import com.simibubi.create.content.trains.track.TrackBlockEntity;

import net.createmod.catnip.data.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Keeps a curve from loading chunks. Every few seconds the track at the start of a curve looks at the block over each
 * column the curve crosses, to keep Create's invisible blocks there. It reads them through the level, which waits for
 * a chunk that is not loaded, with the whole server, until it is read from disk or generated. A curve reaches two
 * chunks from its start, a ticking chunk is only sure of the chunks next to it, and the generated network has curves
 * everywhere. So the columns in chunks that are not loaded are left out; they are looked after once they are.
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
			columns.keySet().removeIf(column -> level.getChunkSource().getChunkNow(
				(origin.getX() + column.getFirst()) >> 4, (origin.getZ() + column.getSecond()) >> 4) == null);
		}
		return columns;
	}
}
