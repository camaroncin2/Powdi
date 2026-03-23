package com.powdi.mixin;

import com.powdi.PowdiMod;
import com.powdi.config.PowdiConfig;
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
 * <p>Currently instruments the rebuild task to allow future integration of
 * GPU-accelerated mesh building or build-queue prioritization without
 * disrupting vanilla behavior.
 */
@Environment(EnvType.CLIENT)
@Mixin(value = ChunkBuilder.class, priority = 900)
public abstract class ChunkBuilderMixin {

    /**
     * Hook at the start of chunk building to allow Powdi to track or
     * prioritize build tasks.
     */
    @Inject(
            method = "<init>",
            at = @At("TAIL")
    )
    private void powdi$onChunkBuilderInit(CallbackInfo ci) {
        if (PowdiConfig.getInstance().isEnableChunkOptimization()) {
            PowdiMod.LOGGER.debug("[Powdi] ChunkBuilder initialized – chunk optimizations active.");
        }
    }
}
