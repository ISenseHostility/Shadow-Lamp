package io.github.isensehostility.shadowlamp.mixin;

import io.github.isensehostility.shadowlamp.Holes;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.grower.AbstractTreeGrower;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Azaleas grow into a tree without being a sapling. They have to wait for the ground as well. */
@Mixin(AbstractTreeGrower.class)
abstract class TreeGrowerMixin {
	@Inject(method = "growTree", at = @At("HEAD"), cancellable = true)
	private void shadowlamp$waitForTheGround(ServerLevel level, ChunkGenerator generator, BlockPos pos, BlockState state, RandomSource random, CallbackInfoReturnable<Boolean> result) {
		if (Holes.areUnder(level, pos)) {
			result.setReturnValue(false);
		}
	}
}
