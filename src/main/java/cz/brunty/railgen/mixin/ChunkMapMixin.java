package cz.brunty.railgen.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;

/**
 * Keeps the unloading of a chunk from spinning. A chunk on its way out waits in the server's queue of unloads until
 * its holder is free of generation work, by putting itself straight back into the queue. When a ticket calls the
 * holder back into use meanwhile and chunks are generated or loaded around it, that wait does not yield: the server
 * thread runs the queue for the rest of every tick, and for good when the server stops, as its stop loop runs the
 * queue until it is empty while the loads it waits for need that same thread. The mod puts tickets on whole lines and
 * takes them off again, which makes the case common. A holder that is back in use is not waiting to be unloaded any
 * more, so its unload is dropped; it gets a new one when it is next let go.
 */
@Mixin(ChunkMap.class)
public abstract class ChunkMapMixin {

	@Shadow
	@Final
	private Long2ObjectLinkedOpenHashMap<ChunkHolder> pendingUnloads;

	@Inject(method = "scheduleUnload", at = @At("HEAD"), cancellable = true, require = 0)
	private void create_railgen$dropUnloadOfHolderInUse(long chunkPos, ChunkHolder chunkHolder, CallbackInfo ci) {
		if (pendingUnloads.get(chunkPos) != chunkHolder)
			ci.cancel();
	}
}
