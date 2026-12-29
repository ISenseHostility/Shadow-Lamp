package io.github.isensehostility.shadowlamp;

import java.util.Set;
import java.util.function.BiFunction;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

@Mod(ModContent.MOD_ID)
public final class NeoForgeEntry {
	public NeoForgeEntry(IEventBus modBus) {
		modBus.addListener(NeoForgeEntry::register);
		modBus.addListener(NeoForgeEntry::fillCreativeTab);
	}

	private static void register(RegisterEvent event) {
		event.register(Registries.BLOCK, registry -> ModContent.registerBlocks((name, block) -> registry.register(Compat.id(name), block)));
		event.register(Registries.ITEM, registry -> ModContent.registerItems((name, item) -> registry.register(Compat.id(name), item)));
		event.register(Registries.BLOCK_ENTITY_TYPE, registry -> ModContent.registerBlockEntities(new Types(), (name, type) -> registry.register(Compat.id(name), type)));
	}

	private static void fillCreativeTab(BuildCreativeModeTabContentsEvent event) {
		if (event.getTabKey() == CreativeModeTabs.REDSTONE_BLOCKS) {
			event.accept(ModContent.shadowLampItem);
		}
	}

	private static final class Types implements ModContent.BlockEntityTypeFactory {
		@Override
		public <T extends BlockEntity> BlockEntityType<T> create(BiFunction<BlockPos, BlockState, T> factory, Block block) {
			return new BlockEntityType<>(factory::apply, Set.of(block));
		}
	}
}
