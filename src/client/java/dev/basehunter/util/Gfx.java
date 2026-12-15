package dev.basehunter.util;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** 2D helpers built only from GuiGraphicsExtractor calls seen in Fabric API 26.3 sources (fill, centeredText, scissor). */
public final class Gfx {
	private Gfx() { }

	public static int width(String s) { return Minecraft.getInstance().font.width(s); }

	/** left-aligned text, implemented with centeredText so only verified API is used */
	public static void text(GuiGraphicsExtractor g, String s, int x, int y, int argb) {
		g.centeredText(Minecraft.getInstance().font, s, x + width(s) / 2, y, argb);
	}

	public static void textRight(GuiGraphicsExtractor g, String s, int xRight, int y, int argb) {
		g.centeredText(Minecraft.getInstance().font, s, xRight - width(s) / 2, y, argb);
	}

	public static boolean in(double mx, double my, int x, int y, int w, int h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}
}
