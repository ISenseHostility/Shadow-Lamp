package io.github.isensehostility.shadowlamp;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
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
	public int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
		return this.signal(state, level, pos);
	}

	@Override
	public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
		super.onRemove(state, level, pos, newState, movedByPiston);
		if (!state.is(newState.getBlock())) {
			this.onRemoved(level, pos);
		}
	}

	@Override
	public InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		return this.onUse(state, level, pos, player) ? InteractionResult.sidedSuccess(level.isClientSide()) : InteractionResult.PASS;
	}

	@Override
	public void neighborChanged(BlockState state, Level level, BlockPos pos, Block source, BlockPos sourcePos, boolean movedByPiston) {
		this.onNeighborChanged(state, level, pos);
	}

	@Override
	public int getLightBlock(BlockState state, BlockGetter level, BlockPos pos) {
		return this.blocksAllLight() ? 15 : super.getLightBlock(state, level, pos);
	}

	/** Blocks with a block entity are invisible by default. */
	@Override
	public RenderShape getRenderShape(BlockState state) {
		return RenderShape.MODEL;
	}

	@Override
	protected MapCodec<? extends BaseEntityBlock> codec() {
		return MapCodec.unit(this);
	}
}
