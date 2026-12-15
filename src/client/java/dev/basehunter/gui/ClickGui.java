package dev.basehunter.gui;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.platform.InputConstants;

import dev.basehunter.core.Config;
import dev.basehunter.core.Module;
import dev.basehunter.core.ModuleManager;
import dev.basehunter.core.Setting;
import dev.basehunter.modules.ClientSettings;
import dev.basehunter.util.Gfx;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Panel-per-category GUI. Left click: toggle module / change setting (sliders drag).
 * Right click: expand a module's settings / step a setting backwards. Mouse wheel scrolls a panel.
 */
public final class ClickGui extends Screen {
	private static final int HEAD = 16, ROW = 14, SROW = 13;
	private static final Module.Category[] CATS = Module.Category.values();
	private static final Map<Module.Category, int[]> POS = new EnumMap<>(Module.Category.class); // x, y, scroll, contentH
	private static final Set<Module> OPEN = new HashSet<>();
	private static final int[] ACCENT = {0xFF3FA9F5, 0xFFE8574B, 0xFFE8B84B, 0xFF4CC38A};

	private static final Set<Setting.Color> COLOR_OPEN = new HashSet<>();
	private static final String[] CH_NAME = {"Red", "Green", "Blue"};
	private static final int[] CH_COL = {0xFFFF5555, 0xFF55FF55, 0xFF5599FF};

	/** ch >= 0 marks one of the three RGB slider rows of an expanded colour setting */
	private record Row(Module m, Setting<?> s, int x, int y, int w, int h, int ch) { }

	private Module.Category dragPanel;
	private double dragOffX, dragOffY;
	private Setting.Num dragNum;
	private int dragRowX, dragRowW;

	public ClickGui() { super(Component.literal("BaseHunter")); }

	@Override public boolean isPauseScreen() { return false; }

	private int pw() { return ClientSettings.I != null ? ClientSettings.I.panelW.i() : 170; }
	private float op() { return ClientSettings.I != null ? ClientSettings.I.guiOpacity.f() : 0.85f; }
	private int bg(int rgb) { return ((int) (op() * 255) << 24) | (rgb & 0xFFFFFF); }

	private int[] pos(Module.Category c) {
		return POS.computeIfAbsent(c, k -> new int[]{12 + k.ordinal() * (pw() + 10), 14, 0, 0});
	}

	private int bodyMax(int[] p) { return Math.max(60, height - p[1] - HEAD - 24); }

	private List<Row> rows(Module.Category c) {
		int[] p = pos(c);
		List<Row> out = new ArrayList<>();
		int y = p[1] + HEAD + 2 - p[2], w = pw();
		for (Module m : ModuleManager.in(c)) {
			out.add(new Row(m, null, p[0], y, w, ROW, -1)); y += ROW;
			if (OPEN.contains(m)) for (Setting<?> s : m.settings) {
				if (!s.visible.getAsBoolean()) continue;
				out.add(new Row(m, s, p[0], y, w, SROW, -1)); y += SROW;
				if (s instanceof Setting.Color col && COLOR_OPEN.contains(col))
					for (int k = 0; k < 3; k++) { out.add(new Row(m, s, p[0], y, w, SROW, k)); y += SROW; }
			}
		}
		p[3] = y + p[2] - (p[1] + HEAD + 2);
		return out;
	}

