package io.github.isensehostility.shadowlamp.mixin;

import io.github.isensehostility.shadowlamp.Holes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keeps flowers, redstone and the like in place while the block that holds them is a hole. */
@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class BlockStateMixin {
	@Inject(method = "canSurvive", at = @At("RETURN"), cancellable = true)
	private void shadowlamp$holdOnToHoles(LevelReader level, BlockPos pos, CallbackInfoReturnable<Boolean> result) {
		if (!result.getReturnValueZ() && level instanceof Level world && Holes.holdsOn((BlockState) (Object) this, world, pos)) {
			result.setReturnValue(true);
		}
	}
}
