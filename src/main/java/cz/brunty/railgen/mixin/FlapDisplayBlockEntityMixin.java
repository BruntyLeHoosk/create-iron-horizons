package cz.brunty.railgen.mixin;

import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.simibubi.create.content.trains.display.FlapDisplayBlockEntity;

import cz.brunty.railgen.CreateRailgen;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

/**
 * Departure boards built with the stations run on the station's own power: they flip and accept text from display
 * links without rotation. The mark lives in the block entity's data, so a board a player places stays an ordinary
 * kinetic board. The boards are decoration: where a later Create has changed a method named here, nothing is injected
 * and the boards stay blank, instead of the game failing to start.
 */
@Mixin(value = FlapDisplayBlockEntity.class, remap = false)
public abstract class FlapDisplayBlockEntityMixin {

	@Unique
	private boolean create_railgen$stationPowered;

	@Inject(method = "write(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V", require = 0,
		at = @At("TAIL"))
	private void create_railgen$write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket,
		CallbackInfo ci) {
		if (create_railgen$stationPowered)
			tag.putBoolean(CreateRailgen.STATION_POWERED_BOARD, true);
	}

	@Inject(method = "read(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V", require = 0,
		at = @At("TAIL"))
	private void create_railgen$read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket,
		CallbackInfo ci) {
		create_railgen$stationPowered = tag.getBoolean(CreateRailgen.STATION_POWERED_BOARD);
	}

	@Inject(method = "tick()V", require = 0, at = @At(value = "FIELD",
		target = "Lcom/simibubi/create/content/trains/display/FlapDisplayBlockEntity;isRunning:Z",
		opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER))
	private void create_railgen$runOnStationPower(CallbackInfo ci) {
		if (create_railgen$stationPowered)
			((FlapDisplayBlockEntity) (Object) this).isRunning = true;
	}
}
