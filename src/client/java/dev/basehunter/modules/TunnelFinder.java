package dev.basehunter.modules;

import java.util.*;

import dev.basehunter.core.Setting;
import dev.basehunter.util.Draw;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Finds straight, enclosed 1x2 corridors (strip mines, nether highways, base tunnels). Caves are irregular and
 * mostly fail the "solid on both sides" test, but long straight natural gaps can still show up.
 */
public final class TunnelFinder extends ChunkScanModule {
	private record Seg(int axis, int x, int y, int z, int len) { int end() { return axis == 0 ? x + len : z + len; } int fixed() { return axis == 0 ? z : x; } int start() { return axis == 0 ? x : z; } }

	private final Map<Long, List<Seg>> data = new HashMap<>();
	private List<Seg> merged = List.of();
	private int tick;

	private final Setting.Num yMin = add(new Setting.Num("Min Y", "Lowest floor level to scan.", -60, -64, 320, 1));
	private final Setting.Num yMax = add(new Setting.Num("Max Y", "Highest floor level to scan.", 20, -64, 320, 1));
	private final Setting.Num minPiece = add(new Setting.Num("Min piece length", "Shortest straight run recorded inside one chunk.", 6, 3, 16, 1));
	private final Setting.Num minTunnel = add(new Setting.Num("Min tunnel length", "After joining pieces across chunks, hide tunnels shorter than this.", 20, 4, 200, 2));
	private final Setting.Num longAt = add(new Setting.Num("Long tunnel at", "Tunnels this long use the Long colour.", 60, 10, 500, 5));
	private final Setting.Num range = add(new Setting.Num("Draw range (blocks)", "Only draw tunnels within this distance.", 160, 32, 1000, 16));
	private final Setting.Num maxShown = add(new Setting.Num("Max tunnels shown", "Longest N tunnels in range.", 40, 1, 400, 1));
	private final Setting.Color normal = add(new Setting.Color("Tunnel color", "Colour of normal tunnels.", "Lime"));
	private final Setting.Color longC = add(new Setting.Color("Long tunnel color", "Colour of long tunnels.", "Red"));
	private final Setting.Choice style = add(new Setting.Choice("Style", "Outline, filled or both.", "Both", "Outline", "Filled", "Both"));
	private final Setting.Num lineW = add(new Setting.Num("Line width", "Outline thickness.", 2, 1, 8, 0.5));
	private final Setting.Num fillA = add(new Setting.Num("Fill opacity", "Alpha of filled boxes.", 0.2, 0.02, 0.8, 0.02));
	private final Setting.Bool through = add(new Setting.Bool("Through walls", "Draw on top of terrain (Gizmos backend only).", true));
	private final Setting.Bool labels = add(new Setting.Bool("Length labels", "Tunnel length at its middle (Gizmos backend only).", true));
	private final Setting.Bool tracers = add(new Setting.Bool("Tracers", "Lines to the nearest tunnels (Gizmos backend only).", false));

	public TunnelFinder() { super("Tunnel Finder", "Finds straight enclosed 1x2 tunnels in loaded chunks.", Category.BASE_FINDING); }

	@Override protected boolean known(int cx, int cz) { return data.containsKey(key(cx, cz)); }
	@Override protected void forget(int cx, int cz) { data.remove(key(cx, cz)); }
	@Override protected void clearData() { data.clear(); merged = List.of(); }

	private static boolean air(BlockState s) { return s.isAir(); }
	private static boolean solid(BlockState s) { return !s.isAir() && s.getFluidState().isEmpty(); }

	/** one cell of a corridor running along `axis` (0 = X, 1 = Z) */
	private static boolean cell(ClientLevel l, BlockPos.MutableBlockPos m, int x, int y, int z, int axis) {
		if (!air(l.getBlockState(m.set(x, y, z))) || !air(l.getBlockState(m.set(x, y + 1, z)))) return false;
		if (!solid(l.getBlockState(m.set(x, y - 1, z))) || !solid(l.getBlockState(m.set(x, y + 2, z)))) return false;
		int sx = axis == 0 ? 0 : 1, sz = axis == 0 ? 1 : 0;
		return solid(l.getBlockState(m.set(x + sx, y, z + sz))) && solid(l.getBlockState(m.set(x - sx, y, z - sz)))
				&& solid(l.getBlockState(m.set(x + sx, y + 1, z + sz))) && solid(l.getBlockState(m.set(x - sx, y + 1, z - sz)));
	}

