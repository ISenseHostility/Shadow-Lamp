package io.github.isensehostility.shadowlamp;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;

/** An item for a block, with a few gray lines under its name that say what it does. */
class ModItem extends BlockItem {
	private final Component[] tooltip;

	ModItem(Block block, Properties properties, Component... tooltip) {
		super(block, properties);
		this.tooltip = tooltip;
	}

	@Override
	public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
		super.appendHoverText(stack, context, lines, flag);
		for (Component line : this.tooltip) {
			lines.add(line.copy().withStyle(ChatFormatting.GRAY));
		}
	}
}
