package io.github.isensehostility.shadowlamp;

import java.util.function.Consumer;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.block.Block;

/** An item for a block, with a few gray lines under its name that say what it does. */
class ModItem extends BlockItem {
	private final Component[] tooltip;

	ModItem(Block block, Properties properties, Component... tooltip) {
		super(block, properties);
		this.tooltip = tooltip;
	}

	@Override
	@SuppressWarnings("deprecation")
	public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display, Consumer<Component> lines, TooltipFlag flag) {
		super.appendHoverText(stack, context, display, lines, flag);
		for (Component line : this.tooltip) {
			lines.accept(line.copy().withStyle(ChatFormatting.GRAY));
		}
	}
}
