package io.github.isensehostility.shadowlamp;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A wall block that is currently in shadow: black, and not really there. */
public class ShadowBlock extends ModBlock {
	public ShadowBlock(Properties properties) {
		super(properties);
	}

	/** Nothing to click on or hit, so a hole can't be mined and its hidden block can't be lost. */
	@Override
	public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return Shapes.empty();
	}

	/** Still a wall to whatever is attached to it: rails, redstone and doors keep standing. */
	@Override
	public VoxelShape getBlockSupportShape(BlockState state, BlockGetter level, BlockPos pos) {
		return Shapes.block();
	}

	@Override
	public boolean skipRendering(BlockState state, BlockState neighbor, Direction direction) {
		return neighbor.is(this) || super.skipRendering(state, neighbor, direction);
	}

	/** Redstone still goes through a hole, or comes out of it, as if its block was there. */
	static boolean conductsRedstone(BlockState state, BlockGetter level, BlockPos pos) {
		return hidden(level, pos).isRedstoneConductor(level, pos);
	}

	@Override
	public int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction side) {
		return hidden(level, pos).getSignal(level, pos, side);
	}

	@Override
	public int getDirectSignal(BlockState state, BlockGetter level, BlockPos pos, Direction side) {
		return hidden(level, pos).getDirectSignal(level, pos, side);
	}

	@Override
	protected void onNeighborChanged(BlockState state, Level level, BlockPos pos) {
		if (level.getBlockEntity(pos) instanceof ShadowBlockEntity shadow) {
			shadow.missSomething();
		}
	}

	/** Air if nobody knows, like the game on the player's side. */
	private static BlockState hidden(BlockGetter level, BlockPos pos) {
		return level.getBlockEntity(pos) instanceof ShadowBlockEntity shadow ? shadow.original() : Blocks.AIR.defaultBlockState();
	}

	/** As dark as the wall it replaces, so no light leaks through and nothing has to be relit. */
	@Override
	protected boolean blocksAllLight() {
		return true;
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new ShadowBlockEntity(pos, state);
	}

	@Override
	public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
		return level.isClientSide() ? null : createTickerHelper(type, ModContent.shadowEntity, ShadowBlockEntity::serverTick);
	}
}
