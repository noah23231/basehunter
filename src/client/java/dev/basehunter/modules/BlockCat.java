package dev.basehunter.modules;

import java.util.Set;

import dev.basehunter.core.Module;
import dev.basehunter.core.Setting;

/** Block categories used by the base finder, with name-based classification (survives class/tag renames). */
public enum BlockCat {
	STORAGE("Storage containers", 4.0, 24, true, "Orange"),
	BEDS("Beds", 3.0, 8, true, "Pink"),
	WORKSTATIONS("Workstations", 2.0, 16, true, "Yellow"),
	REDSTONE("Redstone / automation", 2.5, 24, true, "Red"),
	PORTAL("Nether portal blocks", 10.0, 4, true, "Purple"),
	VALUABLE("Beacon / valuable blocks", 3.0, 12, true, "Cyan"),
	GLASS("Glass & panes", 1.5, 40, false, "Cyan"),
	WOOL("Wool & carpet", 1.0, 40, false, "White"),
	CONCRETE("Concrete & glazed terracotta", 2.0, 40, false, "Lime"),
	TERRACOTTA("Colored terracotta", 0.8, 40, false, "Blue"),
	BUILDING("Crafted building blocks", 1.0, 80, false, "Gray"),
	STONE_BRICKS("Stone bricks (stronghold-prone)", 0.3, 80, false, "Gray"),
	STAIRS_SLABS("Stairs / slabs / walls", 0.4, 80, false, "Gray"),
	STRIPPED("Stripped logs / wood", 1.2, 40, false, "Orange"),
	PLANKS("Planks & wooden parts", 0.4, 80, false, "Yellow"),
	DOORS("Doors & trapdoors", 1.5, 16, false, "Yellow"),
	LIGHTS("Torches, lanterns, lights", 0.6, 40, false, "Yellow"),
	SIGNS("Signs & banners", 1.5, 16, false, "White"),
	RAILS("Rails", 0.4, 40, false, "Gray"),
	FARMING("Farmland / composters / hives", 0.8, 60, false, "Green"),
	OBSIDIAN("Obsidian", 0.6, 40, false, "Purple");

	public final String label;
	public final double defWeight;
	public final int defCap;
	/** record block positions of this category for the block-highlight renderer */
	public final boolean marks;
	public final String defColor;

	BlockCat(String label, double w, int cap, boolean marks, String color) {
		this.label = label; this.defWeight = w; this.defCap = cap; this.marks = marks; this.defColor = color;
	}

	/** Special flags that are not scored but used to down-rank natural structures. */
	public enum Flag { VILLAGE, ANCIENT_CITY, MINESHAFT_WEB, MINESHAFT_RAIL }

	public record Info(BlockCat cat, Flag flag, boolean natNether, boolean natEnd) { }

	public static final Info NONE = new Info(null, null, false, false);

	private static final Set<String> STORAGE_SET = Set.of("chest", "trapped_chest", "barrel", "ender_chest");
	private static final Set<String> WORK = Set.of("crafting_table", "furnace", "blast_furnace", "smoker", "anvil", "chipped_anvil", "damaged_anvil",
			"smithing_table", "grindstone", "stonecutter", "loom", "cartography_table", "fletching_table", "enchanting_table", "brewing_stand");
	private static final Set<String> REDS = Set.of("hopper", "dropper", "dispenser", "observer", "piston", "sticky_piston", "repeater", "comparator",
			"redstone_lamp", "daylight_detector", "lever", "target", "tnt", "slime_block", "note_block", "jukebox", "crafter");
	private static final Set<String> VAL = Set.of("beacon", "conduit", "diamond_block", "emerald_block", "netherite_block", "lodestone", "respawn_anchor");
	private static final Set<String> BUILD = Set.of("bricks", "quartz_block", "quartz_bricks", "quartz_pillar", "chiseled_quartz_block", "smooth_quartz",
			"smooth_stone", "smooth_sandstone", "smooth_red_sandstone", "cut_sandstone", "cut_red_sandstone", "chiseled_sandstone", "polished_andesite",
			"polished_granite", "polished_diorite", "prismarine_bricks", "dark_prismarine", "mud_bricks", "packed_mud", "terracotta_bricks");
	private static final Set<String> NETHER_NAT = Set.of("nether_bricks", "red_nether_bricks", "polished_blackstone", "polished_blackstone_bricks",
			"blackstone", "chiseled_polished_blackstone", "glowstone", "shroomlight", "obsidian", "crying_obsidian", "chiseled_nether_bricks",
			"cracked_nether_bricks", "gilded_blackstone", "soul_lantern", "chain", "basalt", "smooth_basalt");
	private static final Set<String> END_NAT = Set.of("purpur_block", "purpur_pillar", "end_stone_bricks", "end_rod", "obsidian", "purpur_stairs", "purpur_slab");
	private static final Set<String> LIGHT = Set.of("torch", "wall_torch", "soul_torch", "soul_wall_torch", "redstone_torch", "redstone_wall_torch", "lantern",
			"soul_lantern", "sea_lantern", "glowstone", "jack_o_lantern", "campfire", "soul_campfire", "end_rod", "shroomlight");
	private static final Set<String> FARM = Set.of("farmland", "composter", "beehive", "hay_block", "scaffolding", "honey_block", "honeycomb_block");
	private static final Set<String> BAD_COLORS = Set.of("white", "orange", "yellow", "red", "brown", "light_gray");

