package dev.basehunter.modules;

import java.util.*;

import dev.basehunter.core.Setting;
import dev.basehunter.util.Draw;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class SpawnerFinder extends ChunkScanModule {
	private final Map<Long, List<BlockPos>> found = new HashMap<>();
	private final Set<BlockPos> notified = new HashSet<>();

	private final Setting.Bool trial = add(new Setting.Bool("Include trial spawners", "Also mark trial spawners (trial chambers).", true));
	private final Setting.Num range = add(new Setting.Num("Draw range (blocks)", "Only draw spawners closer than this. 0 = unlimited.", 0, 0, 2000, 32));
	private final Setting.Color color = add(new Setting.Color("Spawner color", "Colour of spawners.", "Green"));
	private final Setting.Color trialColor = add(new Setting.Color("Trial spawner color", "Colour of trial spawners.", "Cyan").showIf(trial::on));
	private final Setting.Choice style = add(new Setting.Choice("Style", "Outline, filled or both.", "Both", "Outline", "Filled", "Both"));
	private final Setting.Num lineW = add(new Setting.Num("Line width", "Outline thickness.", 2, 1, 8, 0.5));
	private final Setting.Num fillA = add(new Setting.Num("Fill opacity", "Alpha of filled boxes.", 0.3, 0.02, 0.8, 0.02));
	private final Setting.Bool through = add(new Setting.Bool("Through walls", "Draw on top of terrain (Gizmos backend only).", true));
	private final Setting.Bool labels = add(new Setting.Bool("Labels", "Distance + coordinates (Gizmos backend only).", true));
	private final Setting.Bool tracers = add(new Setting.Bool("Tracers", "Lines to spawners (Gizmos backend only).", false));
	private final Setting.Num tracerMax = add(new Setting.Num("Tracer count", "Tracers to the nearest N.", 3, 1, 30, 1).showIf(tracers::on));
	private final Setting.Bool notify = add(new Setting.Bool("Chat notify", "Message when a new spawner is found.", true));

	public SpawnerFinder() { super("Spawner Finder", "Finds and remembers mob spawners in loaded chunks.", Category.BASE_FINDING); }

	@Override protected boolean known(int cx, int cz) { return found.containsKey(key(cx, cz)); }
	@Override protected void forget(int cx, int cz) { found.remove(key(cx, cz)); }
	@Override protected void clearData() { found.clear(); notified.clear(); }

	@Override protected void scan(Minecraft mc, LevelChunk chunk, int cx, int cz) {
		List<BlockPos> out = new ArrayList<>();
		for (BlockEntity be : chunk.getBlockEntities().values()) {
			String p = BuiltInRegistries.BLOCK.getKey(be.getBlockState().getBlock()).getPath();
			if (p.equals("spawner") || (trial.on() && p.equals("trial_spawner"))) out.add(be.getBlockPos().immutable());
		}
		found.put(key(cx, cz), out);
		if (notify.on()) for (BlockPos bp : out) if (notified.add(bp))
			mc.player.displayClientMessage(Component.literal("[BaseHunter] spawner at " + bp.getX() + " " + bp.getY() + " " + bp.getZ()), false);
	}

	@Override public void onRender(Minecraft mc, LevelRenderContext ctx) {
		Draw.Style st = Draw.Style.valueOf(style.get().toUpperCase(Locale.ROOT));
		boolean gz = Draw.supportsLinesAndText(), tw = through.on();
		Vec3 eye = mc.player.getEyePosition();
		Vec3 from = eye.add(mc.player.getViewVector(1.0f).scale(0.7));
		List<BlockPos> all = new ArrayList<>();
		for (List<BlockPos> l : found.values()) all.addAll(l);
		all.sort(Comparator.comparingDouble(p -> p.distToCenterSqr(eye.x, eye.y, eye.z)));
		int t = 0;
		for (BlockPos p : all) {
			double d = Math.sqrt(p.distToCenterSqr(eye.x, eye.y, eye.z));
			if (range.i() > 0 && d > range.i()) continue;
			String id = BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(p).getBlock()).getPath();
			if (!id.equals("spawner") && !id.equals("trial_spawner")) continue;
			Setting.Color c = id.equals("trial_spawner") ? trialColor : color;
			Draw.box(new AABB(p.getX(), p.getY(), p.getZ(), p.getX() + 1, p.getY() + 1, p.getZ() + 1), c.argb(), c.argb(fillA.f()), st, lineW.f(), tw);
			Vec3 mid = new Vec3(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5);
			if (gz && labels.on()) Draw.text("Spawner " + Math.round(d) + "m [" + p.getX() + " " + p.getY() + " " + p.getZ() + "]", mid.add(0, 1.0, 0), c.argb(), tw);
			if (gz && tracers.on() && t++ < tracerMax.i()) Draw.line(from, mid, c.argb(), 2f, true);
		}
	}
}
