package io.github.shadowlamp;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/** What blocks the light, and what a shadow is allowed to open. */
final class ShadowRules {
	private ShadowRules() {
	}

	/** Players, mobs, armor stands, boats and minecarts. Dropped items, arrows and paintings don't count. */
	static boolean castsShadow(Entity entity) {
		return (entity instanceof LivingEntity || entity instanceof VehicleEntity)
			&& entity.isAlive()
			&& !entity.isSpectator()
			&& entity.getBoundingBox().getSize() > 0.0;
	}

	/** Glass, leaves, torches and other see-through blocks let the light pass. */
	static boolean castsShadow(BlockState state) {
		return state.canOcclude();
	}

	/** Only plain, full, breakable blocks can open. Containers are out because they hold a block entity. */
	static boolean canOpen(BlockGetter level, BlockPos pos, BlockState state) {
		return state.canOcclude()
			&& state.isCollisionShapeFullBlock(level, pos)
			&& !state.hasBlockEntity()
			&& state.getDestroySpeed(level, pos) >= 0.0F
			&& !state.is(ShadowLampMod.SHADOW_PROOF);
	}

	/** The block at a position, seeing through any hole that is currently open there. */
	static BlockState solidState(Level level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		return state.is(ShadowLampMod.SHADOW) && level.getBlockEntity(pos) instanceof ShadowBlockEntity shadow ? shadow.original() : state;
	}
}
