package com.powdi.mixin;

import net.minecraft.client.render.chunk.ChunkBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Accessor for {@code WorldRenderer.ChunkInfo}'s package-private
 * {@code chunk} field so that {@link ChunkCullingMixin} can inspect
 * which {@link ChunkBuilder.BuiltChunk} each info entry refers to.
 */
@Mixin(targets = "net.minecraft.client.render.WorldRenderer$ChunkInfo")
public interface ChunkInfoAccessor {

    @Accessor("chunk")
    ChunkBuilder.BuiltChunk getChunk();
}
