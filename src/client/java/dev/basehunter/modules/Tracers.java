package dev.basehunter.modules;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import dev.basehunter.core.Module;
import dev.basehunter.core.Setting;
import dev.basehunter.util.Draw;
import dev.basehunter.util.Friends;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Lines from you to entities. Needs the Gizmos render backend (lines are not available in Geometry mode). */
public final class Tracers extends Module {
	private final Setting.Bool players = add(new Setting.Bool("Players", "Trace players.", true));
	private final Setting.Color playerC = add(new Setting.Color("Player color", "Colour of player lines.", "Red").showIf(players::on));
	private final Setting.Color friendC = add(new Setting.Color("Friend color", "Colour for names in config/basehunter-friends.txt.", "Lime").showIf(players::on));
	private final Setting.Bool hostile = add(new Setting.Bool("Hostile mobs", "Trace monsters.", false));
	private final Setting.Color hostileC = add(new Setting.Color("Hostile color", "Colour of monster lines.", "Magenta").showIf(hostile::on));
	private final Setting.Bool passive = add(new Setting.Bool("Passive mobs", "Trace animals/villagers.", false));
	private final Setting.Color passiveC = add(new Setting.Color("Passive color", "Colour of passive mob lines.", "Cyan").showIf(passive::on));
	private final Setting.Bool items = add(new Setting.Bool("Dropped items", "Trace item entities.", false));
	private final Setting.Color itemC = add(new Setting.Color("Item color", "Colour of item lines.", "Yellow").showIf(items::on));
	private final Setting.Choice origin = add(new Setting.Choice("Origin", "Crosshair = just in front of the camera, Feet = your position.", "Crosshair", "Crosshair", "Feet"));
	private final Setting.Choice aim = add(new Setting.Choice("Target point", "Where on the entity the line ends.", "Center", "Center", "Feet", "Eyes"));
	private final Setting.Num range = add(new Setting.Num("Range (blocks)", "Max distance.", 128, 8, 512, 8));
	private final Setting.Num maxLines = add(new Setting.Num("Max lines", "Nearest N entities only.", 20, 1, 200, 1));
	private final Setting.Num width = add(new Setting.Num("Line width", "Thickness.", 1.5, 1, 8, 0.5));
	private final Setting.Bool fade = add(new Setting.Bool("Fade with distance", "Farther lines are more transparent.", true));
	private final Setting.Bool through = add(new Setting.Bool("Through walls", "Draw on top of terrain.", true));

	public Tracers() { super("Tracers", "Lines to players, mobs and items with custom colours.", Category.ESP); }

	@Override public void onRender(Minecraft mc, LevelRenderContext ctx) {
		if (!Draw.supportsLinesAndText()) return;
		Vec3 eye = mc.player.getEyePosition();
		Vec3 from = origin.is("Feet") ? mc.player.position() : eye.add(mc.player.getViewVector(1.0f).scale(0.7));
		double r2 = range.d() * range.d();
		List<Entity> list = new ArrayList<>();
		for (Entity e : mc.level.entitiesForRendering()) {
			if (e == mc.player || e.isRemoved()) continue;
			if (!wanted(e)) continue;
			if (eye.distanceToSqr(e.position()) <= r2) list.add(e);
		}
		list.sort(Comparator.comparingDouble(e -> eye.distanceToSqr(e.position())));
		int n = Math.min(list.size(), maxLines.i());
		for (int i = 0; i < n; i++) {
			Entity e = list.get(i);
			Vec3 to = aim.is("Feet") ? e.position() : aim.is("Eyes") ? e.getEyePosition() : e.getBoundingBox().getCenter();
			float a = 1f;
			if (fade.on()) a = (float) Math.max(0.25, 1.0 - eye.distanceTo(e.position()) / range.d() * 0.75);
			Draw.line(from, to, colorOf(e).argb(a), width.f(), through.on());
		}
	}

	private boolean wanted(Entity e) {
		if (e instanceof Player) return players.on();
		if (e instanceof ItemEntity) return items.on();
		if (e instanceof LivingEntity) return e instanceof Enemy ? hostile.on() : e instanceof Mob && passive.on();
		return false;
	}

	private Setting.Color colorOf(Entity e) {
		if (e instanceof Player p) return Friends.is(p.getName().getString()) ? friendC : playerC;
		if (e instanceof ItemEntity) return itemC;
		return e instanceof Enemy ? hostileC : passiveC;
	}
}
