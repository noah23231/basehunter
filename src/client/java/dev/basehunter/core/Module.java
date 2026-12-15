package dev.basehunter.core;

import java.util.ArrayList;
import java.util.List;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;

public abstract class Module {
	public enum Category { BASE_FINDING("Base Finding"), COMBAT("Combat"), ESP("ESP"), VISUAL("Visual"); public final String label; Category(String l) { label = l; } }

	public final String name;
	public final String desc;
	public final Category category;
	private boolean enabled;
	public final List<Setting<?>> settings = new ArrayList<>();
	/** true = page of settings only (no on/off switch), e.g. scoring weights. */
	public boolean settingsOnly = false;

	protected Module(String name, String desc, Category category) {
		this.name = name; this.desc = desc; this.category = category;
	}

	protected <S extends Setting<?>> S add(S s) { settings.add(s); return s; }

	public boolean enabled() { return enabled; }
	public void setEnabled(boolean e) {
		if (e == enabled) return;
		enabled = e;
		try { if (e) onEnable(); else onDisable(); } catch (Throwable t) { Log.err(name + " toggle", t); }
	}
	public void toggle() { setEnabled(!enabled); }

	/** Called every client tick while enabled and a level + player exist. */
	public void onTick(Minecraft mc) { }
	/** Called while rendering the level, while enabled. */
	public void onRender(Minecraft mc, LevelRenderContext ctx) { }
	/** Called once on world change/disconnect regardless of enabled. */
	public void onWorldChange() { }
	/** chunk events, delivered only while enabled */
	public void onChunkLoad(int cx, int cz) { }
	public void onChunkUnload(int cx, int cz) { }
	protected void onEnable() { }
	protected void onDisable() { }
}
