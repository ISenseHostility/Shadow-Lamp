package io.github.isensehostility.shadowlamp;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/** Hides how this Minecraft version reads and writes block entities. */
abstract class ModBlockEntity extends BlockEntity {
	protected ModBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
		super(type, pos, state);
	}

	protected abstract void save(SaveData.Writer data);

	protected abstract void load(SaveData.Reader data);

	@Override
	protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
		super.saveAdditional(tag, registries);
		this.save(new SaveData.Writer() {
			@Override
			public void putInts(String key, int[] values) {
				tag.putIntArray(key, values);
			}

			@Override
			public void putState(String key, BlockState state) {
				tag.put(key, NbtUtils.writeBlockState(state));
			}
		});
	}

	@Override
	public void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
		super.loadAdditional(tag, registries);
		this.load(new SaveData.Reader() {
			@Override
			public int[] getInts(String key) {
				return tag.contains(key, Tag.TAG_INT_ARRAY) ? tag.getIntArray(key) : null;
			}

			@Override
			public BlockState getState(String key) {
				return NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), tag.getCompound(key));
			}
		});
	}
}
