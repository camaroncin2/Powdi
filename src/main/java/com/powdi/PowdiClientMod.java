package com.powdi;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;

import com.powdi.gpu.GpuCapabilities;
import com.powdi.render.PerformanceHud;
import com.powdi.render.PerformanceMonitor;
import com.powdi.render.RenderPipelineManager;

import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

/**
 * Client-side initializer for the Powdi mod.
 * Sets up GPU detection and rendering pipeline on the client.
 *
 * <p>OpenGL calls cannot happen here because the GL context is not yet
 * available.  GPU detection and pipeline initialization are deferred to the
 * first render frame via {@link RenderPipelineManager}.
 */
@Environment(EnvType.CLIENT)
public class PowdiClientMod implements ClientModInitializer {

    private static KeyBinding togglePerfOverlay;
    private static KeyBinding toggleDebugMode;

    @Override
    public void onInitializeClient() {
        PowdiMod.LOGGER.info("[Powdi] Initializing client-side rendering optimizations...");

        // NOTE: GPU detection and pipeline init are DEFERRED until the first
        // render frame (inside RenderPipelineManager.ensureInitialized())
        // because the OpenGL context does not exist yet at this point.

        // Register performance overlay keybind (F4)
        togglePerfOverlay = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.powdi.toggle_perf_overlay",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_F4,
                "category.powdi"
        ));

        // Register debug mode keybind (F5)
        toggleDebugMode = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.powdi.toggle_debug",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_F5,
                "category.powdi"
        ));

        // Toggle overlay / debug on key press
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (togglePerfOverlay.wasPressed()) {
                PerformanceMonitor.getInstance().toggleVisible();
            }
            while (toggleDebugMode.wasPressed()) {
                PerformanceMonitor mon = PerformanceMonitor.getInstance();
                mon.toggleDebugMode();
                PowdiMod.LOGGER.info("[Powdi] Debug mode: {}", mon.isDebugMode() ? "ON" : "OFF");
            }
        });

        // Register HUD render callback
        HudRenderCallback.EVENT.register((drawContext, tickDelta) -> {
            PerformanceHud.render(drawContext, tickDelta);
        });

        PowdiMod.LOGGER.info("[Powdi] Client initialization complete (GPU init deferred to first frame).");
    }
}
