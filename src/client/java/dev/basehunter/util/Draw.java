package dev.basehunter.util;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * ALL world-space drawing goes through here, so if a render call turns out wrong on your 26.3 build
 * this is the only file to fix.
 *
 * Backend GIZMOS   : vanilla Gizmos API. Supports through-walls (setAlwaysOnTop), lines, text.
 *                    VERIFIED from Fabric API 26.3 source: Gizmos.billboardText/arrow/circle, GizmoStyle.stroke(int,float),
 *                    TextGizmo.Style.*, event LevelRenderEvents.BEFORE_GIZMOS.
 *                    NOT verified (written from 1.21.11 memory): Gizmos.cuboid(AABB,GizmoStyle), Gizmos.line(Vec3,Vec3,int,float),
 *                    GizmoStyle.fill / strokeAndFill, the return value's setAlwaysOnTop(), and whether the gizmo collector is
 *                    active while BEFORE_GIZMOS fires.
 * Backend GEOMETRY : submitCustomGeometry + RenderTypes.debugFilledBox. Every call here is copied from Fabric API's own 26.3
 *                    test mod. Depth-tested (no through-walls), boxes only, no tracers, no text.
 */
public final class Draw {
	public enum Style { OUTLINE, FILLED, BOTH }

	private static boolean gizmos = true;
	private static LevelRenderContext ctx;
	private static Vec3 cam = Vec3.ZERO;

	private Draw() { }

	public static void begin(boolean useGizmos, LevelRenderContext c) {
		gizmos = useGizmos;
		ctx = c;
		if (!useGizmos && c != null) cam = c.levelState().cameraRenderState.pos;
	}

	public static boolean supportsLinesAndText() { return gizmos; }

	// ------------------------------------------------------------------ boxes
	public static void box(AABB b, int strokeArgb, int fillArgb, Style style, float width, boolean throughWalls) {
		if (gizmos) {
			GizmoStyle gs = switch (style) {
				case OUTLINE -> GizmoStyle.stroke(strokeArgb, width);
				case FILLED -> GizmoStyle.fill(fillArgb);
				case BOTH -> GizmoStyle.strokeAndFill(strokeArgb, width, fillArgb);
			};
			var p = Gizmos.cuboid(b, gs);
			if (throughWalls) p.setAlwaysOnTop();
		} else {
			if (ctx == null) return;
			if (style != Style.OUTLINE) filled(b, fillArgb);
			if (style != Style.FILLED) edges(b, strokeArgb, Math.max(0.02, width * 0.012));
		}
	}

	public static void line(Vec3 a, Vec3 b, int argb, float width, boolean throughWalls) {
		if (!gizmos) return;
		var p = Gizmos.line(a, b, argb, width);
		if (throughWalls) p.setAlwaysOnTop();
	}

	public static void text(String s, Vec3 pos, int argb, boolean throughWalls) {
		if (!gizmos) return;
		var p = Gizmos.billboardText(s, pos, TextGizmo.Style.forColorAndCentered(argb));
		if (throughWalls) p.setAlwaysOnTop();
	}

	// ----------------------------------------------------- geometry backend
	private static void filled(AABB box, int argb) {
		PoseStack ps = ctx.poseStack();
		ps.pushPose();
		ps.translate(-cam.x, -cam.y, -cam.z);
		ctx.submitNodeCollector().submitCustomGeometry(ps, RenderTypes.debugFilledBox(), (pose, buffer) -> quads(pose, buffer, box, argb));
		ps.popPose();
	}

	private static void edges(AABB b, int argb, double t) {
		double x0 = b.minX, y0 = b.minY, z0 = b.minZ, x1 = b.maxX, y1 = b.maxY, z1 = b.maxZ;
		// 4 edges along each axis
		for (int i = 0; i < 4; i++) {
			double xa = (i & 1) == 0 ? x0 : x1 - t, za = (i & 2) == 0 ? z0 : z1 - t;
			filled(new AABB(xa, y0, za, xa + t, y1, za + t), argb);                       // vertical
			double ya = (i & 1) == 0 ? y0 : y1 - t;
			filled(new AABB(x0, ya, za, x1, ya + t, za + t), argb);                       // along X
			double xb = (i & 2) == 0 ? x0 : x1 - t;
			filled(new AABB(xb, ya, z0, xb + t, ya + t, z1), argb);                       // along Z
		}
	}

	// Same vertex layout as Fabric API's TestRenderUtils.drawFilledBox (26.3 branch)
	private static void quads(PoseStack.Pose pose, VertexConsumer v, AABB b, int c) {
		float x0 = (float) b.minX, y0 = (float) b.minY, z0 = (float) b.minZ, x1 = (float) b.maxX, y1 = (float) b.maxY, z1 = (float) b.maxZ;
		v.addVertex(pose, x0, y0, z0).setColor(c); v.addVertex(pose, x1, y0, z0).setColor(c); v.addVertex(pose, x1, y1, z0).setColor(c); v.addVertex(pose, x0, y1, z0).setColor(c);
		v.addVertex(pose, x1, y0, z1).setColor(c); v.addVertex(pose, x0, y0, z1).setColor(c); v.addVertex(pose, x0, y1, z1).setColor(c); v.addVertex(pose, x1, y1, z1).setColor(c);
		v.addVertex(pose, x0, y0, z1).setColor(c); v.addVertex(pose, x0, y0, z0).setColor(c); v.addVertex(pose, x0, y1, z0).setColor(c); v.addVertex(pose, x0, y1, z1).setColor(c);
		v.addVertex(pose, x1, y0, z0).setColor(c); v.addVertex(pose, x1, y0, z1).setColor(c); v.addVertex(pose, x1, y1, z1).setColor(c); v.addVertex(pose, x1, y1, z0).setColor(c);
		v.addVertex(pose, x0, y1, z0).setColor(c); v.addVertex(pose, x1, y1, z0).setColor(c); v.addVertex(pose, x1, y1, z1).setColor(c); v.addVertex(pose, x0, y1, z1).setColor(c);
		v.addVertex(pose, x0, y0, z1).setColor(c); v.addVertex(pose, x1, y0, z1).setColor(c); v.addVertex(pose, x1, y0, z0).setColor(c); v.addVertex(pose, x0, y0, z0).setColor(c);
	}
}
