package io.github.isensehostility.shadowlamp;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;

/** The lamp. Right-click or redstone switches it; {@link ShadowLampBlockEntity} does the work while it is lit. */
public class ShadowLampBlock extends ModBlock {
	public static final EnumProperty<Direction> FACING = BlockStateProperties.FACING;
	public static final BooleanProperty LIT = BlockStateProperties.LIT;
	public static final BooleanProperty POWERED = BlockStateProperties.POWERED;

	public ShadowLampBlock(Properties properties) {
		super(properties);
		this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(LIT, false).setValue(POWERED, false));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, LIT, POWERED);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		boolean signal = context.getLevel().hasNeighborSignal(context.getClickedPos());
		return this.defaultBlockState()
			.setValue(FACING, context.getNearestLookingDirection().getOpposite())
			.setValue(LIT, signal)
			.setValue(POWERED, signal);
	}

	@Override
	protected boolean onUse(BlockState state, Level level, BlockPos pos, Player player) {
		if (!level.isClientSide()) {
			boolean lit = !state.getValue(LIT);
			this.switchTo(state, level, pos, lit);
			if (lit && level.getBlockEntity(pos) instanceof ShadowLampBlockEntity lamp && lamp.litBlockCount() == 0) {
				Compat.showOverlay(player, Component.translatable("block.shadowlamp.shadow_lamp.nothing_lit"));
			}
			if (lit) {
				Compat.award(player, "lamp");
			}
		}
		return true;
	}

	@Override
	protected void onNeighborChanged(BlockState state, Level level, BlockPos pos) {
		if (level.isClientSide()) {
			return;
		}
		boolean signal = level.hasNeighborSignal(pos);
		if (signal != state.getValue(POWERED)) {
			state = state.setValue(POWERED, signal);
			if (signal != state.getValue(LIT)) {
				this.switchTo(state, level, pos, signal);
			} else {
				level.setBlock(pos, state, Block.UPDATE_CLIENTS);
			}
		}
	}

	@Override
	protected boolean givesSignal() {
		return true;
	}

	@Override
	protected int signal(BlockState state, Level level, BlockPos pos) {
		return state.getValue(LIT) && level.getBlockEntity(pos) instanceof ShadowLampBlockEntity lamp ? lamp.signal() : 0;
	}

	/** A comparator can also read through a block, and that one doesn't notice by itself. */
	@Override
	protected void onRemoved(Level level, BlockPos pos) {
		level.updateNeighbourForOutputSignal(pos, this);
	}

	private void switchTo(BlockState state, Level level, BlockPos pos, boolean lit) {
		level.setBlock(pos, state.setValue(LIT, lit), Block.UPDATE_CLIENTS);
		level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.3F, lit ? 0.6F : 0.5F);
		if (level.getBlockEntity(pos) instanceof ShadowLampBlockEntity lamp) {
			if (lit) {
				lamp.memorize();
			} else {
				lamp.forget();
			}
		}
	}

	@Override
	public BlockState rotate(BlockState state, Rotation rotation) {
		return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
	}

	@Override
	public BlockState mirror(BlockState state, Mirror mirror) {
		return state.rotate(mirror.getRotation(state.getValue(FACING)));
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new ShadowLampBlockEntity(pos, state);
	}

	@Override
	public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
		return level.isClientSide() || !state.getValue(LIT)
			? null
			: createTickerHelper(type, ModContent.shadowLampEntity, ShadowLampBlockEntity::serverTick);
	}
}
