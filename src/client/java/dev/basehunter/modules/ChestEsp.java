package dev.basehunter.modules;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import dev.basehunter.core.Module;
import dev.basehunter.core.Setting;
import dev.basehunter.util.Draw;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Lightweight chests-only ESP with its own colours (Storage ESP covers every container type). */
public final class ChestEsp extends Module {
	private record Hit(BlockPos pos, int kind, double dist) { }

	private final Setting.Bool chest = add(new Setting.Bool("Chests", "Normal chests.", true));
	private final Setting.Color chestC = add(new Setting.Color("Chest color", "Colour of normal chests.", "Orange").showIf(chest::on));
	private final Setting.Bool trapped = add(new Setting.Bool("Trapped chests", "Trapped chests.", true));
	private final Setting.Color trappedC = add(new Setting.Color("Trapped color", "Colour of trapped chests.", "Red").showIf(trapped::on));
	private final Setting.Bool ender = add(new Setting.Bool("Ender chests", "Ender chests.", false));
	private final Setting.Color enderC = add(new Setting.Color("Ender color", "Colour of ender chests.", "Purple").showIf(ender::on));
	private final Setting.Num range = add(new Setting.Num("Range (blocks)", "Max horizontal distance.", 128, 16, 512, 16));
	private final Setting.Num interval = add(new Setting.Num("Update every (ticks)", "How often the list is rebuilt.", 10, 1, 100, 1));
	private final Setting.Choice style = add(new Setting.Choice("Style", "Outline, filled or both.", "Both", "Outline", "Filled", "Both"));
	private final Setting.Num lineW = add(new Setting.Num("Line width", "Outline thickness.", 2, 1, 8, 0.5));
	private final Setting.Num fillA = add(new Setting.Num("Fill opacity", "Alpha of filled boxes.", 0.2, 0.02, 0.8, 0.02));
	private final Setting.Bool through = add(new Setting.Bool("Through walls", "Draw on top of terrain (Gizmos backend only).", true));
	private final Setting.Bool tracers = add(new Setting.Bool("Tracers", "Lines to the nearest chests (Gizmos backend only).", false));
	private final Setting.Num tracerMax = add(new Setting.Num("Tracer count", "Tracers to the nearest N.", 8, 1, 100, 1).showIf(tracers::on));
	private final Setting.Bool labels = add(new Setting.Bool("Distance labels", "Text above chests (Gizmos backend only).", false));

	private final List<Hit> hits = new ArrayList<>();
	private int tick;

	public ChestEsp() { super("Chest ESP", "Highlights chests, trapped chests and ender chests with custom colours.", Category.ESP); }

	@Override public void onWorldChange() { hits.clear(); }

	@Override public void onTick(Minecraft mc) {
		if (tick++ % interval.i() != 0) return;
		hits.clear();
		int pcx = mc.player.getBlockX() >> 4, pcz = mc.player.getBlockZ() >> 4, cr = (range.i() >> 4) + 1;
		double r2 = range.d() * range.d();
		Vec3 me = mc.player.position();
		for (int dx = -cr; dx <= cr; dx++) for (int dz = -cr; dz <= cr; dz++) {
			if (!mc.level.hasChunk(pcx + dx, pcz + dz)) continue;
			LevelChunk ch = mc.level.getChunk(pcx + dx, pcz + dz);
			for (BlockEntity be : ch.getBlockEntities().values()) {
				String p = BuiltInRegistries.BLOCK.getKey(be.getBlockState().getBlock()).getPath();
				int kind = p.equals("chest") ? 0 : p.equals("trapped_chest") ? 1 : p.equals("ender_chest") ? 2 : -1;
				if (kind < 0 || (kind == 0 && !chest.on()) || (kind == 1 && !trapped.on()) || (kind == 2 && !ender.on())) continue;
				BlockPos bp = be.getBlockPos();
				double ddx = bp.getX() + 0.5 - me.x, ddz = bp.getZ() + 0.5 - me.z;
				if (ddx * ddx + ddz * ddz > r2) continue;
				double ddy = bp.getY() + 0.5 - me.y;
				hits.add(new Hit(bp, kind, Math.sqrt(ddx * ddx + ddy * ddy + ddz * ddz)));
			}
		}
		hits.sort((a, b) -> Double.compare(a.dist, b.dist));
	}

	@Override public void onRender(Minecraft mc, LevelRenderContext ctx) {
		Draw.Style st = Draw.Style.valueOf(style.get().toUpperCase(Locale.ROOT));
		boolean gz = Draw.supportsLinesAndText(), tw = through.on();
		Vec3 from = mc.player.getEyePosition().add(mc.player.getViewVector(1.0f).scale(0.7));
		int t = 0;
		for (Hit h : hits) {
			Setting.Color c = h.kind == 0 ? chestC : h.kind == 1 ? trappedC : enderC;
			BlockPos p = h.pos;
			Draw.box(new AABB(p.getX(), p.getY(), p.getZ(), p.getX() + 1, p.getY() + 1, p.getZ() + 1), c.argb(), c.argb(fillA.f()), st, lineW.f(), tw);
			Vec3 mid = new Vec3(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5);
			if (gz && tracers.on() && t++ < tracerMax.i()) Draw.line(from, mid, c.argb(), 1.5f, true);
			if (gz && labels.on() && h.dist < 48) Draw.text(Math.round(h.dist) + "m", mid.add(0, 0.9, 0), c.argb(), tw);
		}
	}
}
