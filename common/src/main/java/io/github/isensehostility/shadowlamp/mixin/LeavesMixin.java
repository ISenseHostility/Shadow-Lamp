package io.github.isensehostility.shadowlamp.mixin;

import io.github.isensehostility.shadowlamp.Holes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Leaves that can't find a log fall. They have to find the ones that are a hole right now as well. */
@Mixin(LeavesBlock.class)
abstract class LeavesMixin {
	@Inject(method = "updateDistance", at = @At("RETURN"), cancellable = true)
	private static void shadowlamp$findHiddenLogs(BlockState state, LevelAccessor level, BlockPos pos, CallbackInfoReturnable<BlockState> result) {
		int seen = result.getReturnValue().getValue(LeavesBlock.DISTANCE);
		int distance = Holes.distanceToLog(level, pos, seen);
		if (distance != seen) {
			result.setReturnValue(result.getReturnValue().setValue(LeavesBlock.DISTANCE, distance));
		}
	}
}
