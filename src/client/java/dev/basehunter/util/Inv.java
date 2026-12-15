package dev.basehunter.util;

import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

public final class Inv {
	private Inv() { }

	public static String itemPath(ItemStack s) { return BuiltInRegistries.ITEM.getKey(s.getItem()).getPath(); }

	public static int enchLevel(Minecraft mc, ItemStack s, ResourceKey<Enchantment> key) {
		try {
			Holder<Enchantment> h = mc.level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key);
			return EnchantmentHelper.getItemEnchantmentLevel(h, s);
		} catch (Throwable t) { return 0; }
	}

	public static int selected(Minecraft mc) { return mc.player.getInventory().getSelectedSlot(); }

	/** switches the client hotbar slot; vanilla sends the carried-item packet itself before the next action. */
	public static void select(Minecraft mc, int slot) {
		if (slot < 0 || slot > 8 || slot == selected(mc)) return;
		Inventory inv = mc.player.getInventory();
		inv.setSelectedSlot(slot);
	}
}
