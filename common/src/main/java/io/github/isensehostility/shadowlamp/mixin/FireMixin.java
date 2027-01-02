package io.github.isensehostility.shadowlamp.mixin;

import io.github.isensehostility.shadowlamp.Holes;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A fire on netherrack burns forever, but it would go out on a hole. So it waits until it can see what it burns on. */
@Mixin(FireBlock.class)
abstract class FireMixin {
	@Inject(method = "tick", at = @At("HEAD"), cancellable = true)
	private void shadowlamp$waitForTheGround(BlockState state, ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo info) {
		if (Holes.isAt(level, pos.below())) {
			// As long as a fire always waits.
			level.scheduleTick(pos, (Block) (Object) this, 30 + random.nextInt(10));
			info.cancel();
		}
	}
}
