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

public final class StorageEsp extends Module {
	private enum T {
		CHEST("Chests", "Orange"), TRAPPED("Trapped chests", "Red"), ENDER("Ender chests", "Purple"), BARREL("Barrels", "Yellow"), SHULKER("Shulker boxes", "Magenta"),
		HOPPER("Hoppers", "Gray"), FURNACE("Furnaces", "Lime"), DISPENSER("Dispensers/droppers", "Blue"), BREWING("Brewing stands", "Pink"), CRAFTER("Crafters", "Cyan"),
		SPAWNER("Spawners", "Green"), POT("Decorated pots", "White"), BOOKSHELF("Chiseled bookshelves", "White"), SIGN("Signs", "White");
		final String label, color; T(String l, String c) { label = l; color = c; }
	}

	private static final class Hit { final BlockPos pos; final T t; double dist; boolean hot; Hit(BlockPos p, T t) { pos = p; this.t = t; } }

	private final Setting.Bool[] on = new Setting.Bool[T.values().length];
	private final Setting.Color[] col = new Setting.Color[T.values().length];

	private final Setting.Num range = add(new Setting.Num("Range (blocks)", "Max horizontal distance to scan.", 128, 16, 512, 16));
	private final Setting.Num interval = add(new Setting.Num("Update every (ticks)", "How often the container list is rebuilt.", 10, 1, 100, 1));
	private final Setting.Num maxDraw = add(new Setting.Num("Max drawn", "Cap on drawn containers (nearest first).", 500, 20, 5000, 20));
	private final Setting.Choice style = add(new Setting.Choice("Style", "Outline, filled or both.", "Both", "Outline", "Filled", "Both"));
	private final Setting.Num lineW = add(new Setting.Num("Line width", "Outline thickness.", 2, 1, 8, 0.5));
	private final Setting.Num fillA = add(new Setting.Num("Fill opacity", "Alpha of filled boxes.", 0.2, 0.02, 0.8, 0.02));
	private final Setting.Bool through = add(new Setting.Bool("Through walls", "Draw on top of terrain (Gizmos backend only).", true));
	private final Setting.Bool tracers = add(new Setting.Bool("Tracers", "Line from your crosshair to each container (Gizmos backend only).", false));
	private final Setting.Num tracerMax = add(new Setting.Num("Tracer count", "Tracers to the nearest N containers.", 10, 1, 100, 1).showIf(tracers::on));
	private final Setting.Num tracerW = add(new Setting.Num("Tracer width", "Line width.", 1.5, 1, 8, 0.5).showIf(tracers::on));
	private final Setting.Bool labels = add(new Setting.Bool("Distance labels", "Text above each container (Gizmos backend only).", false));
	private final Setting.Num labelMax = add(new Setting.Num("Label range (blocks)", "Only label containers closer than this.", 32, 4, 256, 4).showIf(labels::on));
	private final Setting.Bool cluster = add(new Setting.Bool("Highlight clusters", "Recolor containers that sit in a dense group (likely storage rooms).", true));
	private final Setting.Num clusterRad = add(new Setting.Num("Cluster radius (blocks)", "Containers within this distance count as neighbours.", 6, 2, 24, 1).showIf(cluster::on));
	private final Setting.Num clusterMin = add(new Setting.Num("Cluster min size", "Neighbours (including itself) needed to be 'hot'.", 6, 2, 50, 1).showIf(cluster::on));
	private final Setting.Color clusterCol = add(new Setting.Color("Cluster color", "Color of clustered containers.", "Red").showIf(cluster::on));

	private final List<Hit> hits = new ArrayList<>();
	private int tick;

	public StorageEsp() {
		super("Storage ESP", "Boxes containers in loaded chunks, optionally with tracers and cluster detection.", Category.ESP);
		// per-type toggles/colours are appended after the general settings
		for (T t : T.values()) {
			on[t.ordinal()] = add(new Setting.Bool(t.label, "Show " + t.label.toLowerCase(Locale.ROOT), t != T.SIGN && t != T.POT && t != T.BOOKSHELF && t != T.SPAWNER));
			col[t.ordinal()] = add(new Setting.Color(t.label + " color", "Color for " + t.label.toLowerCase(Locale.ROOT), t.color).showIf(on[t.ordinal()]::on));
		}
	}

