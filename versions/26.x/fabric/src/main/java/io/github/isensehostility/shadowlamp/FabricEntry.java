package io.github.isensehostility.shadowlamp;

import java.util.function.BiFunction;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

public final class FabricEntry implements ModInitializer {
	@Override
	public void onInitialize() {
		ModContent.registerBlocks((name, block) -> Registry.register(BuiltInRegistries.BLOCK, Compat.id(name), block));
		ModContent.registerItems((name, item) -> Registry.register(BuiltInRegistries.ITEM, Compat.id(name), item));
		ModContent.registerBlockEntities(new Types(), (name, type) -> Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, Compat.id(name), type));
		CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.REDSTONE_BLOCKS).register(tab -> tab.accept(ModContent.shadowLampItem));
	}

	private static final class Types implements ModContent.BlockEntityTypeFactory {
		@Override
		public <T extends BlockEntity> BlockEntityType<T> create(BiFunction<BlockPos, BlockState, T> factory, Block block) {
			return FabricBlockEntityTypeBuilder.<T>create(factory::apply, block).build();
		}
	}
}
