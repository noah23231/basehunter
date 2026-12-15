package dev.basehunter.modules;

import java.util.List;
import java.util.Locale;

import dev.basehunter.core.Module;
import dev.basehunter.core.Setting;
import dev.basehunter.util.Gfx;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** 2D list of the best bases with distance and compass direction. Works with either render backend. */
public final class BaseHud extends Module {
	private static final String[] DIRS = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};

	private final Setting.Num lines = add(new Setting.Num("Lines", "How many bases to list.", 5, 1, 15, 1));
	private final Setting.Num x = add(new Setting.Num("X offset", "Pixels from the left edge.", 6, 0, 800, 1));
	private final Setting.Num y = add(new Setting.Num("Y offset", "Pixels from the top edge.", 40, 0, 600, 1));
	private final Setting.Bool score = add(new Setting.Bool("Show score", "Include the score.", true));
	private final Setting.Bool dist = add(new Setting.Bool("Show distance", "Include the distance.", true));
	private final Setting.Bool dir = add(new Setting.Bool("Show direction", "Include the compass direction.", true));
	private final Setting.Bool coords = add(new Setting.Bool("Show coordinates", "Include x y z.", true));
	private final Setting.Bool contents = add(new Setting.Bool("Show contents", "Include storage/bed counts.", false));
	private final Setting.Bool status = add(new Setting.Bool("Show scan status", "Show chunks scanned / queued.", true));
	private final Setting.Bool bg = add(new Setting.Bool("Background", "Dark box behind the text.", true));
	private final Setting.Color color = add(new Setting.Color("Text color", "Color of the list.", "White"));

	public BaseHud() { super("Base HUD", "On-screen list of found bases (needs Base Finder on).", Category.VISUAL); }

	public void draw(GuiGraphicsExtractor g, DeltaTracker dt) {
		if (!enabled()) return;
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.level == null || mc.options.hideGui) return;
		BaseFinder bf = BaseFinder.INSTANCE;
		if (bf == null) return;
		List<BaseFinder.Base> list = bf.bases();
		int n = Math.min(lines.i(), list.size());
		int rows = n + (status.on() ? 1 : 0) + 1;
		int px = x.i(), py = y.i(), lh = 10;
		int w = 150;
		String[] txt = new String[n];
		for (int i = 0; i < n; i++) {
			BaseFinder.Base b = list.get(i);
			StringBuilder sb = new StringBuilder("#" + b.id);
			if (score.on()) sb.append(" ").append(Math.round(b.score));
			double dx = b.cx - mc.player.getX(), dz = b.cz - mc.player.getZ();
			if (dist.on()) sb.append(" ").append(Math.round(Math.hypot(dx, dz))).append("m");
			if (dir.on()) {
				double bearing = Math.toDegrees(Math.atan2(dx, -dz));
				sb.append(" ").append(DIRS[(int) Math.floorMod(Math.round(bearing / 45.0), 8L)]);
			}
			if (coords.on()) sb.append(String.format(Locale.ROOT, " [%d %d %d]", (int) b.cx, (int) b.cy, (int) b.cz));
			if (contents.on() && !b.top.isEmpty()) sb.append(" ").append(b.top);
			txt[i] = sb.toString();
			w = Math.max(w, Gfx.width(txt[i]) + 8);
		}
		if (bg.on()) g.fill(px - 3, py - 3, px + w, py + rows * lh + 1, 0x90000000);
		Gfx.text(g, "Bases (" + list.size() + ")", px, py, 0xFFFFFFFF);
		int col = color.argb();
		for (int i = 0; i < n; i++) Gfx.text(g, txt[i], px, py + (i + 1) * lh, col);
		if (status.on()) Gfx.text(g, bf.scanStatus(), px, py + (n + 1) * lh, 0xFF9A9A9A);
	}
}
