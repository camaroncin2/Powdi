package com.powdi.mixin;

import com.powdi.config.PowdiConfig;
import com.powdi.gpu.GpuCullingSystem;
import com.powdi.render.ChunkCullingState;
import com.powdi.render.PerformanceMonitor;
import com.powdi.render.RenderPipelineManager;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.Frustum;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.render.chunk.ChunkBuilder;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * GPU-driven chunk culling + LOD classification + front-to-back sorting.
 *
 * <p>Nvidium-inspired pipeline:
 * <ol>
 *   <li>Extract chunk center positions into flat array</li>
 *   <li>Dispatch GL 4.3 compute shader (or CPU fallback) for culling + LOD</li>
 *   <li>Filter surviving chunks into pre-computed parallel arrays</li>
 *   <li>Sort front-to-back by XZ distance (better GPU early-Z rejection)</li>
 *   <li>Store in {@link ChunkCullingState} for {@code RenderLayerOptMixin}</li>
 * </ol>
 *
 * <p>The compute shader performs behind-camera, fog-edge, and multi-tier LOD
 * classification in a single dispatch, outputting a 4-bit visibility mask per chunk.
 */
@Environment(EnvType.CLIENT)
@Mixin(value = WorldRenderer.class, priority = 1100)
public abstract class ChunkCullingMixin {

    @SuppressWarnings("rawtypes")
    @Shadow
    private ObjectArrayList chunkInfos;

    @Unique
    private static int powdi$logCounter = 0;

