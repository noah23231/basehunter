package dev.basehunter.modules;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;

import dev.basehunter.core.Module;
import dev.basehunter.core.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.chunk.LevelChunk;

/** Shared queue/budget/rescan logic for modules that remember per-chunk results. */
abstract class ChunkScanModule extends Module {
	protected final Setting.Num scanRadius = add(new Setting.Num("Scan radius (chunks)", "How far around you loaded chunks are scanned.", 24, 2, 64, 1));
	protected final Setting.Num budgetMs = add(new Setting.Num("Scan budget (ms/tick)", "Max main-thread time spent scanning per tick.", 2, 0.5, 20, 0.5));
	protected final Setting.Num rescanSec = add(new Setting.Num("Rescan every (s)", "Re-scan chunks in range to catch changes. 0 = only on chunk load.", 20, 0, 300, 5));
	protected final Setting.Bool remember = add(new Setting.Bool("Remember unloaded chunks", "Keep results after you move away.", true));

	private final ArrayDeque<Long> pending = new ArrayDeque<>();
	private final Set<Long> pendingSet = new HashSet<>();
	private final ConcurrentLinkedQueue<Long> loaded = new ConcurrentLinkedQueue<>();
	private int tick;

	protected ChunkScanModule(String name, String desc, Category cat) { super(name, desc, cat); }

	protected abstract void scan(Minecraft mc, LevelChunk chunk, int cx, int cz);
	protected abstract void forget(int cx, int cz);
	protected abstract void clearData();
	protected void afterTick(Minecraft mc) { }

	static long key(int x, int z) { return ((long) x & 0xFFFFFFFFL) | (((long) z & 0xFFFFFFFFL) << 32); }
	static int kx(long k) { return (int) k; }
	static int kz(long k) { return (int) (k >> 32); }

	@Override public void onChunkLoad(int cx, int cz) { loaded.add(key(cx, cz)); }
	@Override public void onChunkUnload(int cx, int cz) { if (!remember.on()) forget(cx, cz); }
	@Override public void onWorldChange() { clearData(); pending.clear(); pendingSet.clear(); loaded.clear(); }
	@Override protected void onEnable() { if (Minecraft.getInstance().level != null) rescanAll(); }

	protected void rescanAll() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null || mc.player == null) return;
		int pcx = mc.player.getBlockX() >> 4, pcz = mc.player.getBlockZ() >> 4, r = scanRadius.i();
		for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++)
			if (mc.level.hasChunk(pcx + dx, pcz + dz)) enqueue(key(pcx + dx, pcz + dz));
	}

	private void enqueue(long k) { if (pendingSet.add(k)) pending.add(k); }

	@Override public final void onTick(Minecraft mc) {
		tick++;
		int pcx = mc.player.getBlockX() >> 4, pcz = mc.player.getBlockZ() >> 4, r = scanRadius.i();
		Long k;
		while ((k = loaded.poll()) != null) if (Math.abs(kx(k) - pcx) <= r && Math.abs(kz(k) - pcz) <= r) enqueue(k);
		if (tick % 100 == 0) rescanAllMissing(mc, pcx, pcz, r);
		if (rescanSec.i() > 0 && tick % (rescanSec.i() * 20) == 0) rescanAll();
		long start = System.nanoTime(), limit = (long) (budgetMs.d() * 1_000_000.0);
		while (!pending.isEmpty() && System.nanoTime() - start < limit) {
			long c = pending.poll(); pendingSet.remove(c);
			int cx = kx(c), cz = kz(c);
			if (!mc.level.hasChunk(cx, cz)) continue;
			scan(mc, mc.level.getChunk(cx, cz), cx, cz);
		}
		afterTick(mc);
	}

	/** chunks that loaded while the module was off, or whose event was missed */
	protected boolean known(int cx, int cz) { return true; }
	private void rescanAllMissing(Minecraft mc, int pcx, int pcz, int r) {
		for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
			int cx = pcx + dx, cz = pcz + dz;
			if (!known(cx, cz) && mc.level.hasChunk(cx, cz)) enqueue(key(cx, cz));
		}
	}
}
