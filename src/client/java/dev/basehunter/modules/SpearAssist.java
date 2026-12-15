package dev.basehunter.modules;

import dev.basehunter.core.Module;
import dev.basehunter.core.Setting;
import dev.basehunter.util.Inv;
import dev.basehunter.util.Targets;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Spear helper (1.21.11+ spears). Items are detected by registry name ending in "_spear".
 * Charge = holds the use key (right click), Jab = normal attack. All timings/ranges below are tunables, NOT values read
 * from the game: check them against your server and adjust.
 */
public final class SpearAssist extends Module {
	private static final String[] TIER = {"netherite", "diamond", "iron", "copper", "golden", "stone", "wooden"};

	private final Setting.Choice mode = add(new Setting.Choice("Mode", "Charge = hold use key near a target, Jab = normal attacks, Both = jab when close, charge otherwise.", "Both", "Charge", "Jab", "Both"));
	private final Setting.Num engage = add(new Setting.Num("Engage range", "Start charging when the target is within this distance.", 6.0, 2.0, 16.0, 0.5));
	private final Setting.Num jabRange = add(new Setting.Num("Jab range", "Max distance for a jab attack.", 3.5, 2.0, 6.0, 0.1));
	private final Setting.Num holdMax = add(new Setting.Num("Max hold (ticks)", "Release the use key after this many ticks of charging.", 25, 5, 100, 1));
	private final Setting.Num pause = add(new Setting.Num("Pause between charges (ticks)", "Wait after releasing before charging again.", 10, 0, 60, 1));
	private final Setting.Bool releaseFar = add(new Setting.Bool("Release when target leaves", "Stop charging if the target is farther than engage range + 2.", true));
	private final Setting.Bool sprint = add(new Setting.Bool("Sprint while charging", "Hold the sprint key during a charge (more speed = more damage).", true));
	private final Setting.Bool aim = add(new Setting.Bool("Aim assist", "Rotate smoothly toward the target while engaged.", true));
	private final Setting.Num aimSpeed = add(new Setting.Num("Aim speed (deg/tick)", "Max rotation per tick.", 18, 2, 90, 1).showIf(aim::on));
	private final Setting.Num aimTol = add(new Setting.Num("Aim tolerance (deg)", "Only start a charge/jab when your view is within this many degrees of the target.", 12, 1, 90, 1));
	private final Setting.Bool lowAim = add(new Setting.Bool("Aim at feet-to-chest", "Aim a bit below the eye line (hits grounded targets more reliably).", false).showIf(aim::on));
	private final TargetSettings tgt = new TargetSettings(s -> add(s));
	private final Setting.Bool swap = add(new Setting.Bool("Auto swap to spear", "Switch to the best spear in your hotbar when engaging.", true));
	private final Setting.Bool swapBack = add(new Setting.Bool("Swap back", "Return to the previous slot when the target is gone.", true).showIf(swap::on));

	private boolean charging, sprintHeld;
	private int held, cool, prevSlot = -1;

	public SpearAssist() { super("Spear Assist", "Auto charge / jab with a spear, optional aim assist and target filters.", Category.COMBAT); }

	@Override protected void onDisable() { release(Minecraft.getInstance()); }
	@Override public void onWorldChange() { charging = false; sprintHeld = false; prevSlot = -1; }

	private static boolean isSpear(ItemStack s) { return !s.isEmpty() && Inv.itemPath(s).endsWith("_spear"); }

	private void release(Minecraft mc) {
		if (mc == null || mc.options == null) return;
		if (charging) mc.options.keyUse.setDown(false);
		if (sprintHeld) mc.options.keySprint.setDown(false);
		charging = false; sprintHeld = false;
	}

	@Override public void onTick(Minecraft mc) {
		Player p = mc.player;
		if (cool > 0) cool--;
		if (mc.screen != null || mc.gameMode == null) { release(mc); return; }
		LivingEntity target = Targets.best(mc, engage.d() + (releaseFar.on() ? 2.0 : 0), tgt.filter());
		if (target == null) {
			release(mc);
			if (swapBack.on() && prevSlot >= 0) { Inv.select(mc, prevSlot); prevSlot = -1; }
			return;
		}
		int slot = bestSpear(mc);
		if (slot < 0) { release(mc); return; }
		if (swap.on() && slot != Inv.selected(mc) && !isSpear(p.getInventory().getItem(Inv.selected(mc)))) {
			if (prevSlot < 0) prevSlot = Inv.selected(mc);
			Inv.select(mc, slot);
		}
		if (!isSpear(p.getInventory().getItem(Inv.selected(mc)))) { release(mc); return; }

		double dist = Targets.dist(p, target);
		Vec3 aimPos = lowAim.on() ? target.position().add(0, target.getBbHeight() * 0.5, 0) : target.getBoundingBox().getCenter();
		if (aim.on()) rotateToward(p, aimPos, aimSpeed.f());
		double err = angleError(p, aimPos);

		boolean canCharge = !mode.is("Jab"), canJab = !mode.is("Charge");

		if (charging) {
			held++;
			mc.options.keyUse.setDown(true);
			if (sprint.on()) { mc.options.keySprint.setDown(true); sprintHeld = true; }
			boolean tooFar = releaseFar.on() && dist > engage.d() + 2.0;
			if (held >= holdMax.i() || tooFar) { release(mc); cool = pause.i(); }
			return;
		}
		if (canJab && dist <= jabRange.d() && err <= aimTol.d() && p.getAttackStrengthScale(0.5f) >= 0.95f) {
			mc.gameMode.attack(p, target);
			p.swing(InteractionHand.MAIN_HAND);
			return;
		}
		if (canCharge && cool == 0 && dist <= engage.d() && (!canJab || dist > jabRange.d()) && err <= aimTol.d()) {
			charging = true; held = 0;
			mc.options.keyUse.setDown(true);
			if (sprint.on()) { mc.options.keySprint.setDown(true); sprintHeld = true; }
		}
	}

	private int bestSpear(Minecraft mc) {
		var inv = mc.player.getInventory();
		int best = -1, bestRank = Integer.MAX_VALUE;
		for (int i = 0; i < 9; i++) {
			ItemStack s = inv.getItem(i);
			if (!isSpear(s)) continue;
			String path = Inv.itemPath(s);
			int rank = TIER.length;
			for (int t = 0; t < TIER.length; t++) if (path.startsWith(TIER[t])) { rank = t; break; }
			if (rank < bestRank) { bestRank = rank; best = i; }
		}
		return best;
	}

	private static float[] angles(Player p, Vec3 to) {
		Vec3 eye = p.getEyePosition();
		double dx = to.x - eye.x, dy = to.y - eye.y, dz = to.z - eye.z;
		float yaw = (float) (Math.toDegrees(Math.atan2(-dx, dz)));
		float pitch = (float) (-Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
		return new float[]{yaw, pitch};
	}

	private static double angleError(Player p, Vec3 to) {
		float[] a = angles(p, to);
		return Math.hypot(Mth.wrapDegrees(a[0] - p.getYRot()), a[1] - p.getXRot());
	}

	private static void rotateToward(Player p, Vec3 to, float maxStep) {
		float[] a = angles(p, to);
		float dy = Mth.wrapDegrees(a[0] - p.getYRot()), dp = a[1] - p.getXRot();
		p.setYRot(p.getYRot() + Mth.clamp(dy, -maxStep, maxStep));
		p.setXRot(Mth.clamp(p.getXRot() + Mth.clamp(dp, -maxStep, maxStep), -90f, 90f));
	}
}
