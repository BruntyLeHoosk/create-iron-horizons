package cz.brunty.railgen.mixin;

import java.util.Collection;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.graph.TrackNodeLocation.DiscoveredLocation;
import com.simibubi.create.content.trains.track.ITrackBlock;
import com.simibubi.create.content.trains.track.TrackPropagator;

import cz.brunty.railgen.runtime.PropagationGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;

/** Lets {@link PropagationGuard} hide unloaded chunks from the track walks of Create's graph builder. */
@Mixin(value = TrackPropagator.class, remap = false)
public abstract class TrackPropagatorMixin {

	@WrapOperation(method = "*", at = @At(value = "INVOKE",
		target = "Lcom/simibubi/create/content/trains/track/ITrackBlock;walkConnectedTracks(Lnet/minecraft/world/level/BlockGetter;Lcom/simibubi/create/content/trains/graph/TrackNodeLocation;Z)Ljava/util/Collection;"))
	private static Collection<DiscoveredLocation> create_railgen$guardWalk(BlockGetter world,
		TrackNodeLocation location, boolean linear, Operation<Collection<DiscoveredLocation>> original) {
		return original.call(PropagationGuard.wrap(world), location, linear);
	}

	@WrapOperation(method = "*", at = @At(value = "INVOKE",
		target = "Lcom/simibubi/create/content/trains/track/ITrackBlock;getConnected(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;ZLcom/simibubi/create/content/trains/graph/TrackNodeLocation;)Ljava/util/Collection;"))
	private static Collection<DiscoveredLocation> create_railgen$guardEnds(ITrackBlock track, BlockGetter world,
		BlockPos pos, BlockState state, boolean linear, TrackNodeLocation connectedTo,
		Operation<Collection<DiscoveredLocation>> original) {
		return original.call(track, PropagationGuard.wrap(world), pos, state, linear, connectedTo);
	}
}
