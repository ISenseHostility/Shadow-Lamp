package io.github.isensehostility.shadowlamp;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** Hides how this Minecraft version reads and writes block entities. */
abstract class ModBlockEntity extends BlockEntity {
	protected ModBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
		super(type, pos, state);
	}

	protected abstract void save(SaveData.Writer data);

	protected abstract void load(SaveData.Reader data);

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		this.save(new SaveData.Writer() {
			@Override
			public void putInts(String key, int[] values) {
				output.putIntArray(key, values);
			}

			@Override
			public void putState(String key, BlockState state) {
				output.store(key, BlockState.CODEC, state);
			}
		});
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		this.load(new SaveData.Reader() {
			@Override
			public int[] getInts(String key) {
				return input.getIntArray(key).orElse(null);
			}

			@Override
			public BlockState getState(String key) {
				return input.read(key, BlockState.CODEC).orElseGet(Blocks.AIR::defaultBlockState);
			}
		});
	}
}
