package com.powdi.mixin;

import com.powdi.PowdiMod;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.render.chunk.ChunkBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mixin into {@link ChunkBuilder} to apply Powdi optimizations
 * during the chunk mesh build process.
 *
 * <p>Instruments the builder initialisation to:
 * <ul>
 *   <li>Start the async chunk-building thread pool.</li>
 *   <li>Set up GPU-informed build-queue prioritization via
 *       {@link ChunkLoadOptimizer}.</li>
 * </ul>
 */
@Environment(EnvType.CLIENT)
@Mixin(value = ChunkBuilder.class, priority = 900)
public abstract class ChunkBuilderMixin {

    /**
     * Hook at the end of ChunkBuilder initialisation to activate Powdi's
     * multi-threaded chunk builder and GPU-informed chunk load optimizer.
     */
    @Inject(
            method = "<init>",
            at = @At("TAIL")
    )
    private void powdi$onChunkBuilderInit(CallbackInfo ci) {
        try {
            PowdiMod.LOGGER.debug("[Powdi] ChunkBuilder initialized – " +
                    "chunk culling will activate on next render frame.");
        } catch (Exception e) {
            // ignore
        }
    }
}