	// ------------------------------------------------------------------ draw
	@Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partial) {
		if (ClientSettings.I == null || ClientSettings.I.dim.on()) g.fill(0, 0, width, height, 0x70000000);
		String hover = null;
		int w = pw();
		for (Module.Category c : CATS) {
			int[] p = pos(c);
			List<Row> rows = rows(c);
			int bodyH = Math.min(p[3] + 4, bodyMax(p));
			int maxScroll = Math.max(0, p[3] + 4 - bodyH);
			p[2] = Math.max(0, Math.min(p[2], maxScroll));
			int accent = ACCENT[c.ordinal() % ACCENT.length];
			g.fill(p[0], p[1], p[0] + w, p[1] + HEAD + bodyH, bg(0x14141C));
			g.fill(p[0], p[1], p[0] + w, p[1] + HEAD, accent);
			Gfx.text(g, c.label, p[0] + 6, p[1] + 4, 0xFFFFFFFF);
			if (maxScroll > 0) Gfx.textRight(g, p[2] > 0 ? "scroll" : "scroll v", p[0] + w - 4, p[1] + 4, 0xAAFFFFFF);
			int top = p[1] + HEAD, bottom = top + bodyH;
			g.enableScissor(p[0], top, p[0] + w, bottom);
			for (Row r : rows) {
				if (r.y + r.h < top || r.y > bottom) continue;
				boolean over = Gfx.in(mx, my, r.x, r.y, r.w, r.h) && my >= top && my < bottom;
				if (r.s == null) drawModule(g, r, over, accent); else if (r.ch >= 0) drawChannel(g, r, over); else drawSetting(g, r, over, accent);
				if (over) hover = r.s == null ? r.m.desc : r.s.desc;
			}
			g.disableScissor();
		}
		if (hover != null) drawTooltip(g, hover);
		Gfx.text(g, "Right Shift / Esc: close   L-click: toggle / change / open RGB   R-click: expand / step back / preset   wheel: scroll   drag header: move", 8, height - 12, 0xAAFFFFFF);
	}

	private void drawModule(GuiGraphicsExtractor g, Row r, boolean over, int accent) {
		Module m = r.m;
		boolean on = !m.settingsOnly && m.enabled();
		g.fill(r.x, r.y, r.x + r.w, r.y + r.h, on ? (0xB0000000 | (accent & 0xFFFFFF)) : bg(over ? 0x2C2C3A : 0x20202C));
		Gfx.text(g, m.name, r.x + 6, r.y + 3, on ? 0xFFFFFFFF : 0xFFCCCCCC);
		Gfx.textRight(g, OPEN.contains(m) ? "-" : "+", r.x + r.w - 5, r.y + 3, 0xFFFFFFFF);
	}

	private void drawSetting(GuiGraphicsExtractor g, Row r, boolean over, int accent) {
		Setting<?> s = r.s;
		g.fill(r.x, r.y, r.x + r.w, r.y + r.h, bg(over ? 0x26263A : 0x181824));
		if (s instanceof Setting.Num n) g.fill(r.x, r.y + r.h - 2, r.x + (int) (r.w * n.fraction()), r.y + r.h, accent);
		if (s instanceof Setting.Bool b && b.on()) g.fill(r.x, r.y, r.x + 2, r.y + r.h, accent);
		String val = s.display();
		int valW = Gfx.width(val);
		if (s instanceof Setting.Color col) {
			g.fill(r.x + r.w - 8 - valW - 12, r.y + 3, r.x + r.w - 8 - valW - 3, r.y + 11, col.argb());
		}
		int valColor = (s instanceof Setting.Bool b2) ? (b2.on() ? 0xFF7CFF9B : 0xFFFF8A8A) : 0xFFFFE08A;
		Gfx.textRight(g, val, r.x + r.w - 5, r.y + 2, valColor);
		int nameMax = r.w - valW - 26;
		Gfx.text(g, fit(s.name, nameMax), r.x + 8, r.y + 2, 0xFFE0E0E0);
	}

	private void drawChannel(GuiGraphicsExtractor g, Row r, boolean over) {
		Setting.Num n = ((Setting.Color) r.s).ch[r.ch];
		g.fill(r.x, r.y, r.x + r.w, r.y + r.h, bg(over ? 0x26263A : 0x101018));
		g.fill(r.x + 8, r.y + r.h - 3, r.x + 8 + (int) ((r.w - 16) * n.fraction()), r.y + r.h - 1, CH_COL[r.ch]);
		Gfx.text(g, CH_NAME[r.ch], r.x + 10, r.y + 1, CH_COL[r.ch]);
		Gfx.textRight(g, n.display(), r.x + r.w - 8, r.y + 1, 0xFFFFFFFF);
	}

	/** keeps the part after " | " (weight/cap/color...) and shortens the front if needed */
	private static String fit(String name, int max) {
		if (Gfx.width(name) <= max) return name;
		int bar = name.indexOf(" | ");
		String head = bar >= 0 ? name.substring(0, bar) : name, tail = bar >= 0 ? name.substring(bar) : "";
		while (head.length() > 3 && Gfx.width(head + ".." + tail) > max) head = head.substring(0, head.length() - 1);
		return head + ".." + tail;
	}

	private void drawTooltip(GuiGraphicsExtractor g, String text) {
		int maxW = Math.min(width - 40, 360);
		List<String> lines = new ArrayList<>();
		StringBuilder cur = new StringBuilder();
		for (String word : text.split(" ")) {
			if (cur.length() > 0 && Gfx.width(cur + " " + word) > maxW) { lines.add(cur.toString()); cur.setLength(0); }
			if (cur.length() > 0) cur.append(' ');
			cur.append(word);
		}
		if (cur.length() > 0) lines.add(cur.toString());
		int h = lines.size() * 10 + 6, y = height - 20 - h;
		g.fill(6, y, 14 + maxW, y + h, 0xF0101018);
		for (int i = 0; i < lines.size(); i++) Gfx.text(g, lines.get(i), 10, y + 3 + i * 10, 0xFFFFFFFF);
	}

	// ----------------------------------------------------------------- input
	@Override public boolean mouseClicked(MouseButtonEvent ev, boolean dbl) {
		double mx = ev.x(), my = ev.y();
		int btn = ev.button();
		int w = pw();
		for (int i = CATS.length - 1; i >= 0; i--) {
			Module.Category c = CATS[i];
			int[] p = pos(c);
			if (Gfx.in(mx, my, p[0], p[1], w, HEAD) && btn == 0) {
				dragPanel = c; dragOffX = mx - p[0]; dragOffY = my - p[1];
				return true;
			}
			int top = p[1] + HEAD, bottom = top + Math.min(p[3] + 4, bodyMax(p));
			if (my < top || my >= bottom) continue;
			for (Row r : rows(c)) {
				if (!Gfx.in(mx, my, r.x, r.y, r.w, r.h)) continue;
				if (r.s == null) {
					if (r.m.settingsOnly || btn == 1) { if (!OPEN.remove(r.m)) OPEN.add(r.m); }
					else if (btn == 0) r.m.toggle();
				} else if (r.ch >= 0 && btn == 0) {
					dragNum = ((Setting.Color) r.s).ch[r.ch]; dragRowX = r.x + 8; dragRowW = r.w - 16;
					dragNum.setFraction((mx - dragRowX) / dragRowW);
				} else if (r.s instanceof Setting.Color col && btn == 0) {
					if (!COLOR_OPEN.remove(col)) COLOR_OPEN.add(col);
				} else if (r.s instanceof Setting.Num n && btn == 0) {
					dragNum = n; dragRowX = r.x; dragRowW = r.w;
					n.setFraction((mx - r.x) / r.w);
				} else if (btn == 0 || btn == 1) {
					r.s.click(btn == 0);
				}
				return true;
			}
		}
		return false;
	}

	@Override public boolean mouseDragged(MouseButtonEvent ev, double dx, double dy) {
		if (dragPanel != null) {
			int[] p = pos(dragPanel);
			p[0] = (int) Math.max(0, Math.min(width - 40, ev.x() - dragOffX));
			p[1] = (int) Math.max(0, Math.min(height - 40, ev.y() - dragOffY));
			return true;
		}
		if (dragNum != null) { dragNum.setFraction((ev.x() - dragRowX) / dragRowW); return true; }
		return false;
	}

	@Override public boolean mouseReleased(MouseButtonEvent ev) {
		boolean was = dragPanel != null || dragNum != null;
		dragPanel = null; dragNum = null;
		return was;
	}

	@Override public boolean mouseScrolled(double mx, double my, double sx, double sy) {
		int w = pw();
		for (Module.Category c : CATS) {
			int[] p = pos(c);
			int top = p[1] + HEAD, bottom = top + Math.min(p[3] + 4, bodyMax(p));
			if (Gfx.in(mx, my, p[0], top, w, bottom - top)) { p[2] -= (int) (sy * SROW * 2); if (p[2] < 0) p[2] = 0; return true; }
		}
		return false;
	}

	@Override public boolean keyPressed(KeyEvent ev) {
		if (ev.key() == InputConstants.KEY_RSHIFT || ev.key() == InputConstants.KEY_ESCAPE) { onClose(); return true; }
		return super.keyPressed(ev);
	}

	@Override public void onClose() {
		Config.save();
		Minecraft.getInstance().setScreen(null);
	}
}