    @SuppressWarnings("unchecked")
    @Inject(method = "setupTerrain", at = @At("TAIL"))
    private void powdi$onSetupTerrainTail(Camera camera, Frustum frustum,
                                          boolean hasForcedFrustum, boolean spectator,
                                          CallbackInfo ci) {
        // Reset frame state
        ChunkCullingState.resetFrame();

        try {
            if (!PowdiConfig.getInstance().isEnableChunkOptimization()) return;

            RenderPipelineManager pipeline = RenderPipelineManager.getInstance();
            if (!pipeline.isInitialized() || pipeline.isFallbackMode()) return;

            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc == null || mc.options == null) return;

            int originalSize = chunkInfos.size();
            if (originalSize == 0) return;

            long cullingStart = System.nanoTime();

            // --- Camera data ---
            Vec3d camPos = camera.getPos();
            float camX = (float) camPos.x;
            float camY = (float) camPos.y;
            float camZ = (float) camPos.z;

            float yaw = camera.getYaw();
            double yawRad = Math.toRadians(yaw);
            float lookX = (float) -Math.sin(yawRad);
            float lookZ = (float) Math.cos(yawRad);

            int renderDist = mc.options.getViewDistance().getValue();
            double maxDist = renderDist * 16.0;
            ChunkCullingState.currentRenderDist = renderDist;

            // --- Distance thresholds ---
            double safeDist = 48.0;
            double medDist = Math.min(128.0, maxDist * 0.4);
            double veryFarDist = maxDist * 0.70;
            double fogChunks = renderDist <= 10 ? 1.0 : Math.min(2.5, renderDist * 0.10);
            double fogEdge = maxDist - fogChunks * 16.0;

            float safeDistSq = (float) (safeDist * safeDist);
            float medDistSq = (float) (medDist * medDist);
            float veryFarDistSq = (float) (veryFarDist * veryFarDist);
            float fogEdgeSq = fogEdge > 0 ? (float) (fogEdge * fogEdge) : Float.MAX_VALUE;

            // --- LOD thresholds (multi-tier, more aggressive than old 75%) ---
            float cutoutMipSq = (float) (maxDist * 0.70 * maxDist * 0.70);
            float cutoutSq = (float) (maxDist * 0.65 * maxDist * 0.65);
            float translucentSq = (float) (maxDist * 0.55 * maxDist * 0.55);

            // --- Pass 1: Extract chunk centers ---
            Object[] elements = chunkInfos.elements();
            float[] centers = ChunkCullingState.getCentersBuffer(originalSize);

            for (int i = 0; i < originalSize; i++) {
                ChunkBuilder.BuiltChunk chunk = ((ChunkInfoAccessor) elements[i]).getChunk();
                BlockPos origin = chunk.getOrigin();
                centers[i * 3]     = origin.getX() + 8f;
                centers[i * 3 + 1] = origin.getY() + 8f;
                centers[i * 3 + 2] = origin.getZ() + 8f;
            }

            // --- Pass 2: GPU compute culling (or CPU fallback) ---
            int[] masks;
            GpuCullingSystem gpuCuller = pipeline.getGpuCullingSystem();

            if (gpuCuller != null && gpuCuller.isAvailable()) {
                masks = gpuCuller.dispatch(centers, originalSize,
                        camX, camY, camZ, lookX, lookZ,
                        safeDistSq, medDistSq, veryFarDistSq, fogEdgeSq,
                        cutoutMipSq, cutoutSq, translucentSq);
                if (masks != null) {
                    ChunkCullingState.frameUsedGpuCulling = true;
                }
            } else {
                masks = null;
            }

            // --- Pass 3: Build surviving chunk data + compute offsets ---
            int surviving = 0;
            int culled = 0;

            for (int i = 0; i < originalSize; i++) {
                int mask;
                if (masks != null) {
                    mask = masks[i];
                } else {
                    // CPU fallback: same logic as compute shader
                    mask = GpuCullingSystem.computeCpuMask(
                            centers[i * 3], centers[i * 3 + 1], centers[i * 3 + 2],
                            camX, camY, camZ, lookX, lookZ,
                            safeDistSq, medDistSq, veryFarDistSq, fogEdgeSq,
                            cutoutMipSq, cutoutSq, translucentSq);
                }

                if (mask == 0) {
                    culled++;
                    continue;
                }

                ChunkBuilder.BuiltChunk chunk = ((ChunkInfoAccessor) elements[i]).getChunk();

                ChunkCullingState.frameInfos[surviving] = elements[i];
                ChunkCullingState.frameChunks[surviving] = chunk;

                // Pre-compute camera offset (origin - cam) for the draw loop
                float originX = centers[i * 3] - 8f;
                float originY = centers[i * 3 + 1] - 8f;
                float originZ = centers[i * 3 + 2] - 8f;
                ChunkCullingState.frameDx[surviving] = originX - camX;
                ChunkCullingState.frameDy[surviving] = originY - camY;
                ChunkCullingState.frameDz[surviving] = originZ - camZ;

                ChunkCullingState.frameMasks[surviving] = mask;

                // XZ distance² from camera to center (for sorting)
                float dcx = centers[i * 3] - camX;
                float dcz = centers[i * 3 + 2] - camZ;
                ChunkCullingState.frameDistSq[surviving] = dcx * dcx + dcz * dcz;

                surviving++;
            }

            ChunkCullingState.frameChunkCount = surviving;

            // --- Pass 4: Sort front-to-back ---
            ChunkCullingState.sortFrameDataByDistance();

            ChunkCullingState.frameDataValid = true;

            // --- Replace chunkInfos with surviving chunks (for vanilla fallback) ---
            chunkInfos.clear();
            for (int i = 0; i < surviving; i++) {
                chunkInfos.add(ChunkCullingState.frameInfos[i]);
            }

            // --- Metrics ---
            long cullingNs = System.nanoTime() - cullingStart;
            PerformanceMonitor perf = PerformanceMonitor.getInstance();
            perf.addCpuCullingNanos(cullingNs);
            perf.addChunksCulled(culled);
            perf.addChunksRendered(surviving);
            perf.setNearSections(surviving);

            // Periodic logging
            powdi$logCounter++;
            if (powdi$logCounter >= 600) {
                powdi$logCounter = 0;
                String mode = ChunkCullingState.frameUsedGpuCulling ? "GPU" : "CPU";
                com.powdi.PowdiMod.LOGGER.info(
                        "[Powdi/Culling] {} mode | in={} survived={} culled={} | time: {}ms",
                        mode, originalSize, surviving, culled,
                        String.format("%.2f", cullingNs / 1_000_000.0));
            }

        } catch (Exception e) {
            // Silently fail — vanilla rendering continues unaffected
        }
    }
}
