package dev.basehunter.modules;

import java.io.IOException;
import java.nio.file.Files;
import java.util.*;

import dev.basehunter.core.Config;
import dev.basehunter.core.Log;
import dev.basehunter.core.Setting;
import dev.basehunter.util.Draw;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Highlights chosen blocks. Built-in toggles (each with its own RGB colour) plus a custom list in
 * config/basehunter-blocks.txt:   "minecraft:ancient_debris ff8800"   (id, optional RRGGBB colour; # = comment).
 */
public final class BlockEsp extends ChunkScanModule {
	private static final class Entry {
		final String label; final String[] suffix; final String exact; Setting.Bool on; Setting.Color col; int customRgb;
		Entry(String l, String[] suf, String exact) { label = l; suffix = suf; this.exact = exact; }
	}
	private static final class Hit { final long pos; final Block block; final int entry; boolean dead; Hit(long p, Block b, int e) { pos = p; block = b; entry = e; } }

	private final List<Entry> entries = new ArrayList<>();
	private int builtinCount;
	private final Map<Long, List<Hit>> chunks = new HashMap<>();
	private final IdentityHashMap<Block, Integer> cache = new IdentityHashMap<>();
	private List<Hit> visible = new ArrayList<>();
	private int tick;

	private final Setting.Num range = add(new Setting.Num("Range (blocks)", "Only draw blocks within this distance.", 96, 16, 512, 16));
	private final Setting.Num maxDraw = add(new Setting.Num("Max drawn", "Cap on drawn blocks (nearest first).", 400, 20, 5000, 20));
	private final Setting.Num yMin = add(new Setting.Num("Min Y", "Ignore blocks below this.", -64, -64, 320, 1));
	private final Setting.Num yMax = add(new Setting.Num("Max Y", "Ignore blocks above this.", 320, -64, 320, 1));
	private final Setting.Choice style = add(new Setting.Choice("Style", "Outline, filled or both.", "Both", "Outline", "Filled", "Both"));
	private final Setting.Num lineW = add(new Setting.Num("Line width", "Outline thickness.", 2, 1, 8, 0.5));
	private final Setting.Num fillA = add(new Setting.Num("Fill opacity", "Alpha of filled boxes.", 0.25, 0.02, 0.8, 0.02));
	private final Setting.Bool through = add(new Setting.Bool("Through walls", "Draw on top of terrain (Gizmos backend only).", true));
	private final Setting.Bool tracers = add(new Setting.Bool("Tracers", "Lines to the nearest matches (Gizmos backend only).", false));
	private final Setting.Num tracerMax = add(new Setting.Num("Tracer count", "Tracers to the nearest N.", 5, 1, 50, 1).showIf(tracers::on));
	private final Setting.Bool labels = add(new Setting.Bool("Labels", "Block name + distance (Gizmos backend only).", false));
	private final Setting.Num labelRange = add(new Setting.Num("Label range", "Only label blocks closer than this.", 24, 4, 128, 4).showIf(labels::on));
	private final Setting.Bool useCustom = add(new Setting.Bool("Use custom list", "Also highlight blocks from config/basehunter-blocks.txt (each with its own colour).", true));

	public BlockEsp() {
		super("Block ESP", "Highlights selected blocks with per-block RGB colours.", Category.ESP);
		add(new Setting.Action("Reload custom list", "Re-read config/basehunter-blocks.txt and rescan.", this::reloadCustom));
		b("Diamond ore", "Cyan", true, "diamond_ore");
		b("Ancient debris", "Orange", true, "ancient_debris");
		b("Emerald ore", "Green", true, "emerald_ore");
		b("Gold ore", "Yellow", false, "gold_ore");
		b("Iron ore", "Pink", false, "iron_ore");
		b("Copper ore", "Orange", false, "copper_ore");
		b("Coal ore", "Gray", false, "coal_ore");
		b("Lapis ore", "Blue", false, "lapis_ore");
		b("Redstone ore", "Red", false, "redstone_ore");
		b("Nether quartz ore", "White", false, "nether_quartz_ore");
		b("Spawner", "Green", true, "spawner");
		b("Obsidian", "Purple", false, "obsidian");
		b("TNT", "Red", false, "tnt");
		b("Beacon", "Cyan", false, "beacon");
		b("End portal frame", "Lime", false, "end_portal_frame");
		b("Nether portal", "Purple", false, "nether_portal");
		b("Lava", "Orange", false, "lava");
		b("Command blocks", "Magenta", false, "command_block");
		b("Sculk shrieker", "Blue", false, "sculk_shrieker");
		b("Budding amethyst", "Pink", false, "budding_amethyst");
		builtinCount = entries.size();
		reloadCustom();
	}

	private void b(String label, String color, boolean def, String suffix) {
		Entry e = new Entry(label, new String[]{suffix}, null);
		e.on = add(new Setting.Bool(label, "Highlight " + label.toLowerCase(Locale.ROOT), def));
		e.col = add(new Setting.Color(label + " color", "Outline/fill colour for " + label.toLowerCase(Locale.ROOT), color).showIf(e.on::on));
		entries.add(e);
	}

	private void reloadCustom() {
		while (entries.size() > builtinCount) entries.remove(entries.size() - 1);
		java.nio.file.Path f = Config.dir().resolve("basehunter-blocks.txt");
		try {
			if (!Files.exists(f)) Files.writeString(f, "# one block per line:  namespace:id  [RRGGBB]\n# example:\n# minecraft:ancient_debris ff8800\n");
			for (String l : Files.readAllLines(f)) {
				l = l.trim();
				if (l.isEmpty() || l.startsWith("#")) continue;
				String[] p = l.split("\\s+");
				Entry e = new Entry(p[0], null, p[0].contains(":") ? p[0] : "minecraft:" + p[0]);
				e.customRgb = 0xFFAA00;
				if (p.length > 1) { try { e.customRgb = Integer.parseInt(p[1].replace("#", ""), 16) & 0xFFFFFF; } catch (NumberFormatException ignored) { } }
				entries.add(e);
			}
		} catch (IOException ex) { Log.err("block list", ex); }
		cache.clear(); chunks.clear(); visible = new ArrayList<>();
		if (Minecraft.getInstance().level != null) rescanAll();
	}

	private int match(Block blk) {
		Integer c = cache.get(blk);
		if (c != null) return c;
		var id = BuiltInRegistries.BLOCK.getKey(blk);
		String path = id.getPath(), full = id.toString();
		int idx = -1;
		for (int i = 0; i < entries.size() && idx < 0; i++) {
			Entry e = entries.get(i);
			if (e.exact != null) { if (e.exact.equals(full)) idx = i; }
			else for (String s : e.suffix) if (path.endsWith(s)) { idx = i; break; }
		}
		cache.put(blk, idx);
		return idx;
	}

	private boolean enabledEntry(int i) { Entry e = entries.get(i); return i < builtinCount ? e.on.on() : useCustom.on(); }
	private Setting.Color builtinColor(int i) { return entries.get(i).col; }
	private int rgb(int i) { return i < builtinCount ? builtinColor(i).rgb() : entries.get(i).customRgb; }

	@Override protected boolean known(int cx, int cz) { return chunks.containsKey(key(cx, cz)); }
	@Override protected void forget(int cx, int cz) { chunks.remove(key(cx, cz)); }
	@Override protected void clearData() { chunks.clear(); visible = new ArrayList<>(); }

	@Override protected void scan(Minecraft mc, LevelChunk chunk, int cx, int cz) {
		List<Hit> out = new ArrayList<>();
		LevelChunkSection[] secs = chunk.getSections();
		int minSec = chunk.getMinSectionY(), lo = yMin.i(), hi = yMax.i();
		for (int si = 0; si < secs.length; si++) {
			LevelChunkSection sec = secs[si];
			if (sec == null || sec.hasOnlyAir()) continue;
			int baseY = (minSec + si) << 4;
			if (baseY + 15 < lo || baseY > hi) continue;
			if (!sec.maybeHas(st -> match(st.getBlock()) >= 0)) continue;
			for (int y = 0; y < 16; y++) {
				int wy = baseY + y;
				if (wy < lo || wy > hi) continue;
				for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
					Block blk = sec.getBlockState(x, y, z).getBlock();
					int m = match(blk);
					if (m >= 0 && out.size() < 4000) out.add(new Hit(BlockPos.asLong((cx << 4) + x, wy, (cz << 4) + z), blk, m));
				}
			}
		}
		chunks.put(key(cx, cz), out);
	}

	@Override protected void afterTick(Minecraft mc) {
		if (tick++ % 10 != 0) return;
		Vec3 me = mc.player.position();
		double r2 = range.d() * range.d();
		List<Hit> list = new ArrayList<>();
		for (List<Hit> l : chunks.values()) for (Hit h : l) {
			if (h.dead || !enabledEntry(h.entry)) continue;
			double dx = BlockPos.getX(h.pos) + 0.5 - me.x, dy = BlockPos.getY(h.pos) + 0.5 - me.y, dz = BlockPos.getZ(h.pos) + 0.5 - me.z;
			if (dx * dx + dy * dy + dz * dz <= r2) list.add(h);
		}
		list.sort(Comparator.comparingDouble(h -> {
			double dx = BlockPos.getX(h.pos) - me.x, dy = BlockPos.getY(h.pos) - me.y, dz = BlockPos.getZ(h.pos) - me.z;
			return dx * dx + dy * dy + dz * dz;
		}));
		if (list.size() > maxDraw.i()) list = new ArrayList<>(list.subList(0, maxDraw.i()));
		visible = list;
	}

	@Override public void onRender(Minecraft mc, LevelRenderContext ctx) {
		Draw.Style st = Draw.Style.valueOf(style.get().toUpperCase(Locale.ROOT));
		boolean gz = Draw.supportsLinesAndText(), tw = through.on();
		Vec3 eye = mc.player.getEyePosition();
		Vec3 from = eye.add(mc.player.getViewVector(1.0f).scale(0.7));
		int t = 0;
		for (Hit h : visible) {
			if (h.dead) continue;
			BlockPos p = BlockPos.of(h.pos);
			if (mc.level.getBlockState(p).getBlock() != h.block) { h.dead = true; continue; }
			int rgb = rgb(h.entry);
			int stroke = 0xFF000000 | rgb, fill = ((int) (fillA.f() * 255) << 24) | rgb;
			Draw.box(new AABB(p.getX(), p.getY(), p.getZ(), p.getX() + 1, p.getY() + 1, p.getZ() + 1), stroke, fill, st, lineW.f(), tw);
			Vec3 mid = new Vec3(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5);
			if (gz && tracers.on() && t++ < tracerMax.i()) Draw.line(from, mid, stroke, 1.5f, true);
			if (gz && labels.on()) {
				double d = eye.distanceTo(mid);
				if (d <= labelRange.d()) Draw.text(entries.get(h.entry).label + " " + Math.round(d) + "m", mid.add(0, 0.9, 0), stroke, tw);
			}
		}
	}
}
