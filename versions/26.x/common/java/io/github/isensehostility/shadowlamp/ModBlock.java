package io.github.isensehostility.shadowlamp;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.BlockHitResult;

/** Turns this Minecraft version's block callbacks into ones that are the same in every version. */
abstract class ModBlock extends BaseEntityBlock {
	protected ModBlock(Properties properties) {
		super(properties);
	}

	/** Right-clicked. Returns whether that did anything. */
	protected boolean onUse(BlockState state, Level level, BlockPos pos, Player player) {
		return false;
	}

	protected void onNeighborChanged(BlockState state, Level level, BlockPos pos) {
	}

	protected boolean blocksAllLight() {
		return false;
	}

	/** Whether a comparator can read something from this block. */
	protected boolean givesSignal() {
		return false;
	}

	protected int signal(BlockState state, Level level, BlockPos pos) {
		return 0;
	}

	/** Broken or replaced by another block. */
	protected void onRemoved(Level level, BlockPos pos) {
	}

	@Override
	public boolean hasAnalogOutputSignal(BlockState state) {
		return this.givesSignal();
	}

	@Override
	public int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos, Direction side) {
		return this.signal(state, level, pos);
	}

	@Override
	protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston) {
		this.onRemoved(level, pos);
	}

	@Override
	public InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		return this.onUse(state, level, pos, player) ? InteractionResult.SUCCESS : InteractionResult.PASS;
	}

	@Override
	public void neighborChanged(BlockState state, Level level, BlockPos pos, Block source, Orientation orientation, boolean movedByPiston) {
		this.onNeighborChanged(state, level, pos);
	}

	@Override
	public int getLightDampening(BlockState state) {
		return this.blocksAllLight() ? 15 : super.getLightDampening(state);
	}

	/** Minecraft asks for this up to 26.2 and no longer has it after that, so it can't be marked as an override. */
	protected MapCodec<? extends BaseEntityBlock> codec() {
		return MapCodec.unit(this);
	}
}
