package dev.basehunter.modules;

import java.util.Locale;

import dev.basehunter.core.Module;
import dev.basehunter.core.Setting;
import dev.basehunter.util.Draw;
import dev.basehunter.util.Friends;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Boxes around players (and optionally mobs). Uses the entity's tick-position hitbox, so boxes can look slightly steppy at high speed. */
public final class PlayerEsp extends Module {
	private final Setting.Bool players = add(new Setting.Bool("Players", "Highlight other players.", true));
	private final Setting.Color playerC = add(new Setting.Color("Player color", "Colour of players.", "Red").showIf(players::on));
	private final Setting.Color friendC = add(new Setting.Color("Friend color", "Colour of names in config/basehunter-friends.txt.", "Lime").showIf(players::on));
	private final Setting.Color sneakC = add(new Setting.Color("Sneaking color", "Colour of sneaking players (used when 'Color sneaking' is on).", "Orange").showIf(players::on));
	private final Setting.Bool colorSneak = add(new Setting.Bool("Color sneaking", "Use the sneaking colour for crouching players.", false).showIf(players::on));
	private final Setting.Bool hostile = add(new Setting.Bool("Hostile mobs", "Highlight monsters.", false));
	private final Setting.Color hostileC = add(new Setting.Color("Hostile color", "Colour of monsters.", "Magenta").showIf(hostile::on));
	private final Setting.Bool passive = add(new Setting.Bool("Passive mobs", "Highlight animals/villagers.", false));
	private final Setting.Color passiveC = add(new Setting.Color("Passive color", "Colour of passive mobs.", "Cyan").showIf(passive::on));
	private final Setting.Bool healthColor = add(new Setting.Bool("Color by health", "Green to red by remaining health (overrides the colours above).", false));
	private final Setting.Bool invisible = add(new Setting.Bool("Include invisible", "Also box invisible entities.", true));
	private final Setting.Num range = add(new Setting.Num("Range (blocks)", "Max distance.", 128, 8, 512, 8));
	private final Setting.Num expand = add(new Setting.Num("Box expand", "Grow the hitbox by this much.", 0.05, 0, 0.5, 0.01));
	private final Setting.Choice style = add(new Setting.Choice("Style", "Outline, filled or both.", "Outline", "Outline", "Filled", "Both"));
	private final Setting.Num lineW = add(new Setting.Num("Line width", "Outline thickness.", 2, 1, 8, 0.5));
	private final Setting.Num fillA = add(new Setting.Num("Fill opacity", "Alpha of filled boxes.", 0.2, 0.02, 0.8, 0.02));
	private final Setting.Bool through = add(new Setting.Bool("Through walls", "Draw on top of terrain (Gizmos backend only).", true));
	private final Setting.Bool names = add(new Setting.Bool("Name tags", "Name text over the entity (Gizmos backend only).", true));
	private final Setting.Bool health = add(new Setting.Bool("Show health", "Append HP to the name tag.", true).showIf(names::on));
	private final Setting.Bool distance = add(new Setting.Bool("Show distance", "Append distance to the name tag.", true).showIf(names::on));

	public PlayerEsp() { super("Player ESP", "Boxes and name tags for players and optionally mobs, with custom colours.", Category.ESP); }

	@Override public void onRender(Minecraft mc, LevelRenderContext ctx) {
		Draw.Style st = Draw.Style.valueOf(style.get().toUpperCase(Locale.ROOT));
		boolean gz = Draw.supportsLinesAndText(), tw = through.on();
		Vec3 eye = mc.player.getEyePosition();
		double r2 = range.d() * range.d();
		for (Entity e : mc.level.entitiesForRendering()) {
			if (!(e instanceof LivingEntity le) || e == mc.player || !le.isAlive() || le.isSpectator()) continue;
			if (!invisible.on() && le.isInvisible()) continue;
			int rgb; String name = null;
			if (e instanceof Player p) {
				if (!players.on()) continue;
				name = p.getName().getString();
				rgb = Friends.is(name) ? friendC.rgb() : (colorSneak.on() && p.isCrouching()) ? sneakC.rgb() : playerC.rgb();
			} else if (e instanceof Enemy) { if (!hostile.on()) continue; rgb = hostileC.rgb(); }
			else if (e instanceof Mob) { if (!passive.on()) continue; rgb = passiveC.rgb(); }
			else continue;
			double d2 = eye.distanceToSqr(le.position());
			if (d2 > r2) continue;
			if (healthColor.on()) {
				float frac = Math.max(0f, Math.min(1f, le.getHealth() / Math.max(1f, le.getMaxHealth())));
				rgb = java.awt.Color.HSBtoRGB(frac * 0.33f, 1f, 1f) & 0xFFFFFF;
			}
			int stroke = 0xFF000000 | rgb, fill = ((int) (fillA.f() * 255) << 24) | rgb;
			AABB box = le.getBoundingBox().inflate(expand.d());
			Draw.box(box, stroke, fill, st, lineW.f(), tw);
			if (gz && names.on()) {
				StringBuilder sb = new StringBuilder(name != null ? name : le.getName().getString());
				if (health.on()) sb.append(" ").append(Math.round(le.getHealth() + le.getAbsorptionAmount())).append("hp");
				if (distance.on()) sb.append(" ").append(Math.round(Math.sqrt(d2))).append("m");
				Draw.text(sb.toString(), new Vec3(le.getX(), box.maxY + 0.45, le.getZ()), stroke, tw);
			}
		}
	}
}
