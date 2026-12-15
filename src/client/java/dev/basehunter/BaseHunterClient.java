package dev.basehunter;

import com.mojang.blaze3d.platform.InputConstants;

import dev.basehunter.core.Config;
import dev.basehunter.core.Module;
import dev.basehunter.core.ModuleManager;
import dev.basehunter.gui.ClickGui;
import dev.basehunter.modules.BaseHud;
import dev.basehunter.modules.ClientSettings;
import dev.basehunter.util.Draw;
import dev.basehunter.util.Friends;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

public final class BaseHunterClient implements ClientModInitializer {
	private static KeyMapping openGui;

	@Override public void onInitializeClient() {
		ModuleManager.init();
		Friends.reload();
		Config.load();

		KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("basehunter", "main"));
		openGui = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.basehunter.gui", InputConstants.Type.KEYBOARD, InputConstants.KEY_RSHIFT, cat));

		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			while (openGui.consumeClick()) { if (mc.screen == null) mc.setScreen(new ClickGui()); }
			ModuleManager.tick(mc);
		});

		ClientChunkEvents.CHUNK_LOAD.register((level, chunk) -> {
			ModuleManager.chunkLoad(chunk.getPos().getMinBlockX() >> 4, chunk.getPos().getMinBlockZ() >> 4);
		});
		ClientChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
			ModuleManager.chunkUnload(chunk.getPos().getMinBlockX() >> 4, chunk.getPos().getMinBlockZ() >> 4);
		});

		// Only one of these two does work per frame, chosen by the "Render backend" setting.
		LevelRenderEvents.BEFORE_GIZMOS.register(ctx -> {
			if (!ClientSettings.useGizmos()) return;
			Draw.begin(true, ctx);
			ModuleManager.render(Minecraft.getInstance(), ctx);
		});
		LevelRenderEvents.BEFORE_TRANSLUCENT_TERRAIN.register(ctx -> {
			if (ClientSettings.useGizmos()) return;
			Draw.begin(false, ctx);
			ModuleManager.render(Minecraft.getInstance(), ctx);
		});

		BaseHud hud = null;
		for (Module m : ModuleManager.ALL) if (m instanceof BaseHud h) hud = h;
		final BaseHud hudF = hud;
		HudElementRegistry.attachElementAfter(VanillaHudElements.MISC_OVERLAYS, Identifier.fromNamespaceAndPath("basehunter", "hud"),
				(graphics, delta) -> { if (hudF != null) hudF.draw(graphics, delta); });

		ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> Config.save());
	}
}
