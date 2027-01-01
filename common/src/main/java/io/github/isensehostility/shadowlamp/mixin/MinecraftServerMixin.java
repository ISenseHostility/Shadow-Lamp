package io.github.isensehostility.shadowlamp.mixin;

import io.github.isensehostility.shadowlamp.Holes;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A server of 1.20.1 that stops saves its players without logging them out. */
@Mixin(MinecraftServer.class)
abstract class MinecraftServerMixin {
	@Inject(method = "stopServer", at = @At("HEAD"))
	private void shadowlamp$leaveHoles(CallbackInfo info) {
		Holes.leaveAll((MinecraftServer) (Object) this);
	}
}
