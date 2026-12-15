package dev.basehunter.modules;

import java.util.*;

import dev.basehunter.core.Setting;
import dev.basehunter.util.Draw;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Flags chunks (and merged neighbours) holding unusually many containers. */
public final class StashFinder extends ChunkScanModule {
	private static final class C { int cx, cz, total, shulkers, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE; }
	private static final class Stash { final List<C> chunks = new ArrayList<>(); int total, shulkers, minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE; }

	private final Map<Long, C> data = new HashMap<>();
	private List<Stash> stashes = List.of();
	private final Set<Long> notified = new HashSet<>();
	private int tick;

	private final Setting.Bool cChest = add(new Setting.Bool("Count chests", "Chests and trapped chests.", true));
	private final Setting.Bool cBarrel = add(new Setting.Bool("Count barrels", "Barrels.", true));
	private final Setting.Bool cShulker = add(new Setting.Bool("Count shulker boxes", "All shulker box colours.", true));
	private final Setting.Bool cHopper = add(new Setting.Bool("Count hoppers", "Hoppers (item sorters).", false));
	private final Setting.Bool cDisp = add(new Setting.Bool("Count dispensers/droppers", "Dispensers and droppers.", false));
	private final Setting.Bool cEnder = add(new Setting.Bool("Count ender chests", "Ender chests.", false));
	private final Setting.Num minTotal = add(new Setting.Num("Min containers", "A chunk/stash needs at least this many counted containers.", 10, 2, 200, 1));
	private final Setting.Num minShulkers = add(new Setting.Num("Or min shulkers", "...or at least this many shulker boxes (0 = off).", 4, 0, 100, 1));
	private final Setting.Num gap = add(new Setting.Num("Merge gap (chunks)", "Flagged chunks within this distance merge into one stash.", 1, 0, 4, 1));
	private final Setting.Num bigAt = add(new Setting.Num("Big stash at", "Stashes with this many containers use the Big colour.", 40, 5, 500, 5));
	private final Setting.Color low = add(new Setting.Color("Stash color", "Colour of normal stashes.", "Yellow"));
	private final Setting.Color big = add(new Setting.Color("Big stash color", "Colour of big stashes.", "Red"));
	private final Setting.Choice style = add(new Setting.Choice("Style", "Outline, filled or both.", "Both", "Outline", "Filled", "Both"));
	private final Setting.Num lineW = add(new Setting.Num("Line width", "Outline thickness.", 2, 1, 8, 0.5));
	private final Setting.Num fillA = add(new Setting.Num("Fill opacity", "Alpha of filled boxes.", 0.15, 0.02, 0.8, 0.02));
	private final Setting.Bool through = add(new Setting.Bool("Through walls", "Draw on top of terrain (Gizmos backend only).", true));
	private final Setting.Bool labels = add(new Setting.Bool("Labels", "Count, distance, coordinates (Gizmos backend only).", true));
	private final Setting.Bool tracers = add(new Setting.Bool("Tracers", "Lines to stashes (Gizmos backend only).", true));
	private final Setting.Bool notify = add(new Setting.Bool("Chat notify", "Message for each newly found stash.", true));
	private final Setting.Num maxShown = add(new Setting.Num("Max stashes shown", "Only the biggest N are drawn.", 10, 1, 50, 1));

	public StashFinder() { super("Stash Finder", "Finds chunks with unusually many chests/barrels/shulkers.", Category.BASE_FINDING); }

	@Override protected boolean known(int cx, int cz) { return data.containsKey(key(cx, cz)); }
	@Override protected void forget(int cx, int cz) { data.remove(key(cx, cz)); }
	@Override protected void clearData() { data.clear(); stashes = List.of(); notified.clear(); }

	@Override protected void scan(Minecraft mc, LevelChunk chunk, int cx, int cz) {
		C c = new C(); c.cx = cx; c.cz = cz;
		for (BlockEntity be : chunk.getBlockEntities().values()) {
			String p = BuiltInRegistries.BLOCK.getKey(be.getBlockState().getBlock()).getPath();
			boolean sh = p.endsWith("shulker_box");
			boolean ok = sh ? cShulker.on() : (p.equals("chest") || p.equals("trapped_chest")) ? cChest.on() : p.equals("barrel") ? cBarrel.on()
					: p.equals("hopper") ? cHopper.on() : (p.equals("dispenser") || p.equals("dropper")) ? cDisp.on() : p.equals("ender_chest") && cEnder.on();
			if (!ok) continue;
			c.total++; if (sh) c.shulkers++;
			c.minY = Math.min(c.minY, be.getBlockPos().getY()); c.maxY = Math.max(c.maxY, be.getBlockPos().getY());
		}
		data.put(key(cx, cz), c);
	}