	@Override protected void scan(Minecraft mc, LevelChunk chunk, int cx, int cz) {
		ClientLevel lvl = mc.level;
		BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
		List<Seg> out = new ArrayList<>();
		int lo = Math.max(yMin.i(), lvl.getMinY() + 1), hi = Math.min(yMax.i(), lvl.getMaxY() - 3);
		int bx = cx << 4, bz = cz << 4, min = minPiece.i();
		for (int axis = 0; axis < 2; axis++) {
			for (int y = lo; y <= hi; y++) for (int f = 0; f < 16; f++) {
				int run = 0;
				for (int a = 0; a <= 16; a++) {
					boolean ok = a < 16 && (axis == 0 ? cell(lvl, m, bx + a, y, bz + f, 0) : cell(lvl, m, bx + f, y, bz + a, 1));
					if (ok) { run++; continue; }
					if (run >= min) {
						int s = a - run;
						out.add(axis == 0 ? new Seg(0, bx + s, y, bz + f, run) : new Seg(1, bx + f, y, bz + s, run));
					}
					run = 0;
				}
			}
		}
		data.put(key(cx, cz), out);
	}

	@Override protected void afterTick(Minecraft mc) {
		if (tick++ % 40 != 0) return;
		Map<String, List<Seg>> rows = new HashMap<>();
		for (List<Seg> l : data.values()) for (Seg s : l) rows.computeIfAbsent(s.axis + ":" + s.y + ":" + s.fixed(), k -> new ArrayList<>()).add(s);
		List<Seg> out = new ArrayList<>();
		for (List<Seg> row : rows.values()) {
			row.sort(Comparator.comparingInt(Seg::start));
			Seg cur = row.get(0);
			for (int i = 1; i < row.size(); i++) {
				Seg n = row.get(i);
				if (n.start() <= cur.end()) {
					int len = Math.max(cur.end(), n.end()) - cur.start();
					cur = new Seg(cur.axis, cur.x, cur.y, cur.z, len);
				} else { if (cur.len >= minTunnel.i()) out.add(cur); cur = n; }
			}
			if (cur.len >= minTunnel.i()) out.add(cur);
		}
		out.sort((a, b) -> Integer.compare(b.len, a.len));
		merged = out;
	}

	@Override public void onRender(Minecraft mc, LevelRenderContext ctx) {
		Draw.Style st = Draw.Style.valueOf(style.get().toUpperCase(Locale.ROOT));
		boolean gz = Draw.supportsLinesAndText(), tw = through.on();
		Vec3 eye = mc.player.getEyePosition();
		Vec3 from = eye.add(mc.player.getViewVector(1.0f).scale(0.7));
		double r2 = range.d() * range.d();
		int shown = 0, t = 0;
		for (Seg s : merged) {
			if (shown >= maxShown.i()) break;
			double mx = s.axis == 0 ? s.x + s.len / 2.0 : s.x + 0.5, mz = s.axis == 0 ? s.z + 0.5 : s.z + s.len / 2.0;
			double dx = mx - eye.x, dy = s.y + 1 - eye.y, dz = mz - eye.z;
			if (dx * dx + dy * dy + dz * dz > r2) continue;
			shown++;
			Setting.Color c = s.len >= longAt.i() ? longC : normal;
			AABB b = s.axis == 0 ? new AABB(s.x, s.y, s.z, s.x + s.len, s.y + 2, s.z + 1) : new AABB(s.x, s.y, s.z, s.x + 1, s.y + 2, s.z + s.len);
			Draw.box(b, c.argb(), c.argb(fillA.f()), st, lineW.f(), tw);
			Vec3 mid = new Vec3(mx, s.y + 1, mz);
			if (gz && labels.on()) Draw.text(s.len + " blocks " + Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz)) + "m", mid.add(0, 1.2, 0), c.argb(), tw);
			if (gz && tracers.on() && t++ < 5) Draw.line(from, mid, c.argb(), 1.5f, true);
		}
	}
}
