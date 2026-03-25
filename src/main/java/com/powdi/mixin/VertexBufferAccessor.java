package com.powdi.mixin;

import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.render.VertexFormat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Exposes VertexBuffer's internal GL ids so the draw batcher
 * can record indirect commands referencing vanilla's pre-built VBOs.
 */
@Mixin(VertexBuffer.class)
public interface VertexBufferAccessor {

    @Accessor("vertexBufferId")
    int getVertexBufferId();

    @Accessor("indexBufferId")
    int getIndexBufferId();

    @Accessor("vertexArrayId")
    int getVertexArrayId();

    @Accessor("indexCount")
    int getIndexCount();

    @Accessor("drawMode")
    VertexFormat.DrawMode getDrawMode();
}