	public static Info classify(String p) {
		BlockCat c = null; Flag f = null;
		if (STORAGE_SET.contains(p) || p.endsWith("shulker_box")) c = STORAGE;
		else if (p.endsWith("_bed")) c = BEDS;
		else if (WORK.contains(p)) c = WORKSTATIONS;
		else if (REDS.contains(p)) c = REDSTONE;
		else if (p.equals("nether_portal")) c = PORTAL;
		else if (VAL.contains(p)) c = VALUABLE;
		else if (p.endsWith("glass") || p.endsWith("glass_pane")) c = GLASS;
		else if (p.endsWith("_wool") || (p.endsWith("_carpet") && !p.contains("moss"))) c = WOOL;
		else if (p.endsWith("_concrete") || p.endsWith("_concrete_powder") || p.endsWith("glazed_terracotta")) c = CONCRETE;
		else if (p.endsWith("_terracotta") && !BAD_COLORS.contains(p.substring(0, p.length() - "_terracotta".length()))) c = TERRACOTTA;
		else if (BUILD.contains(p) || NETHER_NAT.contains(p) && p.contains("bricks") || END_NAT.contains(p) && !p.equals("end_rod") && !p.equals("obsidian")) c = BUILDING;
		else if (p.contains("stone_bricks")) c = STONE_BRICKS;
		else if (p.endsWith("_stairs") || p.endsWith("_slab") || p.endsWith("_wall")) c = STAIRS_SLABS;
		else if (p.startsWith("stripped_")) c = STRIPPED;
		else if (p.endsWith("_planks") || p.endsWith("_fence") || p.endsWith("_fence_gate")) c = PLANKS;
		else if (p.endsWith("_door") || p.endsWith("_trapdoor")) c = DOORS;
		else if (LIGHT.contains(p) || p.endsWith("candle") || p.endsWith("_froglight")) c = LIGHTS;
		else if (p.endsWith("_sign") || p.endsWith("_banner")) c = SIGNS;
		else if (p.equals("rail") || p.equals("powered_rail") || p.equals("detector_rail") || p.equals("activator_rail")) c = RAILS;
		else if (FARM.contains(p)) c = FARMING;
		else if (p.equals("obsidian") || p.equals("crying_obsidian")) c = OBSIDIAN;

		if (p.equals("bell")) f = Flag.VILLAGE;
		else if (p.equals("sculk_shrieker") || p.equals("sculk_sensor") || p.equals("sculk_catalyst") || p.equals("reinforced_deepslate")) f = Flag.ANCIENT_CITY;
		else if (p.equals("cobweb")) f = Flag.MINESHAFT_WEB;
		else if (p.equals("rail")) f = Flag.MINESHAFT_RAIL;

		if (c == null && f == null) return NONE;
		boolean nn = NETHER_NAT.contains(p) || p.contains("blackstone") || p.contains("nether_brick");
		boolean ne = END_NAT.contains(p) || p.contains("purpur") || p.contains("end_stone");
		return new Info(c, f, nn, ne);
	}

	// ----- settings for one category
	public static final class Cfg {
		public final BlockCat cat;
		public final Setting.Bool enabled;
		public final Setting.Num weight, cap;
		public final Setting.Bool highlight;
		public final Setting.Color color;

		Cfg(BlockCat c, Module host, java.util.function.Function<Setting<?>, Setting<?>> add) {
			cat = c;
			enabled = (Setting.Bool) add.apply(new Setting.Bool(c.label + " | count", "Count " + c.label.toLowerCase() + " toward the score", true));
			weight = (Setting.Num) add.apply(new Setting.Num(c.label + " | weight", "Score per block", c.defWeight, 0, 20, 0.1).showIf(enabled::on));
			cap = (Setting.Num) add.apply(new Setting.Num(c.label + " | cap", "Max blocks counted per chunk (stops one huge farm from dominating)", c.defCap, 1, 400, 1).showIf(enabled::on));
			highlight = (Setting.Bool) add.apply(new Setting.Bool(c.label + " | highlight", "Draw boxes on individual blocks of this type inside found bases", c.marks).showIf(enabled::on));
			color = (Setting.Color) add.apply(new Setting.Color(c.label + " | color", "Highlight color", c.defColor).showIf(enabled::on));
		}
	}
}
