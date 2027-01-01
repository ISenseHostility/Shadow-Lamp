package io.github.isensehostility.shadowlamp;

import java.util.function.BiConsumer;
import java.util.function.BiFunction;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Everything the mod adds to the game. Each loader calls the register methods when its registries are open, in this
 * order: blocks, items, block entities.
 */
public final class ModContent {
	public static final String MOD_ID = "shadowlamp";

	/** Blocks that never turn into shadow, on top of the built-in rules in {@link ShadowRules}. */
	public static final TagKey<Block> SHADOW_PROOF = TagKey.create(Registries.BLOCK, Compat.id("shadow_proof"));

	public static Block shadowLamp;
	/** The hole itself. It has no item: only a lamp can make one. */
	public static Block shadow;
	public static Item shadowLampItem;
	public static BlockEntityType<ShadowLampBlockEntity> shadowLampEntity;
	public static BlockEntityType<ShadowBlockEntity> shadowEntity;

	private ModContent() {
	}

	public static void registerBlocks(BiConsumer<String, Block> registry) {
		shadowLamp = new ShadowLampBlock(Compat.lampProperties("shadow_lamp").lightLevel(state -> state.getValue(ShadowLampBlock.LIT) ? 15 : 0));
		shadow = new ShadowBlock(Compat.shadowProperties("shadow").isRedstoneConductor(ShadowBlock::conductsRedstone));
		registry.accept("shadow_lamp", shadowLamp);
		registry.accept("shadow", shadow);
	}

	public static void registerItems(BiConsumer<String, Item> registry) {
		shadowLampItem = new ModItem(shadowLamp, Compat.itemProperties("shadow_lamp"),
			Component.translatable("block.shadowlamp.shadow_lamp.tooltip.shadows"),
			Component.translatable("block.shadowlamp.shadow_lamp.tooltip.switch"));
		registry.accept("shadow_lamp", shadowLampItem);
	}

	public static void registerBlockEntities(BlockEntityTypeFactory factory, BiConsumer<String, BlockEntityType<?>> registry) {
		shadowLampEntity = factory.create(ShadowLampBlockEntity::new, shadowLamp);
		shadowEntity = factory.create(ShadowBlockEntity::new, shadow);
		registry.accept("shadow_lamp", shadowLampEntity);
		registry.accept("shadow", shadowEntity);
	}

	/** Every loader opens up the game's own constructor in a different way. */
	public interface BlockEntityTypeFactory {
		<T extends BlockEntity> BlockEntityType<T> create(BiFunction<BlockPos, BlockState, T> factory, Block block);
	}
}
