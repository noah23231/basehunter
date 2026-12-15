package dev.basehunter.core;

import java.util.List;

/** One configurable value. Rendered and edited by the ClickGui, persisted by Config. */
public abstract class Setting<T> {
	public final String name;
	public final String desc;
	protected T value;
	public final T def;
	/** Optional visibility gate so sub-settings can hide when their parent is off. */
	public java.util.function.BooleanSupplier visible = () -> true;

	protected Setting(String name, String desc, T def) {
		this.name = name; this.desc = desc; this.def = def; this.value = def;
	}

	public T get() { return value; }
	public abstract String display();
	/** left click = forward, right click = backward */
	public abstract void click(boolean forward);
	public abstract String serialize();
	public abstract void load(String s);
	public void reset() { value = def; }
	@SuppressWarnings("unchecked")
	public <S extends Setting<T>> S showIf(java.util.function.BooleanSupplier s) { this.visible = s; return (S) this; }

	// ---------------------------------------------------------------- Bool
	public static final class Bool extends Setting<Boolean> {
		public Bool(String n, String d, boolean def) { super(n, d, def); }
		public boolean on() { return value; }
		@Override public String display() { return value ? "ON" : "OFF"; }
		@Override public void click(boolean f) { value = !value; }
		@Override public String serialize() { return Boolean.toString(value); }
		@Override public void load(String s) { value = Boolean.parseBoolean(s); }
	}

	// ----------------------------------------------------------------- Num
	public static final class Num extends Setting<Double> {
		public final double min, max, step;
		public final boolean integer;
		public Num(String n, String d, double def, double min, double max, double step) {
			super(n, d, def); this.min = min; this.max = max; this.step = step;
			this.integer = step >= 1.0 && step == Math.rint(step);
		}
		public double d() { return value; }
		public int i() { return (int) Math.round(value); }
		public float f() { return value.floatValue(); }
		public void set(double v) {
			v = Math.max(min, Math.min(max, v));
			v = Math.round(v / step) * step;
			value = Math.max(min, Math.min(max, v));
		}
		public void setFraction(double frac) { set(min + (max - min) * Math.max(0, Math.min(1, frac))); }
		public double fraction() { return (value - min) / (max - min); }
		@Override public String display() {
			return integer ? Long.toString(Math.round(value)) : String.format(java.util.Locale.ROOT, "%.2f", value);
		}
		@Override public void click(boolean f) { set(value + (f ? step : -step)); }
		@Override public String serialize() { return Double.toString(value); }
		@Override public void load(String s) { try { set(Double.parseDouble(s)); } catch (NumberFormatException ignored) { } }
	}

	// -------------------------------------------------------------- Choice
	public static class Choice extends Setting<String> {
		public final List<String> options;
		public Choice(String n, String d, String def, String... opts) {
			super(n, d, def); this.options = List.of(opts);
		}
		public boolean is(String s) { return value.equals(s); }
		@Override public String display() { return value; }
		@Override public void click(boolean f) {
			int i = options.indexOf(value);
			i = Math.floorMod(i + (f ? 1 : -1), options.size());
			value = options.get(i);
		}
		@Override public String serialize() { return value; }
		@Override public void load(String s) { if (options.contains(s)) value = s; }
	}

	// --------------------------------------------------------------- Color
	/** Free RGB colour (three 0-255 sliders in the GUI) plus a preset cycler. Stored as RRGGBB hex. */
	public static final class Color extends Setting<Integer> {
		public static final String[] NAMES = {"Red", "Orange", "Yellow", "Lime", "Green", "Cyan", "Blue", "Purple", "Magenta", "Pink", "White", "Gray"};
		public static final int[] RGB = {0xFF3B3B, 0xFF9A1F, 0xFFE81F, 0x9CFF2E, 0x22D45A, 0x25E3E3, 0x3B7BFF, 0x9B5CFF, 0xE03BFF, 0xFF7FC0, 0xFFFFFF, 0x9A9A9A};
		public final Num[] ch = new Num[3];
		private int preset = -1;

		public Color(String n, String d, String presetName) { this(n, d, presetRgb(presetName)); }
		public Color(String n, String d, int rgb) {
			super(n, d, rgb & 0xFFFFFF);
			String[] c = {"Red", "Green", "Blue"};
			for (int i = 0; i < 3; i++) ch[i] = new Num(n + " " + c[i], d, (rgb >> (16 - 8 * i)) & 0xFF, 0, 255, 1);
		}
		private static int presetRgb(String name) {
			for (int i = 0; i < NAMES.length; i++) if (NAMES[i].equalsIgnoreCase(name)) return RGB[i];
			return 0xFFFFFF;
		}
		public int rgb() { return (ch[0].i() << 16) | (ch[1].i() << 8) | ch[2].i(); }
		@Override public Integer get() { return rgb(); }
		public void set(int rgb) { for (int i = 0; i < 3; i++) ch[i].set((rgb >> (16 - 8 * i)) & 0xFF); }
		public int argb() { return 0xFF000000 | rgb(); }
		public int argb(float alpha) { return ((int) (Math.max(0, Math.min(1, alpha)) * 255) << 24) | rgb(); }
		/** same colour with a different alpha; rainbow helper for animated colours */
		public static int rainbow(double speed) {
			float h = (float) ((System.currentTimeMillis() * speed / 3600.0) % 1.0);
			return java.awt.Color.HSBtoRGB(h, 0.85f, 1.0f) & 0xFFFFFF;
		}
		@Override public String display() { return String.format("#%06X", rgb()); }
		/** left click in the GUI expands the RGB sliders (handled there); right click cycles the presets */
		@Override public void click(boolean forward) {
			preset = Math.floorMod(preset + (forward ? 1 : -1), RGB.length);
			set(RGB[preset]);
		}
		@Override public void reset() { set(def); }
		@Override public String serialize() { return String.format("%06X", rgb()); }
		@Override public void load(String s) { try { set(Integer.parseInt(s.trim(), 16)); } catch (NumberFormatException ignored) { } }
	}

	// -------------------------------------------------------------- Action
	/** A button. Not persisted. */
	public static final class Action extends Setting<Boolean> {
		private final Runnable r;
		public Action(String n, String d, Runnable r) { super(n, d, false); this.r = r; }
		@Override public String display() { return "[ run ]"; }
		@Override public void click(boolean f) { if (f) r.run(); }
		@Override public String serialize() { return ""; }
		@Override public void load(String s) { }
	}
}