	private boolean flagged(C c) { return c.total >= minTotal.i() || (minShulkers.i() > 0 && c.shulkers >= minShulkers.i()); }

	@Override protected void afterTick(Minecraft mc) {
		if (tick++ % 20 != 0) return;
		Map<Long, C> flaggedMap = new HashMap<>();
		for (Map.Entry<Long, C> e : data.entrySet()) if (flagged(e.getValue())) flaggedMap.put(e.getKey(), e.getValue());
		Set<Long> seen = new HashSet<>();
		List<Stash> out = new ArrayList<>();
		int g = gap.i();
		for (C start : flaggedMap.values()) {
			long sk = key(start.cx, start.cz);
			if (!seen.add(sk)) continue;
			Stash s = new Stash();
			ArrayDeque<C> q = new ArrayDeque<>(); q.add(start);
			while (!q.isEmpty()) {
				C c = q.poll(); s.chunks.add(c);
				s.total += c.total; s.shulkers += c.shulkers;
				s.minX = Math.min(s.minX, c.cx << 4); s.maxX = Math.max(s.maxX, (c.cx << 4) + 16);
				s.minZ = Math.min(s.minZ, c.cz << 4); s.maxZ = Math.max(s.maxZ, (c.cz << 4) + 16);
				if (c.minY != Integer.MAX_VALUE) { s.minY = Math.min(s.minY, c.minY); s.maxY = Math.max(s.maxY, c.maxY + 1); }
				for (int dx = -g; dx <= g; dx++) for (int dz = -g; dz <= g; dz++) {
					long nk = key(c.cx + dx, c.cz + dz);
					C n = flaggedMap.get(nk);
					if (n != null && seen.add(nk)) q.add(n);
				}
			}
			out.add(s);
		}
		out.sort((a, b) -> Integer.compare(b.total, a.total));
		if (out.size() > maxShown.i()) out = new ArrayList<>(out.subList(0, maxShown.i()));
		stashes = out;
		if (notify.on()) for (Stash s : out) {
			long id = key(((s.minX + s.maxX) / 2) >> 6, ((s.minZ + s.maxZ) / 2) >> 6);
			if (notified.add(id)) mc.player.displayClientMessage(Component.literal("[BaseHunter] stash: " + s.total + " containers (" + s.shulkers + " shulkers) near "
					+ (s.minX + s.maxX) / 2 + ", " + s.minY + ", " + (s.minZ + s.maxZ) / 2), false);
		}
	}

	@Override public void onRender(Minecraft mc, LevelRenderContext ctx) {
		Draw.Style st = Draw.Style.valueOf(style.get().toUpperCase(Locale.ROOT));
		boolean gz = Draw.supportsLinesAndText(), tw = through.on();
		Vec3 eye = mc.player.getEyePosition();
		Vec3 from = eye.add(mc.player.getViewVector(1.0f).scale(0.7));
		for (Stash s : stashes) {
			Setting.Color c = s.total >= bigAt.i() ? big : low;
			double y0 = s.minY == Integer.MAX_VALUE ? 0 : s.minY, y1 = s.minY == Integer.MAX_VALUE ? 1 : s.maxY;
			Draw.box(new AABB(s.minX, y0, s.minZ, s.maxX, y1, s.maxZ), c.argb(), c.argb(fillA.f()), st, lineW.f(), tw);
			Vec3 mid = new Vec3((s.minX + s.maxX) / 2.0, (y0 + y1) / 2.0, (s.minZ + s.maxZ) / 2.0);
			if (gz && labels.on()) Draw.text(s.total + " containers (" + s.shulkers + " sb) " + Math.round(eye.distanceTo(mid)) + "m [" + (int) mid.x + " " + (int) mid.y + " " + (int) mid.z + "]", new Vec3(mid.x, y1 + 2, mid.z), c.argb(), tw);
			if (gz && tracers.on()) Draw.line(from, mid, c.argb(), 2f, true);
		}
	}
}
