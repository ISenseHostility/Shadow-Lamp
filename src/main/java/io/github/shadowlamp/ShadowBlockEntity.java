package io.github.shadowlamp;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;

/**
 * Remembers the block a shadow is hiding and puts it back.
 *
 * <p>Lamps have to keep asking for a hole to stay open. If they stop for any reason (the shadow moved, the lamp was
 * switched off, broken or unloaded), the hole closes by itself, so a wall can never be left with a permanent hole.
 */
public class ShadowBlockEntity extends BlockEntity {
	/** How long a hole outlives its shadow, in ticks. Smooths over the edge of a moving shadow. */
	static final int LINGER_TICKS = 4;

	/** Swap the block without telling the neighbors, so torches stay on and sand doesn't fall. */
	private static final int SILENT = Block.UPDATE_CLIENTS
		| Block.UPDATE_KNOWN_SHAPE
		| Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS
		| Block.UPDATE_SKIP_ON_PLACE;

	private BlockState original = Blocks.AIR.defaultBlockState();
	private long openUntil;

	public ShadowBlockEntity(BlockPos pos, BlockState state) {
		super(ShadowLampMod.SHADOW_ENTITY, pos, state);
	}

	/** Opens a hole here, or keeps an existing one open a little longer. */
	static void cast(Level level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		if (!state.is(ShadowLampMod.SHADOW)) {
			if (!ShadowRules.canOpen(level, pos, state)) {
				return;
			}
			level.setBlock(pos, ShadowLampMod.SHADOW.defaultBlockState(), SILENT);
			if (level.getBlockEntity(pos) instanceof ShadowBlockEntity shadow) {
				shadow.original = state;
				shadow.setChanged();
			}
		}
		if (level.getBlockEntity(pos) instanceof ShadowBlockEntity shadow) {
			shadow.openUntil = level.getGameTime() + LINGER_TICKS;
		}
	}

	static void serverTick(Level level, BlockPos pos, BlockState state, ShadowBlockEntity shadow) {
		if (level.getGameTime() > shadow.openUntil && !shadow.isOccupied(level)) {
			level.setBlock(pos, shadow.original, SILENT);
		}
	}

	private boolean isOccupied(Level level) {
		return !level.getEntities((Entity) null, new AABB(this.worldPosition), ShadowRules::castsShadow).isEmpty();
	}

	BlockState original() {
		return this.original;
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.store("original", BlockState.CODEC, this.original);
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		this.original = input.read("original", BlockState.CODEC).orElseGet(Blocks.AIR::defaultBlockState);
	}
}
