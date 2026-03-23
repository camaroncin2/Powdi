package com.powdi.render;

import com.powdi.PowdiMod;
import com.powdi.config.PowdiConfig;
import com.powdi.gpu.GpuCapabilities;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.util.math.Vec3d;

/**
 * Central coordinator for all Powdi rendering optimizations.
 *
 * <p>This class is the single entry-point used by Mixins to interact with the
 * optimization pipeline.  Individual subsystems ({@link GpuBatchRenderer},
 * {@link ChunkRenderOptimizer}, {@link ChunkLoadOptimizer},
 * {@link EntityRenderOptimizer}, {@link DrawCallReducer}) can be toggled
 * independently at runtime.
 */
@Environment(EnvType.CLIENT)
public class RenderPipelineManager {

    private static RenderPipelineManager instance;

    private GpuBatchRenderer batchRenderer;
    private ChunkRenderOptimizer chunkOptimizer;
    private ChunkLoadOptimizer chunkLoadOptimizer;
    private EntityRenderOptimizer entityOptimizer;
    private DrawCallReducer drawCallReducer;

    private boolean initialized = false;
    private boolean fallbackMode = false;

    private RenderPipelineManager() {}

    public static RenderPipelineManager getInstance() {
        if (instance == null) {
            instance = new RenderPipelineManager();
        }
        return instance;
    }

    /**
     * Initialises all subsystems.  If any subsystem fails, the manager falls
     * back to vanilla rendering for that component.
     *
     * @param caps detected GPU capabilities
     */
    public void initialize(GpuCapabilities caps) {
        if (initialized) return;

        PowdiConfig config = PowdiConfig.getInstance();

        try {
            // GPU batch renderer
            if (config.isEnableGpuBatching()) {
                batchRenderer = GpuBatchRenderer.getInstance();
                batchRenderer.initialize(caps.isInstancingSupported());
            }

            // Chunk render optimizer (CPU-side, always available)
            if (config.isEnableChunkOptimization()) {
                chunkOptimizer = ChunkRenderOptimizer.getInstance();
            }

            // GPU-informed chunk load / build prioritizer
            if (config.isEnableChunkOptimization()) {
                chunkLoadOptimizer = ChunkLoadOptimizer.getInstance();
            }

            // Entity render optimizer
            if (config.isEnableEntityOptimization()) {
                entityOptimizer = EntityRenderOptimizer.getInstance();
            }

            // Draw call reducer
            if (config.isEnableDrawCallReduction()) {
                drawCallReducer = DrawCallReducer.getInstance();
                drawCallReducer.initialize(caps);
            }

            initialized = true;
            PowdiMod.LOGGER.info("[Powdi] RenderPipelineManager initialized.");
            logStatus();

        } catch (Exception e) {
            PowdiMod.LOGGER.error("[Powdi] RenderPipelineManager initialization failed, " +
                    "falling back to vanilla renderer: {}", e.getMessage());
            fallbackMode = true;
            cleanup();
        }
    }

    /**
     * Called once per frame before chunk rendering begins.
     *
     * @param viewProjectionMatrix column-major view-projection matrix (16 floats)
     */
    public void beginFrame(float[] viewProjectionMatrix) {
        if (!initialized || fallbackMode) return;

        net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();
        if (mc.getCameraEntity() == null) return;

        Vec3d cameraPos = mc.getCameraEntity().getPos();
        Vec3d lookDir = mc.getCameraEntity().getRotationVec(1.0F);

        // Update chunk render optimizer
        if (chunkOptimizer != null) {
            chunkOptimizer.beginFrame(viewProjectionMatrix, cameraPos);
        }

        // Update chunk load optimizer (uses camera + look direction)
        if (chunkLoadOptimizer != null) {
            chunkLoadOptimizer.beginFrame(cameraPos, lookDir);
        }

        // Update entity render optimizer (uses same frustum data)
        if (entityOptimizer != null) {
            entityOptimizer.beginFrame(viewProjectionMatrix, cameraPos);
        }
    }

    /**
     * Called once per frame after all rendering is done.
     * Flushes any pending GPU work.
     */
    public void endFrame() {
        if (!initialized || fallbackMode) return;

        if (batchRenderer != null) {
            batchRenderer.flush();
        }
        if (drawCallReducer != null) {
            drawCallReducer.flushIndirect();
        }
    }

    /**
     * Releases all GPU resources. Should be called when the game closes or the
     * render context is destroyed.
     */
    public void cleanup() {
        if (batchRenderer != null) {
            try { batchRenderer.cleanup(); } catch (Exception e) {
                PowdiMod.LOGGER.error("[Powdi] Error cleaning up batch renderer: {}", e.getMessage());
            }
        }
        if (drawCallReducer != null) {
            try { drawCallReducer.cleanup(); } catch (Exception e) {
                PowdiMod.LOGGER.error("[Powdi] Error cleaning up draw call reducer: {}", e.getMessage());
            }
        }
        initialized = false;
    }

    // ---- Accessors for Mixins ----

    public GpuBatchRenderer getBatchRenderer() { return batchRenderer; }
    public ChunkRenderOptimizer getChunkOptimizer() { return chunkOptimizer; }
    public ChunkLoadOptimizer getChunkLoadOptimizer() { return chunkLoadOptimizer; }
    public EntityRenderOptimizer getEntityOptimizer() { return entityOptimizer; }
    public DrawCallReducer getDrawCallReducer() { return drawCallReducer; }

    public boolean isInitialized() { return initialized; }
    public boolean isFallbackMode() { return fallbackMode; }

    // ---- Internal helpers ----

    private void logStatus() {
        PowdiConfig cfg = PowdiConfig.getInstance();
        PowdiMod.LOGGER.info("[Powdi] Pipeline status:");
        PowdiMod.LOGGER.info("[Powdi]   GPU Batching:          {}", cfg.isEnableGpuBatching() && batchRenderer != null ? "ON" : "OFF");
        PowdiMod.LOGGER.info("[Powdi]   Chunk Optimization:    {}", cfg.isEnableChunkOptimization() && chunkOptimizer != null ? "ON" : "OFF");
        PowdiMod.LOGGER.info("[Powdi]   Chunk Load Opt.:       {}", cfg.isEnableChunkOptimization() && chunkLoadOptimizer != null ? "ON" : "OFF");
        PowdiMod.LOGGER.info("[Powdi]   Entity Optimization:   {}", cfg.isEnableEntityOptimization() && entityOptimizer != null ? "ON" : "OFF");
        PowdiMod.LOGGER.info("[Powdi]   Draw Call Reduction:   {}", cfg.isEnableDrawCallReduction() && drawCallReducer != null ? "ON" : "OFF");
        PowdiMod.LOGGER.info("[Powdi]   Render Dist. Opt.:     {}", cfg.isRenderDistanceOptimization() ? "ON" : "OFF");
        PowdiMod.LOGGER.info("[Powdi]   Indirect Rendering:    {}", drawCallReducer != null && drawCallReducer.isIndirectAvailable() ? "ON" : "OFF/UNSUPPORTED");
    }
}
