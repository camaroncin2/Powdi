package com.powdi.mixin;

import com.powdi.render.ChunkRenderOptimizer;
import com.powdi.render.RenderPipelineManager;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.Frustum;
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

    /**
     * Called at the beginning of {@link WorldRenderer#render} to start the Powdi frame.
     */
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

        RenderPipelineManager pipeline = RenderPipelineManager.getInstance();
        if (!pipeline.isInitialized() || pipeline.isFallbackMode()) return;

        // Build view-projection matrix as a float[16] array for frustum extraction
        Matrix4f vp = new Matrix4f(projectionMatrix);
        vp.mul(matrices.peek().getPositionMatrix());

        float[] vpArray = new float[16];
        vp.get(vpArray);

        pipeline.beginFrame(vpArray);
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

        RenderPipelineManager pipeline = RenderPipelineManager.getInstance();
        if (!pipeline.isInitialized() || pipeline.isFallbackMode()) return;

        pipeline.endFrame();
    }
}
