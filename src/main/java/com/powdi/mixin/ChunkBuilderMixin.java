package com.powdi.mixin;

import com.powdi.PowdiMod;
import com.powdi.config.PowdiConfig;
import com.powdi.render.ChunkLoadOptimizer;
import com.powdi.render.RenderPipelineManager;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.chunk.ChunkBuilder;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mixin into {@link ChunkBuilder} to apply Powdi optimizations
 * during the chunk mesh build process.
 *
 * <p>Instruments the builder initialisation to set up GPU-informed
 * build-queue prioritization via {@link ChunkLoadOptimizer}.  Chunks
 * that are inside the camera frustum and close to the player are built
 * before those that are far away or behind the camera.
 */
@Environment(EnvType.CLIENT)
@Mixin(value = ChunkBuilder.class, priority = 900)
public abstract class ChunkBuilderMixin {

    /**
     * Hook at the end of ChunkBuilder initialisation to activate Powdi's
     * GPU-informed chunk load optimizer.
     */
    @Inject(
            method = "<init>",
            at = @At("TAIL")
    )
    private void powdi$onChunkBuilderInit(CallbackInfo ci) {
        if (!PowdiConfig.getInstance().isEnableChunkOptimization()) return;

        RenderPipelineManager pipeline = RenderPipelineManager.getInstance();
        if (!pipeline.isInitialized() || pipeline.isFallbackMode()) {
            PowdiMod.LOGGER.debug("[Powdi] ChunkBuilder initialized – pipeline not ready yet, " +
                    "chunk load optimization will activate on next frame.");
            return;
        }

        // Seed the chunk load optimizer with the current camera state so that
        // any chunks queued before the first render frame are still prioritised.
        ChunkLoadOptimizer loadOptimizer = pipeline.getChunkLoadOptimizer();
        if (loadOptimizer != null) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.getCameraEntity() != null) {
                Vec3d pos = mc.getCameraEntity().getPos();
                Vec3d look = mc.getCameraEntity().getRotationVec(1.0F);
                loadOptimizer.beginFrame(pos, look);
            }
        }

        PowdiMod.LOGGER.debug("[Powdi] ChunkBuilder initialized – GPU-informed chunk load " +
                "optimization active.");
    }
}
