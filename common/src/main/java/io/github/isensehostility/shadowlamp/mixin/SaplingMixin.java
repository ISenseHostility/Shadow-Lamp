package io.github.isensehostility.shadowlamp.mixin;

import io.github.isensehostility.shadowlamp.Holes;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A tree turns the ground under it into dirt, and the block a hole is hiding would be lost. So saplings wait. */
@Mixin(SaplingBlock.class)
abstract class SaplingMixin {
	@Inject(method = "advanceTree", at = @At("HEAD"), cancellable = true)
	private void shadowlamp$waitForTheGround(ServerLevel level, BlockPos pos, BlockState state, RandomSource random, CallbackInfo info) {
		if (Holes.areUnder(level, pos)) {
			info.cancel();
		}
	}
}
