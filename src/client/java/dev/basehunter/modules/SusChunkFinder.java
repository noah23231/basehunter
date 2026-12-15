package dev.basehunter.modules;

import java.util.*;

import dev.basehunter.core.Module;
import dev.basehunter.core.Setting;
import dev.basehunter.util.Draw;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Flags single chunks that contain player-style blocks even when they are too small to count as a base.
 * Uses Base Finder's scan data (so Base Finder must be on) with the same block weights but without its
 * "min distinct types" gate.
 */
public final class SusChunkFinder extends Module {
	private record Sus(BaseFinder.ChunkRes r, double score, double dist) { }

	private final Setting.Num minScore = add(new Setting.Num("Min suspicion score", "Loose chunk score needed to flag a chunk (Block Weights page controls the weights).", 10, 1, 300, 1));
	private final Setting.Num maxScore = add(new Setting.Num("Max score (0 = off)", "Hide chunks above this (they are better handled by Base Finder).", 0, 0, 1000, 5));
	private final Setting.Bool hideBases = add(new Setting.Bool("Hide chunks inside found bases", "Skip chunks Base Finder already merged into a base.", true));
	private final Setting.Num minStorage = add(new Setting.Num("Min storage blocks", "Require this many chests/barrels/shulkers in the chunk. 0 = off.", 0, 0, 30, 1));
	private final Setting.Num range = add(new Setting.Num("Draw range (chunks)", "Only draw flagged chunks within this many chunks.", 16, 2, 64, 1));
	private final Setting.Num maxShown = add(new Setting.Num("Max flagged shown", "Strongest N chunks drawn.", 30, 1, 300, 1));
	private final Setting.Color low = add(new Setting.Color("Low color", "Weak suspicion.", "Yellow"));
	private final Setting.Color high = add(new Setting.Color("High color", "Strong suspicion.", "Magenta"));
	private final Setting.Num highAt = add(new Setting.Num("High at score", "Scores at/above this use the High colour.", 25, 2, 500, 1));
	private final Setting.Choice style = add(new Setting.Choice("Style", "Outline, filled or both.", "Outline", "Outline", "Filled", "Both"));
	private final Setting.Num lineW = add(new Setting.Num("Line width", "Outline thickness.", 1.5, 1, 8, 0.5));
	private final Setting.Num fillA = add(new Setting.Num("Fill opacity", "Alpha of filled boxes.", 0.12, 0.02, 0.8, 0.02));
	private final Setting.Bool fullHeight = add(new Setting.Bool("Full-height columns", "Bedrock to sky instead of around the found blocks.", false));
	private final Setting.Bool through = add(new Setting.Bool("Through walls", "Draw on top of terrain (Gizmos backend only).", true));
	private final Setting.Bool labels = add(new Setting.Bool("Labels", "Score (+ storage count) over each chunk (Gizmos backend only).", true));
	private final Setting.Bool notify = add(new Setting.Bool("Chat notify", "Message when a new suspicious chunk is flagged.", false));

	private List<Sus> flagged = List.of();
	private final Set<Long> notified = new HashSet<>();
	private int tick;

	public SusChunkFinder() { super("Sus Chunk Finder", "Flags individual chunks with player-style blocks. Needs Base Finder's scan.", Category.BASE_FINDING); }

	@Override protected void onEnable() {
		BaseFinder bf = BaseFinder.INSTANCE;
		if (bf != null && !bf.enabled()) {
			bf.setEnabled(true);
			var p = Minecraft.getInstance().player;
			if (p != null) p.displayClientMessage(Component.literal("[BaseHunter] Sus Chunk Finder uses Base Finder's scan, so Base Finder was switched on."), false);
		}
	}

	@Override public void onWorldChange() { flagged = List.of(); notified.clear(); }

	@Override public void onTick(Minecraft mc) {
		if (tick++ % 20 != 0) return;
		BaseFinder bf = BaseFinder.INSTANCE;
		if (bf == null) return;
		Set<Long> inBase = new HashSet<>();
		if (hideBases.on()) for (BaseFinder.Base b : bf.bases()) for (BaseFinder.ChunkRes r : b.chunks) inBase.add(((long) r.cx & 0xFFFFFFFFL) | (((long) r.cz & 0xFFFFFFFFL) << 32));
		int pcx = mc.player.getBlockX() >> 4, pcz = mc.player.getBlockZ() >> 4;
		List<Sus> out = new ArrayList<>();
		for (BaseFinder.ChunkRes r : bf.chunkResults()) {
			int dcx = r.cx - pcx, dcz = r.cz - pcz;
			if (Math.max(Math.abs(dcx), Math.abs(dcz)) > range.i()) continue;
			if (hideBases.on() && inBase.contains(((long) r.cx & 0xFFFFFFFFL) | (((long) r.cz & 0xFFFFFFFFL) << 32))) continue;
			double s = bf.looseScore(r);
			if (s < minScore.d() || (maxScore.i() > 0 && s > maxScore.i())) continue;
			if (minStorage.i() > 0 && storage(r) < minStorage.i()) continue;
			out.add(new Sus(r, s, Math.hypot(dcx, dcz)));
		}
		out.sort((a, b) -> Double.compare(b.score, a.score));
		if (out.size() > maxShown.i()) out = new ArrayList<>(out.subList(0, maxShown.i()));
		flagged = out;
		if (notify.on()) for (Sus s : out) {
			long k = ((long) s.r.cx & 0xFFFFFFFFL) | (((long) s.r.cz & 0xFFFFFFFFL) << 32);
			if (notified.add(k)) mc.player.displayClientMessage(Component.literal(String.format(Locale.ROOT, "[BaseHunter] sus chunk %d,%d score %.0f", s.r.cx << 4, s.r.cz << 4, s.score)), false);
		}
	}

	private static int storage(BaseFinder.ChunkRes r) { return r.counts[BlockCat.STORAGE.ordinal()]; }

	@Override public void onRender(Minecraft mc, LevelRenderContext ctx) {
		Draw.Style st = Draw.Style.valueOf(style.get().toUpperCase(Locale.ROOT));
		boolean gz = Draw.supportsLinesAndText(), tw = through.on();
		int wmin = mc.level.getMinY(), wmax = mc.level.getMaxY();
		for (Sus s : flagged) {
			BaseFinder.ChunkRes r = s.r;
			Setting.Color c = s.score >= highAt.d() ? high : low;
			double y0 = fullHeight.on() || r.minY == Integer.MAX_VALUE ? wmin : r.minY, y1 = fullHeight.on() || r.minY == Integer.MAX_VALUE ? wmax : r.maxY + 1;
			Draw.box(new AABB(r.cx << 4, y0, r.cz << 4, (r.cx << 4) + 16, y1, (r.cz << 4) + 16), c.argb(), c.argb(fillA.f()), st, lineW.f(), tw);
			if (gz && labels.on()) Draw.text(Math.round(s.score) + (storage(r) > 0 ? " (" + storage(r) + " storage)" : ""), new Vec3((r.cx << 4) + 8, y1 + 1, (r.cz << 4) + 8), c.argb(), tw);
		}
	}
}
