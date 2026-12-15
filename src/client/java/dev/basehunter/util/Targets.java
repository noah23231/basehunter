package dev.basehunter.util;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class Targets {
	private Targets() { }

	public record Filter(boolean players, boolean hostile, boolean passive, boolean ignoreFriends, boolean ignoreInvisible, boolean needLos, String priority) { }

	/** Closest distance from the player's eye to the entity's hitbox. */
	public static double dist(Player p, Entity e) {
		Vec3 eye = p.getEyePosition();
		AABB b = e.getBoundingBox();
		double dx = Math.max(Math.max(b.minX - eye.x, 0), eye.x - b.maxX);
		double dy = Math.max(Math.max(b.minY - eye.y, 0), eye.y - b.maxY);
		double dz = Math.max(Math.max(b.minZ - eye.z, 0), eye.z - b.maxZ);
		return Math.sqrt(dx * dx + dy * dy + dz * dz);
	}

	public static LivingEntity best(Minecraft mc, double range, Filter f) {
		Player me = mc.player;
		LivingEntity best = null;
		double bestKey = Double.MAX_VALUE;
		for (Entity e : mc.level.entitiesForRendering()) {
			if (!(e instanceof LivingEntity le) || e == me || !le.isAlive()) continue;
			if (le.isSpectator()) continue;
			boolean ok;
			if (e instanceof Player pl) {
				ok = f.players() && !(f.ignoreFriends() && Friends.is(pl.getName().getString()));
			} else if (e instanceof Enemy) ok = f.hostile();
			else if (e instanceof Mob) ok = f.passive();
			else ok = false;
			if (!ok) continue;
			if (f.ignoreInvisible() && le.isInvisible()) continue;
			double d = dist(me, le);
			if (d > range) continue;
			if (f.needLos() && !me.hasLineOfSight(le)) continue;
			double key = switch (f.priority()) {
				case "Lowest HP" -> le.getHealth();
				case "Highest HP" -> -le.getHealth();
				default -> d;
			};
			if (key < bestKey) { bestKey = key; best = le; }
		}
		return best;
	}
}
