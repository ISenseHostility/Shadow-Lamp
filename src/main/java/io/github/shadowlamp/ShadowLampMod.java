package io.github.shadowlamp;

import java.util.function.Function;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

public final class ShadowLampMod implements ModInitializer {
	public static final String MOD_ID = "shadowlamp";

	/** Blocks that never turn into shadow, on top of the built-in rules in {@link ShadowRules}. */
	public static final TagKey<Block> SHADOW_PROOF = TagKey.create(Registries.BLOCK, id("shadow_proof"));

	public static final Block SHADOW_LAMP = registerBlock(
		"shadow_lamp",
		ShadowLampBlock::new,
		BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_PURPLE)
			.lightLevel(state -> state.getValue(ShadowLampBlock.LIT) ? 15 : 0)
			.strength(0.3F)
			.sound(BlockSoundSets.GLASS)
	);

	/** The hole itself. It has no item: only a lamp can make one. */
	public static final Block SHADOW = registerBlock(
		"shadow",
		ShadowBlock::new,
		BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_BLACK)
			.strength(-1.0F, 3600000.0F)
			.noCollision()
			.noLootTable()
			.noTerrainParticles()
			// Paintings and the like must still count the wall as a wall while it is open.
			.forceSolidOn()
			.isValidSpawn((state, level, pos, type) -> false)
			.isSuffocating((state, level, pos) -> false)
			.isViewBlocking((state, level, pos, box) -> false)
			.isRedstoneConductor((state, level, pos) -> false)
			.pushReaction(PushReaction.IMMOVEABLE)
	);

	public static final Item SHADOW_LAMP_ITEM = registerItem("shadow_lamp", p -> new BlockItem(SHADOW_LAMP, p));

	public static final BlockEntityType<ShadowLampBlockEntity> SHADOW_LAMP_ENTITY = Registry.register(
		BuiltInRegistries.BLOCK_ENTITY_TYPE,
		id("shadow_lamp"),
		FabricBlockEntityTypeBuilder.create(ShadowLampBlockEntity::new, SHADOW_LAMP).build()
	);

	public static final BlockEntityType<ShadowBlockEntity> SHADOW_ENTITY = Registry.register(
		BuiltInRegistries.BLOCK_ENTITY_TYPE,
		id("shadow"),
		FabricBlockEntityTypeBuilder.create(ShadowBlockEntity::new, SHADOW).build()
	);

	@Override
	public void onInitialize() {
		CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.REDSTONE_BLOCKS).register(output -> output.accept(SHADOW_LAMP_ITEM));
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}

	private static Block registerBlock(String name, Function<BlockBehaviour.Properties, Block> factory, BlockBehaviour.Properties properties) {
		ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, id(name));
		return Registry.register(BuiltInRegistries.BLOCK, key, factory.apply(properties.setId(key)));
	}

	private static Item registerItem(String name, Function<Item.Properties, Item> factory) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id(name));
		return Registry.register(BuiltInRegistries.ITEM, key, factory.apply(new Item.Properties().useBlockDescriptionPrefix().setId(key)));
	}
}
