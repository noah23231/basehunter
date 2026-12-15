package dev.basehunter.modules;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;

import dev.basehunter.core.Config;
import dev.basehunter.core.Log;
import dev.basehunter.core.Module;
import dev.basehunter.core.Setting;
import dev.basehunter.util.Draw;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Scans loaded chunks for blocks players place and scores each chunk, then merges neighbouring scoring chunks into "bases".
 * Only chunks the server has sent to you can be scanned (your server's view distance is the hard limit).
 */
public final class BaseFinder extends Module {
	public static BaseFinder INSTANCE;

	// ------------------------------------------------------------------ results
	public static final class ChunkRes {
		public final int cx, cz;
		final int[] counts = new int[BlockCat.values().length];
		final int[] flags = new int[BlockCat.Flag.values().length];
		int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
		double sx, sy, sz; int hits;
		long[] markPos = new long[0]; byte[] markCat = new byte[0]; int marks;
		double score;
		ChunkRes(int cx, int cz) { this.cx = cx; this.cz = cz; }
		void mark(long pos, BlockCat c, int max) {
			if (marks >= max) return;
			if (marks == markPos.length) { int n = Math.max(8, marks * 2); markPos = Arrays.copyOf(markPos, n); markCat = Arrays.copyOf(markCat, n); }
			markPos[marks] = pos; markCat[marks++] = (byte) c.ordinal();
		}
	}

	public static final class Base {
		public final List<ChunkRes> chunks = new ArrayList<>();
		public double score;
		public int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
		public double cx, cy, cz;
		public int storage, beds, flagsVillage;
		public String top = "";
		public int id;
	}

	private final Map<Long, ChunkRes> results = new HashMap<>();
	private final ArrayDeque<Long> pending = new ArrayDeque<>();
	private final Set<Long> pendingSet = new HashSet<>();
	private final ConcurrentLinkedQueue<Long> loadedEvents = new ConcurrentLinkedQueue<>();
	private volatile List<Base> bases = List.of();
	private final Set<Long> notified = new HashSet<>();
	private final List<int[]> ignored = new ArrayList<>(); // {dimHash, x, z}
	private final IdentityHashMap<Block, BlockCat.Info> infoCache = new IdentityHashMap<>();
	private int tick;
	private long lastScanMs; private int lastScanChunks;

	private final Weights weights = new Weights();

	// ---------------------------------------------------------------- settings: scanning
	final Setting.Num radius = add(new Setting.Num("Scan radius (chunks)", "How far around you loaded chunks are scanned. Capped by the server's view distance.", 32, 2, 64, 1));
	final Setting.Num budget = add(new Setting.Num("Scan budget (ms/tick)", "Max main-thread time spent scanning per tick. Lower = smoother, slower discovery.", 3, 0.5, 20, 0.5));
	final Setting.Num rescan = add(new Setting.Num("Rescan every (s)", "Re-scan all chunks in range to catch builds placed while loaded. 0 = only scan on chunk load.", 0, 0, 300, 5));
	final Setting.Bool keepUnloaded = add(new Setting.Bool("Remember unloaded chunks", "Keep results for chunks you have moved away from, so found bases stay on the list.", true));
	final Setting.Num maxStored = add(new Setting.Num("Max remembered chunks", "Memory cap for remembered chunk results.", 30000, 1000, 200000, 1000).showIf(keepUnloaded::on));
	final Setting.Num yMin = add(new Setting.Num("Min Y", "Ignore blocks below this height.", -64, -64, 320, 1));
	final Setting.Num yMax = add(new Setting.Num("Max Y", "Ignore blocks above this height.", 320, -64, 320, 1));
	final Setting.Bool dimFilter = add(new Setting.Bool("Dimension-aware filter", "Skip blocks that generate naturally in this dimension (nether bricks/blackstone in the Nether, purpur in the End).", true));
	// ---------------------------------------------------------------- settings: scoring
	final Setting.Num minChunk = add(new Setting.Num("Min chunk score", "A chunk must reach this to count as part of a base.", 25, 1, 500, 1));
	final Setting.Num minBase = add(new Setting.Num("Min base score", "Total score a merged base must reach to be listed.", 40, 1, 2000, 1));
	final Setting.Num minDistinct = add(new Setting.Num("Min distinct block types", "A chunk needs this many different scored categories. Natural structures usually have few.", 3, 1, 10, 1));
	final Setting.Num minContainers = add(new Setting.Num("Min storage in chunk", "Require at least this many chests/barrels/shulkers in the chunk. 0 = off.", 0, 0, 50, 1));
	final Setting.Num diversity = add(new Setting.Num("Diversity bonus", "Score multiplier added per extra category beyond the first (0.15 = +15% each).", 0.15, 0, 1, 0.05));
	final Setting.Num clusterGap = add(new Setting.Num("Merge gap (chunks)", "Scoring chunks within this many chunks of each other form one base.", 2, 1, 6, 1));
	final Setting.Num sizeBonus = add(new Setting.Num("Size bonus per chunk", "Base score multiplier per extra chunk (0.1 = +10% each, max x3).", 0.1, 0, 0.5, 0.05));
	// ---------------------------------------------------------------- settings: natural structure filters
	final Setting.Bool structFilter = add(new Setting.Bool("Natural structure filter", "Down-rank chunks that look like villages, ancient cities or mineshafts.", true));
	final Setting.Num villagePen = add(new Setting.Num("Village multiplier", "Score multiplier for chunks near a village bell. 1 = no penalty.", 0.35, 0, 1, 0.05).showIf(structFilter::on));
	final Setting.Num villageRad = add(new Setting.Num("Village radius (chunks)", "How far from a bell the penalty applies.", 3, 0, 8, 1).showIf(structFilter::on));
	final Setting.Num ancientPen = add(new Setting.Num("Ancient city multiplier", "Score multiplier for chunks with sculk shriekers/sensors/reinforced deepslate.", 0.2, 0, 1, 0.05).showIf(structFilter::on));
	final Setting.Num minePen = add(new Setting.Num("Mineshaft multiplier", "Score multiplier when a chunk has many cobwebs and rails.", 0.4, 0, 1, 0.05).showIf(structFilter::on));
	// ---------------------------------------------------------------- settings: results
	final Setting.Num maxDist = add(new Setting.Num("Max distance (blocks)", "Hide bases farther than this. 0 = unlimited.", 0, 0, 20000, 50));
	final Setting.Num hideNear = add(new Setting.Num("Hide within (blocks)", "Hide bases closer than this (e.g. your own). 0 = off.", 0, 0, 1000, 10));
	final Setting.Num ignoreRadius = add(new Setting.Num("Ignore-zone radius", "Radius used by the 'Ignore base here' button.", 128, 16, 1000, 16));
	final Setting.Num maxShown = add(new Setting.Num("Max bases shown", "Only the highest-scoring N bases are rendered/listed.", 8, 1, 50, 1));
	final Setting.Num updateEvery = add(new Setting.Num("Recompute every (ticks)", "How often scores/bases are rebuilt from chunk data.", 20, 5, 200, 5));
	final Setting.Bool notify = add(new Setting.Bool("Chat notify", "Print a client-side message when a new base appears.", true));
	final Setting.Num notifyScore = add(new Setting.Num("Notify at score", "Only notify for bases at or above this score.", 80, 1, 2000, 5).showIf(notify::on));
	// ---------------------------------------------------------------- settings: rendering
	final Setting.Choice boxMode = add(new Setting.Choice("Base box", "Merged = one box per base, Per-chunk = a box for each scoring chunk.", "Merged", "Off", "Merged", "Per-chunk"));
	final Setting.Choice style = add(new Setting.Choice("Box style", "Outline, filled or both.", "Both", "Outline", "Filled", "Both"));
	final Setting.Num lineW = add(new Setting.Num("Line width", "Outline thickness.", 2, 1, 8, 0.5));
	final Setting.Num fillA = add(new Setting.Num("Fill opacity", "Alpha of filled boxes.", 0.18, 0.02, 0.8, 0.02));
	final Setting.Bool fullHeight = add(new Setting.Bool("Full-height columns", "Draw the box from bedrock to sky instead of just around the found blocks.", false));
	final Setting.Bool through = add(new Setting.Bool("Through walls", "Draw on top of terrain (Gizmos backend only).", true));
	final Setting.Num highScore = add(new Setting.Num("High tier score", "Bases at/above this use the High color.", 250, 10, 3000, 10));
	final Setting.Num midScore = add(new Setting.Num("Mid tier score", "Bases at/above this use the Mid color.", 120, 5, 3000, 5));
	final Setting.Color cLow = add(new Setting.Color("Low tier color", "Color of low-scoring bases.", "Yellow"));
	final Setting.Color cMid = add(new Setting.Color("Mid tier color", "Color of mid-scoring bases.", "Orange"));
	final Setting.Color cHigh = add(new Setting.Color("High tier color", "Color of high-scoring bases.", "Red"));
	final Setting.Bool labels = add(new Setting.Bool("Labels", "Floating text above each base (Gizmos backend only).", true));
	final Setting.Bool lblScore = add(new Setting.Bool("Label: score", "Show score in the label.", true).showIf(labels::on));
	final Setting.Bool lblDist = add(new Setting.Bool("Label: distance", "Show distance in the label.", true).showIf(labels::on));
	final Setting.Bool lblCoords = add(new Setting.Bool("Label: coordinates", "Show center coordinates in the label.", true).showIf(labels::on));
	final Setting.Bool lblBreak = add(new Setting.Bool("Label: contents", "Show storage/bed counts in the label.", true).showIf(labels::on));
	final Setting.Bool tracers = add(new Setting.Bool("Tracers", "Line from your crosshair to each base (Gizmos backend only).", true));
	final Setting.Num tracerCount = add(new Setting.Num("Tracer count", "Draw tracers to the top N bases.", 3, 1, 20, 1).showIf(tracers::on));
	final Setting.Num tracerW = add(new Setting.Num("Tracer width", "Line width.", 2, 1, 8, 0.5).showIf(tracers::on));
	final Setting.Bool blockHl = add(new Setting.Bool("Highlight blocks", "Box individual storage/bed/workstation/etc. blocks inside bases (per-type toggles on the Block Weights page).", true));
	final Setting.Num hlRange = add(new Setting.Num("Highlight range (blocks)", "Only highlight blocks within this distance of you.", 96, 16, 512, 16).showIf(blockHl::on));
	final Setting.Num hlMax = add(new Setting.Num("Max highlighted blocks", "Cap on highlighted blocks per frame.", 300, 10, 2000, 10).showIf(blockHl::on));
	// ---------------------------------------------------------------- actions
	{
		add(new Setting.Action("Rescan everything", "Clear results and re-scan all loaded chunks in range.", this::rescanAll));
		add(new Setting.Action("Clear results", "Forget all found chunks and bases.", this::clearAll));
		add(new Setting.Action("Ignore base here", "Add an ignore-zone at your position (e.g. your own base). Saved to config/basehunter-ignored.txt.", this::ignoreHere));
		add(new Setting.Action("Clear ignore zones", "Remove all ignore zones.", this::clearIgnored));
		add(new Setting.Action("Export bases to file", "Write the current base list to config/basehunter-bases-*.txt.", this::export));
	}

	public BaseFinder() {
		super("Base Finder", "Scores loaded chunks for player-built blocks and marks likely bases.", Category.BASE_FINDING);
		INSTANCE = this;
		loadIgnored();
	}

	public Module weights() { return weights; }
	public List<Base> bases() { return bases; }
	public java.util.Collection<ChunkRes> chunkResults() { return results.values(); }
	public double rawScore(ChunkRes r) { return score(r); }
	public String scanStatus() { return results.size() + " chunks, " + pending.size() + " queued, last " + lastScanMs + "ms/" + lastScanChunks; }

	/** Per-category settings page. */
	private final class Weights extends Module {
		final List<BlockCat.Cfg> cfgs = new ArrayList<>();
		Weights() {
			super("Block Weights", "Per-category toggle, weight, cap, highlight and color.", Category.BASE_FINDING);
			settingsOnly = true;
			for (BlockCat c : BlockCat.values()) cfgs.add(new BlockCat.Cfg(c, this, s -> add(s)));
		}
	}

	// ----------------------------------------------------------------- events
	@Override public void onChunkLoad(int cx, int cz) { chunkLoaded(cx, cz); }
	@Override public void onChunkUnload(int cx, int cz) { chunkUnloaded(cx, cz); }
	public void chunkLoaded(int cx, int cz) { loadedEvents.add(ChunkPosKey.of(cx, cz)); }
	public void chunkUnloaded(int cx, int cz) {
		if (!keepUnloaded.on()) { results.remove(ChunkPosKey.of(cx, cz)); }
	}

	@Override public void onWorldChange() { clearAll(); notified.clear(); loadedEvents.clear(); }
	@Override protected void onEnable() { if (Minecraft.getInstance().level != null) rescanAll(); }

	// ------------------------------------------------------------------- tick
	@Override public void onTick(Minecraft mc) {
		tick++;
		int pcx = mc.player.getBlockX() >> 4, pcz = mc.player.getBlockZ() >> 4;
		int r = radius.i();
		Long k;
		while ((k = loadedEvents.poll()) != null) {
			int cx = ChunkPosKey.x(k), cz = ChunkPosKey.z(k);
			if (Math.abs(cx - pcx) <= r && Math.abs(cz - pcz) <= r) enqueue(k);
		}
		if (tick % 100 == 0) discover(mc, pcx, pcz, r);
		if (rescan.i() > 0 && tick % (rescan.i() * 20) == 0) rescanAll();
		process(mc, pcx, pcz);
		if (tick % updateEvery.i() == 0) recompute(mc);
	}

	private void enqueue(long k) { if (pendingSet.add(k)) pending.add(k); }

	private void discover(Minecraft mc, int pcx, int pcz, int r) {
		for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
			int cx = pcx + dx, cz = pcz + dz;
			long k = ChunkPosKey.of(cx, cz);
			if (!results.containsKey(k) && !pendingSet.contains(k) && mc.level.hasChunk(cx, cz)) enqueue(k);
		}
	}

	public void rescanAll() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null || mc.player == null) return;
		int pcx = mc.player.getBlockX() >> 4, pcz = mc.player.getBlockZ() >> 4, r = radius.i();
		for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++)
			if (mc.level.hasChunk(pcx + dx, pcz + dz)) enqueue(ChunkPosKey.of(pcx + dx, pcz + dz));
	}

	public void clearAll() { results.clear(); pending.clear(); pendingSet.clear(); bases = List.of(); }

	private void process(Minecraft mc, int pcx, int pcz) {
		if (pending.isEmpty()) return;
		long start = System.nanoTime(), limit = (long) (budget.d() * 1_000_000.0);
		int done = 0;
		boolean nether = mc.level.dimension() == Level.NETHER, end = mc.level.dimension() == Level.END;
		while (!pending.isEmpty() && System.nanoTime() - start < limit) {
			long k = pending.poll(); pendingSet.remove(k);
			int cx = ChunkPosKey.x(k), cz = ChunkPosKey.z(k);
			if (!mc.level.hasChunk(cx, cz)) continue;
			LevelChunk chunk = mc.level.getChunk(cx, cz);
			results.put(k, scan(chunk, cx, cz, nether, end));
			done++;
		}
		lastScanMs = (System.nanoTime() - start) / 1_000_000; lastScanChunks = done;
		if (results.size() > maxStored.i()) trim(pcx, pcz);
	}

	private void trim(int pcx, int pcz) {
		List<Map.Entry<Long, ChunkRes>> all = new ArrayList<>(results.entrySet());
		all.sort(Comparator.comparingInt(e -> -(Math.abs(e.getValue().cx - pcx) + Math.abs(e.getValue().cz - pcz))));
		int drop = results.size() - maxStored.i() + 500;
		for (int i = 0; i < drop && i < all.size(); i++) results.remove(all.get(i).getKey());
	}

	private BlockCat.Info info(Block b) {
		BlockCat.Info i = infoCache.get(b);
		if (i == null) { i = BlockCat.classify(BuiltInRegistries.BLOCK.getKey(b).getPath()); infoCache.put(b, i); }
		return i;
	}

	private ChunkRes scan(LevelChunk chunk, int cx, int cz, boolean nether, boolean end) {
		ChunkRes r = new ChunkRes(cx, cz);
		LevelChunkSection[] secs = chunk.getSections();
		int minSec = chunk.getMinSectionY();
		int lo = yMin.i(), hi = yMax.i();
		boolean dimF = dimFilter.on();
		int markCap = 96;
		for (int si = 0; si < secs.length; si++) {
			LevelChunkSection sec = secs[si];
			if (sec == null || sec.hasOnlyAir()) continue;
			int baseY = (minSec + si) << 4;
			if (baseY + 15 < lo || baseY > hi) continue;
			if (!sec.maybeHas(st -> info(st.getBlock()) != BlockCat.NONE)) continue;
			for (int y = 0; y < 16; y++) {
				int wy = baseY + y;
				if (wy < lo || wy > hi) continue;
				for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
					BlockState st = sec.getBlockState(x, y, z);
					BlockCat.Info inf = info(st.getBlock());
					if (inf == BlockCat.NONE) continue;
					if (inf.flag() != null) r.flags[inf.flag().ordinal()]++;
					BlockCat c = inf.cat();
					if (c == null) continue;
					if (dimF && ((nether && inf.natNether()) || (end && inf.natEnd()))) continue;
					r.counts[c.ordinal()]++;
					int wx = (cx << 4) + x, wz = (cz << 4) + z;
					if (c.defWeight >= 1.0) {
						r.minY = Math.min(r.minY, wy); r.maxY = Math.max(r.maxY, wy);
						r.sx += wx; r.sy += wy; r.sz += wz; r.hits++;
					}
					if (c.marks) r.mark(BlockPos.asLong(wx, wy, wz), c, markCap);
				}
			}
		}
		return r;
	}

	// ---------------------------------------------------------------- scoring
	private double score(ChunkRes r) { return score(r, true); }
	/** same scoring without the min-distinct / min-storage gates (used by Sus Chunk Finder) */
	public double looseScore(ChunkRes r) { return score(r, false); }

	private double score(ChunkRes r, boolean strict) {
		double s = 0; int distinct = 0;
		for (BlockCat.Cfg c : weights.cfgs) {
			if (!c.enabled.on()) continue;
			int n = r.counts[c.cat.ordinal()];
			if (n <= 0) continue;
			double w = c.weight.d();
			if (w <= 0) continue;
			s += w * Math.min(n, c.cap.i());
			distinct++;
		}
		if (strict && distinct < minDistinct.i()) return 0;
		if (strict && minContainers.i() > 0 && r.counts[BlockCat.STORAGE.ordinal()] < minContainers.i()) return 0;
		s *= 1.0 + diversity.d() * (distinct - 1);
		if (structFilter.on()) {
			if (r.flags[BlockCat.Flag.ANCIENT_CITY.ordinal()] > 0) s *= ancientPen.d();
			if (r.flags[BlockCat.Flag.MINESHAFT_WEB.ordinal()] >= 6 && r.flags[BlockCat.Flag.MINESHAFT_RAIL.ordinal()] >= 6) s *= minePen.d();
		}
		return s;
	}

	private void recompute(Minecraft mc) {
		int vr = villageRad.i();
		Set<Long> villages = new HashSet<>();
		if (structFilter.on() && villagePen.d() < 1.0) {
			for (ChunkRes r : results.values()) if (r.flags[BlockCat.Flag.VILLAGE.ordinal()] > 0) villages.add(ChunkPosKey.of(r.cx, r.cz));
		}
		Map<Long, ChunkRes> cand = new HashMap<>();
		for (Map.Entry<Long, ChunkRes> e : results.entrySet()) {
			ChunkRes r = e.getValue();
			double s = score(r);
			if (s > 0 && !villages.isEmpty()) {
				outer:
				for (int dx = -vr; dx <= vr; dx++) for (int dz = -vr; dz <= vr; dz++)
					if (villages.contains(ChunkPosKey.of(r.cx + dx, r.cz + dz))) { s *= villagePen.d(); break outer; }
			}
			r.score = s;
			if (s >= minChunk.d()) cand.put(e.getKey(), r);
		}
		// union-find by chunk adjacency within the merge gap
		int gap = clusterGap.i();
		Map<Long, Long> parent = new HashMap<>();
		for (Long k : cand.keySet()) parent.put(k, k);
		for (ChunkRes r : cand.values()) {
			long a = ChunkPosKey.of(r.cx, r.cz);
			for (int dx = -gap; dx <= gap; dx++) for (int dz = -gap; dz <= gap; dz++) {
				if (dx == 0 && dz == 0) continue;
				long b = ChunkPosKey.of(r.cx + dx, r.cz + dz);
				if (cand.containsKey(b)) union(parent, a, b);
			}
		}
		Map<Long, Base> groups = new HashMap<>();
		for (ChunkRes r : cand.values()) {
			Base b = groups.computeIfAbsent(find(parent, ChunkPosKey.of(r.cx, r.cz)), x -> new Base());
			b.chunks.add(r);
		}
		Vec3 me = mc.player.position();
		List<Base> out = new ArrayList<>();
		for (Base b : groups.values()) {
			double sum = 0, sx = 0, sy = 0, sz = 0; int hits = 0;
			for (ChunkRes r : b.chunks) {
				sum += r.score; sx += r.sx; sy += r.sy; sz += r.sz; hits += r.hits;
				b.minX = Math.min(b.minX, r.cx << 4); b.maxX = Math.max(b.maxX, (r.cx << 4) + 16);
				b.minZ = Math.min(b.minZ, r.cz << 4); b.maxZ = Math.max(b.maxZ, (r.cz << 4) + 16);
				if (r.minY != Integer.MAX_VALUE) { b.minY = Math.min(b.minY, r.minY); b.maxY = Math.max(b.maxY, r.maxY + 1); }
				b.storage += r.counts[BlockCat.STORAGE.ordinal()]; b.beds += r.counts[BlockCat.BEDS.ordinal()];
			}
			if (b.minY == Integer.MAX_VALUE) { b.minY = mc.level.getMinY(); b.maxY = b.minY + 16; }
			b.score = sum * Math.min(3.0, 1.0 + sizeBonus.d() * (b.chunks.size() - 1));
			if (b.score < minBase.d()) continue;
			b.cx = (b.minX + b.maxX) / 2.0; b.cz = (b.minZ + b.maxZ) / 2.0;
			b.cy = hits > 0 ? sy / hits : (b.minY + b.maxY) / 2.0;
			if (hits > 0) { b.cx = sx / hits; b.cz = sz / hits; }
			double d = Math.hypot(b.cx - me.x, b.cz - me.z);
			if (maxDist.i() > 0 && d > maxDist.i()) continue;
			if (hideNear.i() > 0 && d < hideNear.i()) continue;
			if (isIgnored(mc, b)) continue;
			b.top = describe(b);
			out.add(b);
		}
		out.sort((a, b) -> Double.compare(b.score, a.score));
		if (out.size() > maxShown.i()) out = new ArrayList<>(out.subList(0, maxShown.i()));
		int id = 1; for (Base b : out) b.id = id++;
		bases = out;
		if (notify.on()) announce(mc, out);
	}

	private String describe(Base b) {
		int[] t = new int[BlockCat.values().length];
		for (ChunkRes r : b.chunks) for (int i = 0; i < t.length; i++) t[i] += r.counts[i];
		StringBuilder sb = new StringBuilder();
		if (t[BlockCat.STORAGE.ordinal()] > 0) sb.append(t[BlockCat.STORAGE.ordinal()]).append(" storage ");
		if (t[BlockCat.BEDS.ordinal()] > 0) sb.append(t[BlockCat.BEDS.ordinal()]).append(" beds ");
		if (t[BlockCat.REDSTONE.ordinal()] > 0) sb.append(t[BlockCat.REDSTONE.ordinal()]).append(" redstone ");
		if (t[BlockCat.PORTAL.ordinal()] > 0) sb.append("portal ");
		return sb.toString().trim();
	}

	private void announce(Minecraft mc, List<Base> out) {
		for (Base b : out) {
			if (b.score < notifyScore.d()) continue;
			long key = ChunkPosKey.of((int) Math.floor(b.cx / 64), (int) Math.floor(b.cz / 64));
			if (!notified.add(key)) continue;
			mc.player.displayClientMessage(Component.literal(String.format(Locale.ROOT, "[BaseHunter] base score %.0f near %d, %d, %d (%s)",
					b.score, (int) b.cx, (int) b.cy, (int) b.cz, b.top)), false);
		}
	}

	private static long find0(Map<Long, Long> p, long a) { long r = a; while (p.get(r) != r) r = p.get(r); return r; }
	private static long find(Map<Long, Long> p, long a) { long r = find0(p, a); while (p.get(a) != r) { long n = p.get(a); p.put(a, r); a = n; } return r; }
	private static void union(Map<Long, Long> p, long a, long b) { long ra = find(p, a), rb = find(p, b); if (ra != rb) p.put(ra, rb); }

	// -------------------------------------------------------------- ignoring
	private int dimHash(Minecraft mc) { return mc.level.dimension().toString().hashCode(); }

	private boolean isIgnored(Minecraft mc, Base b) {
		int dh = dimHash(mc);
		for (int[] z : ignored) if (z[0] == dh && Math.hypot(b.cx - z[1], b.cz - z[2]) <= ignoreRadius.d()) return true;
		return false;
	}

	private Path ignoredFile() { return Config.dir().resolve("basehunter-ignored.txt"); }

	private void ignoreHere() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.level == null) return;
		ignored.add(new int[]{dimHash(mc), (int) mc.player.getX(), (int) mc.player.getZ()});
		saveIgnored();
		mc.player.displayClientMessage(Component.literal("[BaseHunter] ignoring bases within " + ignoreRadius.i() + " blocks of here"), false);
	}

	private void clearIgnored() { ignored.clear(); saveIgnored(); }

	private void saveIgnored() {
		StringBuilder sb = new StringBuilder("# dimensionHash x z\n");
		for (int[] z : ignored) sb.append(z[0]).append(' ').append(z[1]).append(' ').append(z[2]).append('\n');
		try { Files.writeString(ignoredFile(), sb.toString()); } catch (IOException e) { Log.err("ignored save", e); }
	}

	private void loadIgnored() {
		try {
			if (!Files.exists(ignoredFile())) return;
			for (String l : Files.readAllLines(ignoredFile())) {
				if (l.startsWith("#") || l.isBlank()) continue;
				String[] p = l.trim().split("\\s+");
				if (p.length == 3) ignored.add(new int[]{Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])});
			}
		} catch (Exception e) { Log.err("ignored load", e); }
	}

	// ------------------------------------------------------------------ export
	private void export() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null) return;
		String server = mc.getCurrentServer() != null ? mc.getCurrentServer().ip : "local";
		String dim = mc.level.dimension().toString();
		String name = ("basehunter-bases-" + server + "-" + dim + ".txt").replaceAll("[^A-Za-z0-9._-]", "_");
		StringBuilder sb = new StringBuilder("# rank score x y z chunks contents\n");
		for (Base b : bases) sb.append(String.format(Locale.ROOT, "%d %.0f %d %d %d %d %s%n", b.id, b.score, (int) b.cx, (int) b.cy, (int) b.cz, b.chunks.size(), b.top));
		try {
			Files.writeString(Config.dir().resolve(name), sb.toString());
			mc.player.displayClientMessage(Component.literal("[BaseHunter] wrote config/" + name), false);
		} catch (IOException e) { Log.err("export", e); }
	}

	// ------------------------------------------------------------------ render
	@Override public void onRender(Minecraft mc, LevelRenderContext ctx) {
		List<Base> list = bases;
		if (list.isEmpty()) return;
		Vec3 eye = mc.player.getEyePosition();
		boolean gz = Draw.supportsLinesAndText();
		boolean tw = through.on();
		Draw.Style st = Draw.Style.valueOf(style.get().toUpperCase(Locale.ROOT));
		int worldMin = mc.level.getMinY(), worldMax = mc.level.getMaxY();
		int tr = 0;
		for (Base b : list) {
			Setting.Color col = b.score >= highScore.d() ? cHigh : b.score >= midScore.d() ? cMid : cLow;
			int stroke = col.argb(), fill = col.argb(fillA.f());
			double y0 = fullHeight.on() ? worldMin : b.minY, y1 = fullHeight.on() ? worldMax : b.maxY;
			if (boxMode.is("Merged")) {
				Draw.box(new AABB(b.minX, y0, b.minZ, b.maxX, y1, b.maxZ), stroke, fill, st, lineW.f(), tw);
			} else if (boxMode.is("Per-chunk")) {
				for (ChunkRes r : b.chunks) {
					double cy0 = fullHeight.on() ? worldMin : (r.minY == Integer.MAX_VALUE ? b.minY : r.minY);
					double cy1 = fullHeight.on() ? worldMax : (r.minY == Integer.MAX_VALUE ? b.maxY : r.maxY + 1);
					Draw.box(new AABB(r.cx << 4, cy0, r.cz << 4, (r.cx << 4) + 16, cy1, (r.cz << 4) + 16), stroke, fill, st, lineW.f(), tw);
				}
			}
			Vec3 center = new Vec3(b.cx, b.cy, b.cz);
			if (gz && labels.on()) {
				StringBuilder sb = new StringBuilder("#" + b.id);
				if (lblScore.on()) sb.append("  ").append(Math.round(b.score));
				if (lblDist.on()) sb.append("  ").append(Math.round(eye.distanceTo(center))).append("m");
				if (lblCoords.on()) sb.append("  [").append((int) b.cx).append(' ').append((int) b.cy).append(' ').append((int) b.cz).append(']');
				if (lblBreak.on() && !b.top.isEmpty()) sb.append("  ").append(b.top);
				Draw.text(sb.toString(), new Vec3(b.cx, b.maxY + 2, b.cz), stroke, tw);
			}
			if (gz && tracers.on() && tr++ < tracerCount.i()) {
				Vec3 from = eye.add(mc.player.getViewVector(1.0f).scale(0.7));
				Draw.line(from, center, stroke, tracerW.f(), true);
			}
		}
		if (blockHl.on()) highlightBlocks(mc, list, eye, st, tw);
	}

	private void highlightBlocks(Minecraft mc, List<Base> list, Vec3 eye, Draw.Style st, boolean tw) {
		double rng = hlRange.d(), rng2 = rng * rng;
		int budgetLeft = hlMax.i();
		for (Base b : list) for (ChunkRes r : b.chunks) {
			for (int i = 0; i < r.marks && budgetLeft > 0; i++) {
				BlockCat.Cfg cfg = weights.cfgs.get(r.markCat[i]);
				if (!cfg.enabled.on() || !cfg.highlight.on()) continue;
				long p = r.markPos[i];
				double x = BlockPos.getX(p), y = BlockPos.getY(p), z = BlockPos.getZ(p);
				double dx = x + 0.5 - eye.x, dy = y + 0.5 - eye.y, dz = z + 0.5 - eye.z;
				if (dx * dx + dy * dy + dz * dz > rng2) continue;
				Draw.box(new AABB(x, y, z, x + 1, y + 1, z + 1), cfg.color.argb(), cfg.color.argb(0.25f), st, 1.5f, tw);
				budgetLeft--;
			}
		}
	}

	/** Packs chunk coords into one long key (same layout as ChunkPos.asLong). */
	static final class ChunkPosKey {
		static long of(int x, int z) { return ((long) x & 0xFFFFFFFFL) | (((long) z & 0xFFFFFFFFL) << 32); }
		static int x(long k) { return (int) k; }
		static int z(long k) { return (int) (k >> 32); }
	}
}
