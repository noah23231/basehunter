package dev.basehunter.modules;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import dev.basehunter.core.Module;
import dev.basehunter.core.Setting;
import dev.basehunter.util.Draw;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Expanding, fading rings drawn where a player left the ground with upward speed. Lines => Gizmos backend only. */
public final class JumpCircles extends Module {
	private static final class Ring { final Vec3 pos; int age; final int rgbSnapshot; Ring(Vec3 p, int rgb) { pos = p; rgbSnapshot = rgb; } }

	private final Setting.Bool self = add(new Setting.Bool("Own jumps", "Ring when you jump.", true));
	private final Setting.Bool others = add(new Setting.Bool("Other players' jumps", "Ring when other players jump nearby.", false));
	private final Setting.Num othersRange = add(new Setting.Num("Others range", "Only track other players within this distance.", 48, 8, 256, 4).showIf(others::on));
	private final Setting.Color color = add(new Setting.Color("Ring color", "Custom RGB colour of the ring.", "Purple"));
	private final Setting.Bool rainbow = add(new Setting.Bool("Rainbow", "Cycle the colour over time instead of the fixed colour.", false));
	private final Setting.Num rainbowSpeed = add(new Setting.Num("Rainbow speed", "Colour cycling speed.", 1.0, 0.2, 5.0, 0.1).showIf(rainbow::on));
	private final Setting.Num life = add(new Setting.Num("Lifetime (ticks)", "How long a ring lasts.", 24, 6, 100, 1));
	private final Setting.Num startR = add(new Setting.Num("Start radius", "Radius at birth.", 0.3, 0.1, 3, 0.05));
	private final Setting.Num endR = add(new Setting.Num("End radius", "Radius at death.", 1.6, 0.3, 8, 0.1));
	private final Setting.Num segments = add(new Setting.Num("Segments", "Smoothness of the circle.", 32, 8, 96, 4));
	private final Setting.Num thickness = add(new Setting.Num("Thickness", "Line width.", 3, 1, 10, 0.5));
	private final Setting.Bool fade = add(new Setting.Bool("Fade out", "Rings become transparent as they age.", true));
	private final Setting.Bool double_ = add(new Setting.Bool("Second inner ring", "Draw a smaller trailing ring.", true));
	private final Setting.Num yOffset = add(new Setting.Num("Height offset", "Lift the ring above the floor.", 0.03, 0.0, 0.5, 0.01));
	private final Setting.Bool through = add(new Setting.Bool("Through walls", "Draw on top of terrain.", false));
	private final Setting.Num maxRings = add(new Setting.Num("Max rings", "Cap on simultaneous rings.", 40, 5, 200, 5));

	private final List<Ring> rings = new ArrayList<>();
	private final Map<UUID, Boolean> wasGround = new HashMap<>();

	public JumpCircles() { super("Jump Circles", "Expanding rings at jump spots with custom colour / rainbow.", Category.ESP); }

	@Override public void onWorldChange() { rings.clear(); wasGround.clear(); }
	@Override protected void onDisable() { rings.clear(); wasGround.clear(); }

	@Override public void onTick(Minecraft mc) {
		Player me = mc.player;
		track(me, self.on());
		if (others.on()) {
			double r2 = othersRange.d() * othersRange.d();
			for (Player p : mc.level.players()) if (p != me && me.distanceToSqr(p) <= r2) track(p, true);
		}
		Iterator<Ring> it = rings.iterator();
		while (it.hasNext()) if (++it.next().age > life.i()) it.remove();
		while (rings.size() > maxRings.i()) rings.remove(0);
	}

	private void track(Player p, boolean enabled) {
		boolean was = wasGround.getOrDefault(p.getUUID(), true), now = p.onGround();
		if (enabled && was && !now && p.getDeltaMovement().y > 0.15) rings.add(new Ring(new Vec3(p.getX(), p.getY() + yOffset.d(), p.getZ()), color.rgb()));
		wasGround.put(p.getUUID(), now);
	}

	@Override public void onRender(Minecraft mc, LevelRenderContext ctx) {
		if (!Draw.supportsLinesAndText()) return;
		int seg = segments.i();
		for (Ring r : rings) {
			float t = Math.min(1f, r.age / (float) life.i());
			int rgb = rainbow.on() ? Setting.Color.rainbow(rainbowSpeed.d()) : color.rgb();
			float alpha = fade.on() ? 1f - t * t : 1f;
			int argb = ((int) (alpha * 255) << 24) | rgb;
			circle(r.pos, (float) (startR.d() + (endR.d() - startR.d()) * t), seg, argb);
			if (double_.on() && t > 0.15f) {
				float t2 = t - 0.15f;
				circle(r.pos, (float) (startR.d() + (endR.d() - startR.d()) * t2) * 0.7f, seg, argb);
			}
		}
	}

	private void circle(Vec3 c, float radius, int seg, int argb) {
		Vec3 prev = null;
		for (int i = 0; i <= seg; i++) {
			double a = i * (Math.PI * 2.0 / seg);
			Vec3 p = new Vec3(c.x + Math.cos(a) * radius, c.y, c.z + Math.sin(a) * radius);
			if (prev != null) Draw.line(prev, p, argb, thickness.f(), through.on());
			prev = p;
		}
	}
}
