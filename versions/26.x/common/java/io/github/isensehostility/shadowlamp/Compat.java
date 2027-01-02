package io.github.isensehostility.shadowlamp;

import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.shapes.VoxelShape;

/** The handful of calls that are spelled differently in this Minecraft version. */
final class Compat {
	private static final int SILENT = Block.UPDATE_CLIENTS
		| Block.UPDATE_KNOWN_SHAPE
		| Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS
		| Block.UPDATE_SKIP_ON_PLACE;

	private Compat() {
	}

	static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(ModContent.MOD_ID, path);
	}

	/** Breaks and sounds like a redstone lamp. */
	static BlockBehaviour.Properties lampProperties(String name) {
		return BlockBehaviour.Properties.ofFullCopy(Blocks.REDSTONE_LAMP)
			.mapColor(MapColor.COLOR_PURPLE)
			.setId(ResourceKey.create(Registries.BLOCK, id(name)));
	}

	static BlockBehaviour.Properties shadowProperties(String name) {
		return BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_BLACK)
			.strength(-1.0F, 3600000.0F)
			.noCollision()
			.noLootTable()
			// Full support for a torch is no floor for a mob.
			.isValidSpawn((state, level, pos, type) -> false)
			// Paintings and the like must still count the wall as a wall while it is open.
			.forceSolidOn()
			.setId(ResourceKey.create(Registries.BLOCK, id(name)));
	}

	static Item.Properties itemProperties(String name) {
		return new Item.Properties().useBlockDescriptionPrefix().setId(ResourceKey.create(Registries.ITEM, id(name)));
	}

	/** Boats and minecarts. */
	static boolean isVehicle(Entity entity) {
		return entity instanceof VehicleEntity;
	}

	static VoxelShape occlusionShape(Level level, BlockPos pos, BlockState state) {
		return state.getOcclusionShape();
	}

	/** Swaps a block without its neighbors noticing, so torches stay on and sand doesn't fall. */
	static void swapSilently(Level level, BlockPos pos, BlockState state) {
		level.setBlock(pos, state, SILENT);
	}

	/** Tells only this block that something next to it changed. */
	static void lookAround(Level level, BlockPos pos, BlockState state) {
		level.neighborChanged(pos, state.getBlock(), null);
	}

	/** What a comparator reads from a block. */
	static int readSignal(Level level, BlockPos pos, BlockState state) {
		return state.getAnalogOutputSignal(level, pos, Direction.NORTH);
	}

	/** Shows a line of text above the hotbar. */
	static void showOverlay(Player player, Component message) {
		player.sendOverlayMessage(message);
	}

	/** Gives a player one of the mod's advancements, unless a data pack took it out. */
	static void award(Player player, String name) {
		if (player instanceof ServerPlayer serverPlayer) {
			AdvancementHolder advancement = player.level().getServer().getAdvancements().get(id(name));
			if (advancement != null) {
				serverPlayer.getAdvancements().award(advancement, "done");
			}
		}
	}
}
