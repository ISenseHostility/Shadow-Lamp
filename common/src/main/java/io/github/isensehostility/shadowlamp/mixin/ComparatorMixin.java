package io.github.isensehostility.shadowlamp.mixin;

import io.github.isensehostility.shadowlamp.Holes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Comparators keep reading a block, like a copper bulb, while it is a hole. */
@Mixin(ComparatorBlock.class)
abstract class ComparatorMixin {
	@Inject(method = "getInputSignal", at = @At("RETURN"), cancellable = true)
	private void shadowlamp$readHiddenBlocks(Level level, BlockPos pos, BlockState state, CallbackInfoReturnable<Integer> result) {
		int signal = Holes.readByComparator(level, pos, state.getValue(BlockStateProperties.HORIZONTAL_FACING), result.getReturnValueI());
		if (signal != result.getReturnValueI()) {
			result.setReturnValue(signal);
		}
	}
}
