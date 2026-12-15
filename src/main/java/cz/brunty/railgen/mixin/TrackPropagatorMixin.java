package cz.brunty.railgen.mixin;

import java.util.Collection;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.graph.TrackNodeLocation.DiscoveredLocation;
import com.simibubi.create.content.trains.track.ITrackBlock;
import com.simibubi.create.content.trains.track.TrackPropagator;

import cz.brunty.railgen.runtime.PropagationGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Lets {@link PropagationGuard} hide unloaded chunks from the track walks of Create's graph builder, and spare it the
 * walk over a network without signals. The numbers of calls wrapped are those of Create 6.0.10: a Create that walks
 * the track anywhere else fails to load this mixin, instead of quietly walking there unguarded.
 */
@Mixin(value = TrackPropagator.class, remap = false)
public abstract class TrackPropagatorMixin {

	@WrapOperation(method = "*", require = 3, allow = 3, at = @At(value = "INVOKE",
		target = "Lcom/simibubi/create/content/trains/track/ITrackBlock;walkConnectedTracks(Lnet/minecraft/world/level/BlockGetter;Lcom/simibubi/create/content/trains/graph/TrackNodeLocation;Z)Ljava/util/Collection;"))
	private static Collection<DiscoveredLocation> create_railgen$guardWalk(BlockGetter world,
		TrackNodeLocation location, boolean linear, Operation<Collection<DiscoveredLocation>> original) {
		return original.call(PropagationGuard.wrap(world, location), location, linear);
	}

	@WrapOperation(method = "*", require = 2, allow = 2, at = @At(value = "INVOKE",
		target = "Lcom/simibubi/create/content/trains/track/ITrackBlock;getConnected(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;ZLcom/simibubi/create/content/trains/graph/TrackNodeLocation;)Ljava/util/Collection;"))
	private static Collection<DiscoveredLocation> create_railgen$guardEnds(ITrackBlock track, BlockGetter world,
		BlockPos pos, BlockState state, boolean linear, TrackNodeLocation connectedTo,
		Operation<Collection<DiscoveredLocation>> original) {
		return original.call(track, PropagationGuard.wrap(world, connectedTo), pos, state, linear, connectedTo);
	}

	@WrapOperation(method = "onRailAdded", require = 1, allow = 1, at = @At(value = "INVOKE",
		target = "Lcom/simibubi/create/content/trains/signal/SignalPropagator;notifySignalsOfNewNode(Lcom/simibubi/create/content/trains/graph/TrackGraph;Lcom/simibubi/create/content/trains/graph/TrackNode;)V"))
	private static void create_railgen$spareSignalWalk(TrackGraph graph, TrackNode node, Operation<Void> original) {
		if (!PropagationGuard.spareSignalWalk(graph))
			original.call(graph, node);
	}
}
