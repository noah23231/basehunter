package dev.basehunter.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import net.fabricmc.loader.api.FabricLoader;

public final class Config {
	private Config() { }

	public static Path dir() { return FabricLoader.getInstance().getConfigDir(); }
	private static Path file() { return dir().resolve("basehunter.properties"); }

	public static void load() {
		Path f = file();
		if (!Files.exists(f)) return;
		Properties p = new Properties();
		try (InputStream in = Files.newInputStream(f)) { p.load(in); } catch (IOException e) { Log.err("config load", e); return; }
		for (Module m : ModuleManager.ALL) {
			for (Setting<?> s : m.settings) {
				String v = p.getProperty(m.name + ".s." + s.name);
				if (v != null) { try { s.load(v); } catch (Throwable t) { Log.err("setting " + s.name, t); } }
			}
			if (!m.settingsOnly && Boolean.parseBoolean(p.getProperty(m.name + ".enabled", "false"))) m.setEnabled(true);
		}
	}

	public static void save() {
		Properties p = new Properties();
		for (Module m : ModuleManager.ALL) {
			if (!m.settingsOnly) p.setProperty(m.name + ".enabled", Boolean.toString(m.enabled()));
			for (Setting<?> s : m.settings) {
				if (s instanceof Setting.Action) continue;
				p.setProperty(m.name + ".s." + s.name, s.serialize());
			}
		}
		try (OutputStream out = Files.newOutputStream(file())) { p.store(out, "BaseHunter"); } catch (IOException e) { Log.err("config save", e); }
	}
}
