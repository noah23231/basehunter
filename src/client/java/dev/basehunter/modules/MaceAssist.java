package dev.basehunter.modules;

import dev.basehunter.core.Module;
import dev.basehunter.core.Setting;
import dev.basehunter.util.Inv;
import dev.basehunter.util.Targets;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;

/**
 * Attacks a target while you are falling with a mace in the hotbar. Uses the normal attack path
 * (MultiPlayerGameMode.attack); it does not spoof fall distance or movement packets.
 */
public final class MaceAssist extends Module {
	private final Setting.Bool auto = add(new Setting.Bool("Auto smash", "Attack automatically while falling onto a valid target.", true));
	private final Setting.Num range = add(new Setting.Num("Attack range", "Max distance to the target's hitbox.", 3.0, 2.0, 6.0, 0.1));
	private final Setting.Num minFall = add(new Setting.Num("Min fall distance", "Vanilla needs more than 1.5 blocks for the smash bonus.", 2.5, 1.6, 60, 0.5));
	private final Setting.Num maxFall = add(new Setting.Num("Max fall distance", "Stop attacking above this (0 = no limit). Lets you avoid your own fall damage.", 0, 0, 200, 1));
	private final Setting.Bool needDown = add(new Setting.Bool("Only while descending", "Require downward motion.", true));
	private final Setting.Num cooldown = add(new Setting.Num("Cooldown threshold", "Attack only when the attack-strength meter is at least this.", 0.95, 0.1, 1.0, 0.05));
	private final Setting.Bool skipLiquid = add(new Setting.Bool("Skip in water / on ladders", "Do not attack while swimming or climbing.", true));
	private final TargetSettings tgt = new TargetSettings(s -> add(s));
	private final Setting.Bool swap = add(new Setting.Bool("Auto swap to mace", "Switch to a mace in your hotbar when attacking.", true));
	private final Setting.Choice pref = add(new Setting.Choice("Mace choice", "Auto = Breach vs armored targets, Density on long falls, else the best total. Held = never change if already holding a mace.", "Auto", "Auto", "Density", "Breach", "Held first").showIf(swap::on));
	private final Setting.Num breachArmor = add(new Setting.Num("Breach if armor ≥", "In Auto mode, prefer the Breach mace when target armor points reach this.", 10, 0, 20, 1).showIf(swap::on));
	private final Setting.Num densityFall = add(new Setting.Num("Density if fall ≥", "In Auto mode, prefer the Density mace when fall distance reaches this.", 8, 2, 60, 1).showIf(swap::on));
	private final Setting.Bool swapBack = add(new Setting.Bool("Swap back", "Return to your previous hotbar slot after the attack.", true).showIf(swap::on));
	private final Setting.Num swapBackDelay = add(new Setting.Num("Swap back delay (ticks)", "Wait this long before switching back.", 2, 0, 20, 1).showIf(swapBack::on));
	private final Setting.Bool swing = add(new Setting.Bool("Swing arm", "Play the swing animation on attack.", true));

	private int backSlot = -1, backTimer;

	public MaceAssist() { super("Mace Assist", "Auto-smash with mace timing, density/breach selection and target filters.", Category.COMBAT); }

	@Override protected void onDisable() { backSlot = -1; }
	@Override public void onWorldChange() { backSlot = -1; }

	private static boolean isMace(ItemStack s) { return !s.isEmpty() && Inv.itemPath(s).equals("mace"); }

	@Override public void onTick(Minecraft mc) {
		Player p = mc.player;
		if (backSlot >= 0 && --backTimer <= 0) { Inv.select(mc, backSlot); backSlot = -1; }
		if (!auto.on() || mc.screen != null || mc.gameMode == null) return;
		if (p.onGround() || p.isPassenger()) return;
		if (skipLiquid.on() && (p.isInWater() || p.onClimbable())) return;
		double fd = p.fallDistance;
		if (fd < minFall.d() || (maxFall.d() > 0 && fd > maxFall.d())) return;
		if (needDown.on() && p.getDeltaMovement().y > -0.08) return;
		if (p.getAttackStrengthScale(0.5f) < cooldown.f()) return;

		LivingEntity target = Targets.best(mc, range.d(), tgt.filter());
		if (target == null) return;

		int prev = Inv.selected(mc);
		int slot = swap.on() ? pickMace(mc, target, fd, prev) : (isMace(p.getInventory().getItem(prev)) ? prev : -1);
		if (slot < 0) return;
		if (slot != prev) {
			Inv.select(mc, slot);
			if (swapBack.on() && swap.on()) { backSlot = prev; backTimer = swapBackDelay.i(); }
		}
		mc.gameMode.attack(p, target);
		if (swing.on()) p.swing(InteractionHand.MAIN_HAND);
	}

	private int pickMace(Minecraft mc, LivingEntity target, double fall, int held) {
		var inv = mc.player.getInventory();
		boolean holding = isMace(inv.getItem(held));
		if (holding && pref.is("Held first")) return held;
		int best = -1; double bestScore = -1;
		boolean breachWanted = pref.is("Breach") || (pref.is("Auto") && target.getArmorValue() >= breachArmor.i());
		boolean densityWanted = pref.is("Density") || (pref.is("Auto") && fall >= densityFall.d());
		for (int i = 0; i < 9; i++) {
			ItemStack s = inv.getItem(i);
			if (!isMace(s)) continue;
			int dens = Inv.enchLevel(mc, s, Enchantments.DENSITY), br = Inv.enchLevel(mc, s, Enchantments.BREACH);
			double sc = dens + br + (i == held ? 0.01 : 0);
			if (breachWanted && !densityWanted) sc = br * 10 + dens;
			else if (densityWanted && !breachWanted) sc = dens * 10 + br;
			else if (breachWanted) sc = br * 10 + dens * 5;
			sc += (i == held ? 0.01 : 0);
			if (sc > bestScore) { bestScore = sc; best = i; }
		}
		return best;
	}
}
