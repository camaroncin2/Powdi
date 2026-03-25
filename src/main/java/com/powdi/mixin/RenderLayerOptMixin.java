package com.powdi.mixin;

import com.powdi.PowdiMod;
import com.powdi.config.PowdiConfig;
import com.powdi.render.ChunkCullingState;
import com.powdi.render.PerformanceMonitor;
import com.powdi.render.RenderPipelineManager;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.render.chunk.ChunkBuilder;
import net.minecraft.client.util.math.MatrixStack;
import com.mojang.blaze3d.systems.RenderSystem;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * GPU-optimized render layer draw loop using pre-computed frame data.
 *
 * <p>Nvidium-inspired approach:
 * <ul>
 *   <li>Uses pre-computed parallel arrays from {@link ChunkCullingState}
 *       (populated by {@code ChunkCullingMixin} via GPU compute or CPU fallback)</li>
 *   <li>Zero per-iteration overhead: no isEmpty cast, no distance computation,
 *       no LOD check – all pre-classified by the compute shader's 4-bit mask</li>
 *   <li>Front-to-back iteration order (sorted in culling pass) for better
 *       GPU early-Z depth rejection</li>
 *   <li>Shader bound ONCE per layer, samplers/uniforms set ONCE</li>
 * </ul>
 */
@Environment(EnvType.CLIENT)
@Mixin(value = WorldRenderer.class, priority = 1200)
public abstract class RenderLayerOptMixin {

    @SuppressWarnings("rawtypes")
    @Shadow(remap = true)
    private ObjectArrayList chunkInfos;

    @Unique
    private int powdi$failures = 0;
    @Unique
    private static final int POWDI$MAX_FAILURES = 3;

    @Unique private int powdi$dbgFrame = 0;
    @Unique private static final int POWDI$DBG_LOG_INTERVAL = 600;

    @Inject(method = "renderLayer", at = @At("HEAD"), cancellable = true)
    private void powdi$fastRenderLayer(RenderLayer renderLayer, MatrixStack matrices,
                                        double camX, double camY, double camZ,
                                        Matrix4f positionMatrix, CallbackInfo ci) {
        if (!PowdiConfig.getInstance().isEnableChunkOptimization()) return;
        if (powdi$failures >= POWDI$MAX_FAILURES) return;

        RenderPipelineManager pipeline = RenderPipelineManager.getInstance();
        if (!pipeline.isInitialized() || pipeline.isFallbackMode()) return;

        ci.cancel();

        try {
            powdi$renderLayerOptimized(renderLayer, matrices, camX, camY, camZ, positionMatrix);
            powdi$failures = 0;
        } catch (Exception e) {
            powdi$failures++;
            PowdiMod.LOGGER.error("[Powdi] Fast renderLayer failed ({}/{}): {}",
                    powdi$failures, POWDI$MAX_FAILURES, e.getMessage());
            try {
                VertexBuffer.unbind();
                renderLayer.endDrawing();
            } catch (Exception ignored) {}
        }
    }

