package dev.basehunter.modules;

import dev.basehunter.core.Config;
import dev.basehunter.core.Module;
import dev.basehunter.core.ModuleManager;
import dev.basehunter.core.Setting;
import dev.basehunter.util.Friends;

public final class ClientSettings extends Module {
	public static ClientSettings I;
	private final Setting.Choice backend = add(new Setting.Choice("Render backend",
			"Gizmos = through-walls, lines and text (uses Gizmos API calls that are NOT verified on 26.3). Geometry = filled/outline boxes only, depth-tested, built from calls copied from Fabric API's 26.3 tests. Switch to Geometry if Gizmos draws nothing.",
			"Gizmos", "Gizmos", "Geometry"));
	public final Setting.Num guiOpacity = add(new Setting.Num("GUI panel opacity", "Opacity of the GUI panels.", 0.85, 0.3, 1.0, 0.05));
	public final Setting.Bool dim = add(new Setting.Bool("GUI dim background", "Darken the game behind the GUI.", true));
	public final Setting.Num panelW = add(new Setting.Num("GUI panel width", "Width of each GUI panel in pixels.", 170, 130, 260, 5));

	public ClientSettings() {
		super("Settings", "Render backend, GUI options, config and friend-list actions.", Category.VISUAL);
		I = this;
		settingsOnly = true;
		add(new Setting.Action("Reload friends list", "Re-read config/basehunter-friends.txt.", Friends::reload));
		add(new Setting.Action("Save config now", "Write all settings to config/basehunter.properties.", Config::save));
		add(new Setting.Action("Reset ALL settings", "Restore every setting to its default and switch all modules off.", () -> {
			for (Module m : ModuleManager.ALL) { for (Setting<?> s : m.settings) s.reset(); if (!m.settingsOnly) m.setEnabled(false); }
		}));
	}

	public static boolean useGizmos() { return I == null || I.backend.is("Gizmos"); }
}
