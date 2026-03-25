package com.powdi.mixin;

import com.powdi.PowdiMod;
import com.powdi.render.RenderPipelineManager;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.WorldRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mixin into {@link WorldRenderer} to:
 * <ul>
 *   <li>Begin / end the Powdi render frame around the chunk render pass.</li>
 *   <li>Pass the current view-projection matrix to the optimization pipeline.</li>
 * </ul>
 */
@Environment(EnvType.CLIENT)
@Mixin(value = WorldRenderer.class, priority = 900)
public abstract class WorldRendererMixin {

    // Reuse per-frame—render thread only, no concurrency concern
    @org.spongepowered.asm.mixin.Unique
    private static final Matrix4f powdi$vpMatrix = new Matrix4f();
    @org.spongepowered.asm.mixin.Unique
    private static final float[] powdi$vpArray = new float[16];

    @Inject(
            method = "render",
            at = @At("HEAD")
    )
    private void powdi$onRenderHead(
            net.minecraft.client.util.math.MatrixStack matrices,
            float tickDelta,
            long limitTime,
            boolean renderBlockOutline,
            Camera camera,
            net.minecraft.client.render.GameRenderer gameRenderer,
            net.minecraft.client.render.LightmapTextureManager lightmapTextureManager,
            org.joml.Matrix4f projectionMatrix,
            CallbackInfo ci) {

        try {
            RenderPipelineManager pipeline = RenderPipelineManager.getInstance();

            // Reuse static matrix and array to avoid GC pressure
            powdi$vpMatrix.set(projectionMatrix);
            powdi$vpMatrix.mul(matrices.peek().getPositionMatrix());
            powdi$vpMatrix.get(powdi$vpArray);

            pipeline.beginFrame(powdi$vpArray);
        } catch (Exception e) {
            PowdiMod.LOGGER.error("[Powdi] Error in render head hook: {}", e.getMessage());
        }
    }

    /**
     * Called at the end of {@link WorldRenderer#render} to flush pending GPU work.
     */
    @Inject(
            method = "render",
            at = @At("RETURN")
    )
    private void powdi$onRenderTail(
            net.minecraft.client.util.math.MatrixStack matrices,
            float tickDelta,
            long limitTime,
            boolean renderBlockOutline,
            Camera camera,
            net.minecraft.client.render.GameRenderer gameRenderer,
            net.minecraft.client.render.LightmapTextureManager lightmapTextureManager,
            org.joml.Matrix4f projectionMatrix,
            CallbackInfo ci) {

        try {
            RenderPipelineManager pipeline = RenderPipelineManager.getInstance();
            if (!pipeline.isInitialized() || pipeline.isFallbackMode()) return;

            pipeline.endFrame();
        } catch (Exception e) {
            PowdiMod.LOGGER.error("[Powdi] Error in render tail hook: {}", e.getMessage());
        }
    }
}
