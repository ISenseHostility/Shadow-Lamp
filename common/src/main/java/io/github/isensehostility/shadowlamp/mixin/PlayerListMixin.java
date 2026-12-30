package io.github.isensehostility.shadowlamp.mixin;

import io.github.isensehostility.shadowlamp.Holes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Logging out inside a hole puts you next to it, just before you are saved. */
@Mixin(PlayerList.class)
abstract class PlayerListMixin {
	@Inject(method = "remove", at = @At("HEAD"))
	private void shadowlamp$leaveHole(ServerPlayer player, CallbackInfo info) {
		Holes.leave(player);
	}
}
