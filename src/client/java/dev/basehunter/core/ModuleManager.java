package dev.basehunter.core;

import java.util.ArrayList;
import java.util.List;

import dev.basehunter.modules.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;

public final class ModuleManager {
	public static final List<Module> ALL = new ArrayList<>();
	private static ClientLevel lastLevel;

	private ModuleManager() { }

	public static void init() {
		ALL.add(new BaseFinder());
		ALL.add(BaseFinder.INSTANCE.weights());
		ALL.add(new StashFinder());
		ALL.add(new SusChunkFinder());
		ALL.add(new TunnelFinder());
		ALL.add(new SpawnerFinder());
		ALL.add(new StorageEsp());
		ALL.add(new ChestEsp());
		ALL.add(new BlockEsp());
		ALL.add(new PlayerEsp());
		ALL.add(new Tracers());
		ALL.add(new HoleEsp());
		ALL.add(new JumpCircles());
		ALL.add(new MaceAssist());
		ALL.add(new SpearAssist());
		ALL.add(new BaseHud());
		ALL.add(new ClientSettings());
	}

	public static List<Module> in(Module.Category c) {
		List<Module> r = new ArrayList<>();
		for (Module m : ALL) if (m.category == c) r.add(m);
		return r;
	}

	public static void chunkLoad(int cx, int cz) { for (Module m : ALL) if (m.enabled()) m.onChunkLoad(cx, cz); }
	public static void chunkUnload(int cx, int cz) { for (Module m : ALL) if (m.enabled()) m.onChunkUnload(cx, cz); }

	public static void tick(Minecraft mc) {
		ClientLevel lvl = mc.level;
		if (lvl != lastLevel) {
			lastLevel = lvl;
			for (Module m : ALL) { try { m.onWorldChange(); } catch (Throwable t) { Log.err(m.name + " worldChange", t); } }
		}
		if (lvl == null || mc.player == null) return;
		for (Module m : ALL) {
			if (!m.enabled()) continue;
			try { m.onTick(mc); } catch (Throwable t) { Log.err(m.name + " tick", t); }
		}
	}

	public static void render(Minecraft mc, net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext ctx) {
		if (mc.level == null || mc.player == null) return;
		for (Module m : ALL) {
			if (!m.enabled()) continue;
			try { m.onRender(mc, ctx); } catch (Throwable t) { Log.err(m.name + " render", t); }
		}
	}
}