    @Unique
    private void powdi$renderLayerOptimized(RenderLayer renderLayer, MatrixStack matrices,
                                             double camX, double camY, double camZ,
                                             Matrix4f positionMatrix) {
        RenderSystem.assertOnRenderThread();

        // --- Phase 1: Setup GL state (same as vanilla) ---
        renderLayer.startDrawing();

        ShaderProgram shader = RenderSystem.getShader();
        if (shader == null) {
            renderLayer.endDrawing();
            return;
        }

        // Samplers (textures already bound by startDrawing)
        for (int s = 0; s < 12; s++) {
            int texId = RenderSystem.getShaderTexture(s);
            shader.addSampler("Sampler" + s, texId);
        }

        // Common uniforms (set ONCE per layer)
        if (shader.modelViewMat != null)
            shader.modelViewMat.set(matrices.peek().getPositionMatrix());
        if (shader.projectionMat != null)
            shader.projectionMat.set(positionMatrix);
        if (shader.colorModulator != null)
            shader.colorModulator.set(RenderSystem.getShaderColor());
        if (shader.fogStart != null)
            shader.fogStart.set(RenderSystem.getShaderFogStart());
        if (shader.fogEnd != null)
            shader.fogEnd.set(RenderSystem.getShaderFogEnd());
        if (shader.fogColor != null)
            shader.fogColor.set(RenderSystem.getShaderFogColor());
        if (shader.fogShape != null)
            shader.fogShape.set(RenderSystem.getShaderFogShape().getId());
        if (shader.textureMat != null)
            shader.textureMat.set(RenderSystem.getTextureMatrix());
        if (shader.gameTime != null)
            shader.gameTime.set(RenderSystem.getShaderGameTime());

        RenderSystem.setupShaderLights(shader);
        shader.bind();

        var chunkOffset = shader.chunkOffset;

        // --- Phase 2: Determine layer bit mask ---
        int layerBit = powdi$getLayerBit(renderLayer);

        // --- Phase 3: Tight draw loop using pre-computed frame data ---
        int drawCount = 0;
        int lodSkipped = 0;
        int emptySkipped = 0;

        if (ChunkCullingState.frameDataValid) {
            // Fast path: use pre-computed parallel arrays (sorted front-to-back)
            int n = ChunkCullingState.frameChunkCount;
            ChunkBuilder.BuiltChunk[] chunks = ChunkCullingState.frameChunks;
            float[] dx = ChunkCullingState.frameDx;
            float[] dy = ChunkCullingState.frameDy;
            float[] dz = ChunkCullingState.frameDz;
            int[] masks = ChunkCullingState.frameMasks;

            for (int i = 0; i < n; i++) {
                // LOD: skip if this layer isn't in the chunk's visibility mask
                if ((masks[i] & layerBit) == 0) {
                    lodSkipped++;
                    continue;
                }

                // isEmpty check (still needed – compute shader doesn't know chunk content)
                if (chunks[i].getData().isEmpty(renderLayer)) {
                    emptySkipped++;
                    continue;
                }

                // Set per-chunk uniform
                if (chunkOffset != null) {
                    chunkOffset.set(dx[i], dy[i], dz[i]);
                    chunkOffset.upload();
                }

                // Draw (vanilla bind + draw for correctness: handles index type, VAO, EBO)
                VertexBuffer vb = chunks[i].getBuffer(renderLayer);
                vb.bind();
                vb.draw();
                drawCount++;
            }
        } else {
            // Fallback: iterate chunkInfos directly (pre-computed data unavailable)
            Object[] elements = chunkInfos.elements();
            int size = chunkInfos.size();

            for (int i = 0; i < size; i++) {
                ChunkBuilder.BuiltChunk chunk = ((ChunkInfoAccessor) elements[i]).getChunk();

                if (chunk.getData().isEmpty(renderLayer)) {
                    emptySkipped++;
                    continue;
                }

                var origin = chunk.getOrigin();
                float dxf = (float)(origin.getX() - camX);
                float dyf = (float)(origin.getY() - camY);
                float dzf = (float)(origin.getZ() - camZ);

                if (chunkOffset != null) {
                    chunkOffset.set(dxf, dyf, dzf);
                    chunkOffset.upload();
                }

                VertexBuffer vb = chunk.getBuffer(renderLayer);
                vb.bind();
                vb.draw();
                drawCount++;
            }
        }

        // --- Phase 4: Cleanup ---
        if (chunkOffset != null) {
            chunkOffset.set(0f, 0f, 0f);
        }
        shader.unbind();
        VertexBuffer.unbind();
        renderLayer.endDrawing();

        // --- Phase 5: Metrics ---
        PerformanceMonitor perf = PerformanceMonitor.getInstance();
        perf.addTotalDrawCalls(drawCount);
        perf.addLodSkipped(lodSkipped);

        if (renderLayer == RenderLayer.getSolid()) {
            perf.setSolidLayerSections(drawCount);
        } else if (renderLayer == RenderLayer.getTranslucent()) {
            perf.setTranslucentLayerSections(drawCount);
        } else {
            perf.setCutoutLayerSections(drawCount);
        }

        // --- Debug logging ---
        if (renderLayer == RenderLayer.getSolid()) {
            powdi$dbgFrame++;
            if (powdi$dbgFrame >= POWDI$DBG_LOG_INTERVAL) {
                powdi$dbgFrame = 0;
                PowdiMod.LOGGER.info("[Powdi/Draw] Layer={} n={} drawn={} lodSkip={} empty={} gpuCull={}",
                        renderLayer, ChunkCullingState.frameChunkCount, drawCount,
                        lodSkipped, emptySkipped, ChunkCullingState.frameUsedGpuCulling);
            }
        }
    }

    /** Maps a RenderLayer to its visibility mask bit (matching compute shader output). */
    @Unique
    private static int powdi$getLayerBit(RenderLayer layer) {
        if (layer == RenderLayer.getSolid()) return 1;
        if (layer == RenderLayer.getCutoutMipped()) return 2;
        if (layer == RenderLayer.getCutout()) return 4;
        if (layer == RenderLayer.getTranslucent()) return 8;
        return 0xF; // unknown layer: render always
    }
}
