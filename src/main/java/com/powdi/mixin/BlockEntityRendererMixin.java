package com.powdi.mixin;

import com.powdi.config.PowdiConfig;
import com.powdi.render.RenderPipelineManager;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.block.entity.BlockEntityRenderDispatcher;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Distance-based block entity culling. Block entities (chests, signs, banners,
 * skulls, etc.) are expensive to render but invisible at long range.
 *
 * <ul>
 *   <li>Within 64 blocks: never culled.</li>
 *   <li>Beyond 128 blocks: always culled.</li>
 * </ul>
 */
@Environment(EnvType.CLIENT)
@Mixin(value = BlockEntityRenderDispatcher.class, priority = 900)
public abstract class BlockEntityRendererMixin {

    @Inject(
            method = "render(Lnet/minecraft/block/entity/BlockEntity;FLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private <E extends BlockEntity> void powdi$onBlockEntityRender(
            E blockEntity, float tickDelta, MatrixStack matrices,
            VertexConsumerProvider vertexConsumers, CallbackInfo ci) {
        try {
            if (!PowdiConfig.getInstance().isEnableEntityOptimization()) return;

            RenderPipelineManager pipeline = RenderPipelineManager.getInstance();
            if (!pipeline.isInitialized() || pipeline.isFallbackMode()) return;

            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.getCameraEntity() == null) return;

            BlockPos pos = blockEntity.getPos();
            Vec3d camPos = mc.getCameraEntity().getPos();

            double dx = pos.getX() + 0.5 - camPos.x;
            double dy = pos.getY() + 0.5 - camPos.y;
            double dz = pos.getZ() + 0.5 - camPos.z;
            double distSq = dx * dx + dy * dy + dz * dz;

            // Never cull nearby block entities (4 chunks)
            if (distSq < 64.0 * 64.0) return;

            // Cull distant block entities (8 chunks)
            if (distSq > 128.0 * 128.0) {
                ci.cancel();
            }
        } catch (Exception e) {
            // Silent — never break block entity rendering
        }
    }
}
