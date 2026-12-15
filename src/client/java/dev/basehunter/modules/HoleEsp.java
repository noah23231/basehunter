package dev.basehunter.modules;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import dev.basehunter.core.Module;
import dev.basehunter.core.Setting;
import dev.basehunter.util.Draw;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Finds 1x1 pits enclosed on four sides with a solid floor, coloured by what the walls are made of. */
public final class HoleEsp extends Module {
	private record Hole(BlockPos pos, int kind, int depth) { }

	private final Setting.Num range = add(new Setting.Num("Horizontal range", "Search radius around you.", 12, 3, 32, 1));
	private final Setting.Num vrange = add(new Setting.Num("Vertical range", "Search height above/below you.", 6, 1, 24, 1));
	private final Setting.Num minDepth = add(new Setting.Num("Min depth", "Air cells of shaft above the floor (2 = fits a standing player).", 2, 1, 10, 1));
	private final Setting.Num interval = add(new Setting.Num("Update every (ticks)", "Scan frequency.", 10, 2, 60, 1));
	private final Setting.Bool showSafe = add(new Setting.Bool("Show bedrock holes", "All five surrounding blocks are bedrock.", true));
	private final Setting.Color safeC = add(new Setting.Color("Bedrock color", "Colour of bedrock holes.", "Green").showIf(showSafe::on));
	private final Setting.Bool showMixed = add(new Setting.Bool("Show obsidian holes", "Walls are obsidian/bedrock mixes.", true));
	private final Setting.Color mixedC = add(new Setting.Color("Obsidian color", "Colour of obsidian/bedrock holes.", "Yellow").showIf(showMixed::on));
	private final Setting.Bool showOther = add(new Setting.Bool("Show other holes", "Any other enclosed 1x1 pit.", false));
	private final Setting.Color otherC = add(new Setting.Color("Other color", "Colour of other holes.", "Red").showIf(showOther::on));
	private final Setting.Num plateH = add(new Setting.Num("Plate height", "Height of the marker box above the floor.", 0.1, 0.02, 1.0, 0.02));
	private final Setting.Choice style = add(new Setting.Choice("Style", "Outline, filled or both.", "Both", "Outline", "Filled", "Both"));
	private final Setting.Num lineW = add(new Setting.Num("Line width", "Outline thickness.", 2, 1, 8, 0.5));
	private final Setting.Num fillA = add(new Setting.Num("Fill opacity", "Alpha of filled boxes.", 0.35, 0.02, 0.8, 0.02));
	private final Setting.Bool through = add(new Setting.Bool("Through walls", "Draw on top of terrain (Gizmos backend only).", false));
	private final Setting.Num maxDraw = add(new Setting.Num("Max holes drawn", "Nearest N holes.", 100, 5, 1000, 5));

	private final List<Hole> holes = new ArrayList<>();
	private int tick;

	public HoleEsp() { super("Hole ESP", "Marks enclosed 1x1 holes (bedrock / obsidian / other).", Category.ESP); }

	@Override public void onWorldChange() { holes.clear(); }

	private static boolean solid(BlockState s) { return !s.isAir() && s.getFluidState().isEmpty(); }
	/** 0 = bedrock, 1 = obsidian-class, 2 = other */
	private static int rank(BlockState s) {
		String p = BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath();
		if (p.equals("bedrock")) return 0;
		if (p.equals("obsidian") || p.equals("crying_obsidian") || p.equals("respawn_anchor") || p.equals("ender_chest") || p.equals("netherite_block")) return 1;
		return 2;
	}

	@Override public void onTick(Minecraft mc) {
		if (tick++ % interval.i() != 0) return;
		holes.clear();
		ClientLevel l = mc.level;
		BlockPos c = mc.player.blockPosition();
		int r = range.i(), vr = vrange.i();
		BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
		for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) for (int dy = -vr; dy <= vr; dy++) {
			int x = c.getX() + dx, y = c.getY() + dy, z = c.getZ() + dz;
			if (!l.getBlockState(m.set(x, y, z)).isAir()) continue;
			BlockState below = l.getBlockState(m.set(x, y - 1, z));
			if (!solid(below)) continue;
			BlockState n = l.getBlockState(m.set(x + 1, y, z)), s = l.getBlockState(m.set(x - 1, y, z)), e = l.getBlockState(m.set(x, y, z + 1)), w = l.getBlockState(m.set(x, y, z - 1));
			if (!solid(n) || !solid(s) || !solid(e) || !solid(w)) continue;
			int depth = 1;
			while (depth < minDepth.i() + 1 && depth <= 8 && l.getBlockState(m.set(x, y + depth, z)).isAir()) depth++;
			if (depth < minDepth.i()) continue;
			int worst = Math.max(Math.max(rank(below), rank(n)), Math.max(Math.max(rank(s), rank(e)), rank(w)));
			if ((worst == 0 && !showSafe.on()) || (worst == 1 && !showMixed.on()) || (worst == 2 && !showOther.on())) continue;
			holes.add(new Hole(new BlockPos(x, y, z), worst, depth));
		}
		holes.sort((a, b) -> Double.compare(a.pos.distSqr(c), b.pos.distSqr(c)));
		if (holes.size() > maxDraw.i()) holes.subList(maxDraw.i(), holes.size()).clear();
	}

	@Override public void onRender(Minecraft mc, LevelRenderContext ctx) {
		Draw.Style st = Draw.Style.valueOf(style.get().toUpperCase(Locale.ROOT));
		boolean tw = through.on();
		for (Hole h : holes) {
			Setting.Color c = h.kind == 0 ? safeC : h.kind == 1 ? mixedC : otherC;
			BlockPos p = h.pos;
			Draw.box(new AABB(p.getX(), p.getY(), p.getZ(), p.getX() + 1, p.getY() + plateH.d(), p.getZ() + 1), c.argb(), c.argb(fillA.f()), st, lineW.f(), tw);
		}
	}
}