	private static T classify(String p) {
		if (p.equals("chest")) return T.CHEST;
		if (p.equals("trapped_chest")) return T.TRAPPED;
		if (p.equals("ender_chest")) return T.ENDER;
		if (p.equals("barrel")) return T.BARREL;
		if (p.endsWith("shulker_box")) return T.SHULKER;
		if (p.equals("hopper")) return T.HOPPER;
		if (p.equals("furnace") || p.equals("blast_furnace") || p.equals("smoker")) return T.FURNACE;
		if (p.equals("dispenser") || p.equals("dropper")) return T.DISPENSER;
		if (p.equals("brewing_stand")) return T.BREWING;
		if (p.equals("crafter")) return T.CRAFTER;
		if (p.equals("spawner") || p.equals("trial_spawner")) return T.SPAWNER;
		if (p.equals("decorated_pot")) return T.POT;
		if (p.equals("chiseled_bookshelf")) return T.BOOKSHELF;
		if (p.endsWith("_sign") || p.endsWith("_hanging_sign")) return T.SIGN;
		return null;
	}

	@Override public void onWorldChange() { hits.clear(); }

	@Override public void onTick(Minecraft mc) {
		if (tick++ % interval.i() != 0) return;
		hits.clear();
		int pcx = mc.player.getBlockX() >> 4, pcz = mc.player.getBlockZ() >> 4;
		int cr = (range.i() >> 4) + 1;
		double r2 = range.d() * range.d();
		Vec3 me = mc.player.position();
		for (int dx = -cr; dx <= cr; dx++) for (int dz = -cr; dz <= cr; dz++) {
			int cx = pcx + dx, cz = pcz + dz;
			if (!mc.level.hasChunk(cx, cz)) continue;
			LevelChunk ch = mc.level.getChunk(cx, cz);
			for (BlockEntity be : ch.getBlockEntities().values()) {
				T t = classify(BuiltInRegistries.BLOCK.getKey(be.getBlockState().getBlock()).getPath());
				if (t == null || !on[t.ordinal()].on()) continue;
				BlockPos p = be.getBlockPos();
				double ddx = p.getX() + 0.5 - me.x, ddz = p.getZ() + 0.5 - me.z;
				if (ddx * ddx + ddz * ddz > r2) continue;
				Hit h = new Hit(p, t);
				h.dist = Math.sqrt(ddx * ddx + (p.getY() + 0.5 - me.y) * (p.getY() + 0.5 - me.y) + ddz * ddz);
				hits.add(h);
			}
		}
		hits.sort((a, b) -> Double.compare(a.dist, b.dist));
		if (hits.size() > maxDraw.i()) hits.subList(maxDraw.i(), hits.size()).clear();
		if (cluster.on()) markClusters();
	}

	private void markClusters() {
		double r2 = clusterRad.d() * clusterRad.d();
		int need = clusterMin.i();
		for (Hit a : hits) {
			int n = 0;
			for (Hit b : hits) {
				if (a.pos.distSqr(b.pos) <= r2 && ++n >= need) { a.hot = true; break; }
			}
		}
	}

	@Override public void onRender(Minecraft mc, LevelRenderContext ctx) {
		Draw.Style st = Draw.Style.valueOf(style.get().toUpperCase(Locale.ROOT));
		boolean gz = Draw.supportsLinesAndText(), tw = through.on();
		Vec3 eye = mc.player.getEyePosition();
		Vec3 from = eye.add(mc.player.getViewVector(1.0f).scale(0.7));
		int tcount = 0;
		for (Hit h : hits) {
			Setting.Color c = (cluster.on() && h.hot) ? clusterCol : col[h.t.ordinal()];
			BlockPos p = h.pos;
			Draw.box(new AABB(p.getX(), p.getY(), p.getZ(), p.getX() + 1, p.getY() + 1, p.getZ() + 1), c.argb(), c.argb(fillA.f()), st, lineW.f(), tw);
			Vec3 mid = new Vec3(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5);
			if (gz && tracers.on() && tcount++ < tracerMax.i()) Draw.line(from, mid, c.argb(), tracerW.f(), true);
			if (gz && labels.on() && h.dist <= labelMax.d()) Draw.text(Math.round(h.dist) + "m", mid.add(0, 0.9, 0), c.argb(), tw);
		}
	}
}
