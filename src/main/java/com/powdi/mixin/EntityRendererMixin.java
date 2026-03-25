package com.powdi.mixin;

import com.powdi.PowdiMod;
import com.powdi.config.PowdiConfig;
import com.powdi.render.EntityRenderOptimizer;
import com.powdi.render.RenderPipelineManager;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mixin into {@link EntityRenderDispatcher} to apply Powdi's GPU-informed
 * entity culling before entities are rendered.
 */
@Environment(EnvType.CLIENT)
@Mixin(value = EntityRenderDispatcher.class, priority = 900)
public abstract class EntityRendererMixin {

    @Inject(
            method = "render",
            at = @At("HEAD"),
            cancellable = true
    )
    private <E extends Entity> void powdi$onEntityRender(
            E entity,
            double x, double y, double z,
            float yaw,
            float tickDelta,
            MatrixStack matrices,
            VertexConsumerProvider vertexConsumers,
            int light,
            CallbackInfo ci) {

        try {
            if (!PowdiConfig.getInstance().isEnableEntityOptimization()) return;

            RenderPipelineManager pipeline = RenderPipelineManager.getInstance();
            if (!pipeline.isInitialized() || pipeline.isFallbackMode()) return;

            EntityRenderOptimizer optimizer = pipeline.getEntityOptimizer();
            if (optimizer != null && !optimizer.shouldRenderEntity(entity)) {
                ci.cancel();
            }
        } catch (Exception e) {
            // Swallow — never let Powdi crash entity rendering
        }
    }
}
