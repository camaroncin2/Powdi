package com.powdi.render;

import com.powdi.PowdiMod;
import com.powdi.config.PowdiConfig;
import com.powdi.gpu.GpuCapabilities;
import com.powdi.gpu.GpuCullingSystem;
import com.powdi.gpu.GpuTimerQuery;
import com.powdi.render.ChunkCullingState;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.util.math.Vec3d;

import com.powdi.render.PerformanceMonitor;

/**
 * Central coordinator for all Powdi rendering optimizations.
 *
 * <p>This class is the single entry-point used by Mixins to interact with the
 * optimization pipeline.  Individual subsystems ({@link GpuBatchRenderer},
 * {@link ChunkRenderOptimizer}, {@link ChunkLoadOptimizer},
 * {@link EntityRenderOptimizer}, {@link DrawCallReducer}) can be toggled
 * independently at runtime.
 *
 * <p>Initialization is <em>lazy</em>: the first call to {@link #beginFrame}
 * (which runs on the render thread with a valid GL context) triggers GPU
 * detection and subsystem setup.
 */
@Environment(EnvType.CLIENT)
public class RenderPipelineManager {

    private static RenderPipelineManager instance;

    private GpuBatchRenderer batchRenderer;
    private ChunkRenderOptimizer chunkOptimizer;
    private ChunkLoadOptimizer chunkLoadOptimizer;
    private EntityRenderOptimizer entityOptimizer;
    private DrawCallReducer drawCallReducer;
    private AsyncChunkBuilder asyncChunkBuilder;
    private GpuChunkUploader gpuChunkUploader;
    private RegionDrawBatcher regionDrawBatcher;
    private GpuCullingSystem gpuCullingSystem;
    private PerformanceMonitor perfMonitor;
    private GpuTimerQuery gpuTimer;

    /** Max async chunk results to upload to GPU per frame (avoids stalls). */
    private static final int MAX_UPLOADS_PER_FRAME = 8;

    private boolean initialized = false;
    private boolean fallbackMode = false;

    /** Retry logic: number of consecutive init failures. */
    private int initFailures = 0;
    private static final int MAX_INIT_FAILURES = 5;
    /** Frames to wait before retrying after a failure. */
    private int retryCountdown = 0;
    private static final int RETRY_DELAY_FRAMES = 60;

    private RenderPipelineManager() {}

    public static RenderPipelineManager getInstance() {
        if (instance == null) {
            instance = new RenderPipelineManager();
        }
        return instance;
    }

    /**
     * Ensures the pipeline has been initialized.  Called lazily on the render
     * thread (from {@link #beginFrame}) so that the OpenGL context is
     * guaranteed to exist.
     */
    private void ensureInitialized() {
        if (initialized) return;

        // If in fallback mode, try to recover periodically
        if (fallbackMode) {
            if (initFailures >= MAX_INIT_FAILURES) return; // truly gave up
            if (retryCountdown > 0) { retryCountdown--; return; }
            // Reset fallback to try again
            PowdiMod.LOGGER.info("[Powdi] Retrying initialization (attempt {}/{})...",
                    initFailures + 1, MAX_INIT_FAILURES);
            fallbackMode = false;
        }

        try {
            PowdiMod.LOGGER.info("[Powdi] Performing deferred GPU initialization on render thread...");

            // Detect GPU capabilities (requires GL context)
            GpuCapabilities caps = GpuCapabilities.getInstance();
            caps.detect();

            PowdiMod.LOGGER.info("[Powdi] GPU Vendor: {}", caps.getVendor());
            PowdiMod.LOGGER.info("[Powdi] OpenGL Version: {}", caps.getOpenGlVersion());
            PowdiMod.LOGGER.info("[Powdi] Instancing support: {}", caps.isInstancingSupported());
            PowdiMod.LOGGER.info("[Powdi] Indirect rendering support: {}", caps.isIndirectRenderingSupported());
            PowdiMod.LOGGER.info("[Powdi] Available GPU memory: {} MB", caps.getAvailableMemoryMb());

            PowdiConfig config = PowdiConfig.getInstance();

            // --- CPU-side optimizers (lightweight, no GPU resources) ---

            // Entity render optimizer — frustum + distance culling per entity
            if (config.isEnableEntityOptimization()) {
                entityOptimizer = EntityRenderOptimizer.getInstance();
            }

            // Chunk render optimizer — used by ChunkCullingMixin for
            // additional section culling on top of vanilla's frustum pass
            if (config.isEnableChunkOptimization()) {
                chunkOptimizer = ChunkRenderOptimizer.getInstance();
            }

            // GPU-informed chunk load / build prioritizer
            if (config.isEnableChunkOptimization()) {
                chunkLoadOptimizer = ChunkLoadOptimizer.getInstance();
            }

            // NOTE: GpuBatchRenderer, DrawCallReducer, GpuChunkUploader
            // and AsyncChunkBuilder are intentionally NOT initialized here.
            // They allocate GPU resources and threads but have no mixin hooks
            // feeding data into them — starting them only adds overhead.

            // Performance monitor (always available)
            perfMonitor = PerformanceMonitor.getInstance();
            if (config.isEnablePerformanceOverlay()) {
                perfMonitor.setVisible(true);
            }

            // GPU compute culling system (Nvidium-inspired)
            if (config.isEnableChunkOptimization()) {
                try {
                    gpuCullingSystem = new GpuCullingSystem();
                    gpuCullingSystem.initialize();
                    if (gpuCullingSystem.isAvailable()) {
                        PowdiMod.LOGGER.info("[Powdi] GPU compute culling: ACTIVE");
                    } else {
                        PowdiMod.LOGGER.info("[Powdi] GPU compute culling: NOT AVAILABLE (using CPU fallback)");
                    }
                } catch (Exception e) {
                    PowdiMod.LOGGER.warn("[Powdi] GPU culling init failed, using CPU: {}", e.getMessage());
                    gpuCullingSystem = null;
                }
            }

            // GPU timer query for measuring actual GPU render time
            gpuTimer = GpuTimerQuery.getInstance();
            gpuTimer.initialize();

            initialized = true;
            PowdiMod.LOGGER.info("[Powdi] RenderPipelineManager initialized.");
            logStatus();

        } catch (Exception e) {
            initFailures++;
            PowdiMod.LOGGER.error("[Powdi] Initialization failed (attempt {}/{}): {}",
                    initFailures, MAX_INIT_FAILURES, e.getMessage());
            fallbackMode = true;
            retryCountdown = RETRY_DELAY_FRAMES;
            if (initFailures >= MAX_INIT_FAILURES) {
                PowdiMod.LOGGER.error("[Powdi] Max retries reached. Falling back to vanilla permanently.");
            }
            cleanup();
        }
    }

    /**
     * Called once per frame before chunk rendering begins.
     *
     * @param viewProjectionMatrix column-major view-projection matrix (16 floats)
     */
    public void beginFrame(float[] viewProjectionMatrix) {
        // Lazy init: first frame on the render thread where GL is ready
        ensureInitialized();

        // Always run perf monitor so the HUD shows metrics even during init
        if (perfMonitor == null) {
            perfMonitor = PerformanceMonitor.getInstance();
        }
        perfMonitor.beginFrame();

        if (!initialized || fallbackMode) return;

        // Start GPU timer for this frame
        if (gpuTimer != null) gpuTimer.beginFrame();

        net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();
        if (mc.getCameraEntity() == null) return;

        Vec3d cameraPos = mc.getCameraEntity().getPos();

        // Update entity render optimizer frustum planes
        if (entityOptimizer != null) {
            entityOptimizer.beginFrame(viewProjectionMatrix, cameraPos);
        }

        // Update chunk render optimizer (used by ChunkCullingMixin)
        if (chunkOptimizer != null) {
            chunkOptimizer.beginFrame(viewProjectionMatrix, cameraPos);
        }
    }

    /**
     * Drains up to {@link #MAX_UPLOADS_PER_FRAME} completed async chunk build
     * results and uploads their vertex data to the GPU.
     */
    private void drainAsyncResults() {
        if (asyncChunkBuilder == null || gpuChunkUploader == null) return;

        int uploaded = 0;
        AsyncChunkBuilder.ChunkBuildResult result;
        while (uploaded < MAX_UPLOADS_PER_FRAME
                && (result = asyncChunkBuilder.pollResult()) != null) {
            GpuChunkUploader.ChunkSectionKey key = new GpuChunkUploader.ChunkSectionKey(
                    result.getChunkPos(), result.getSectionY());
            gpuChunkUploader.upload(key, result.getVertices(), result.getVertexCount());
            uploaded++;
        }
    }

    /**
     * Called once per frame after all rendering is done.
     * Flushes any pending GPU work.
     */
    public void endFrame() {
        // End GPU timer before snapshotting
        if (initialized && !fallbackMode && gpuTimer != null) {
            gpuTimer.endFrame();
        }

        // Always run perf monitor so HUD stays up even during recovery
        if (perfMonitor != null) perfMonitor.endFrame();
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
        if (gpuChunkUploader != null) {
            try { gpuChunkUploader.cleanup(); } catch (Exception e) {
                PowdiMod.LOGGER.error("[Powdi] Error cleaning up GPU chunk uploader: {}", e.getMessage());
            }
        }
        if (gpuCullingSystem != null) {
            try { gpuCullingSystem.cleanup(); } catch (Exception e) {
                PowdiMod.LOGGER.error("[Powdi] Error cleaning up GPU culling system: {}", e.getMessage());
            }
        }
        if (asyncChunkBuilder != null) {
            try { asyncChunkBuilder.shutdown(); } catch (Exception e) {
                PowdiMod.LOGGER.error("[Powdi] Error shutting down async chunk builder: {}", e.getMessage());
            }
        }
        if (gpuTimer != null) {
            try { gpuTimer.cleanup(); } catch (Exception e) {
                PowdiMod.LOGGER.error("[Powdi] Error cleaning up GPU timer: {}", e.getMessage());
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
    public AsyncChunkBuilder getAsyncChunkBuilder() { return asyncChunkBuilder; }
    public GpuChunkUploader getGpuChunkUploader() { return gpuChunkUploader; }
    public GpuCullingSystem getGpuCullingSystem() { return gpuCullingSystem; }

    public boolean isInitialized() { return initialized; }
    public boolean isFallbackMode() { return fallbackMode && initFailures >= MAX_INIT_FAILURES; }
    public boolean isRecovering() { return fallbackMode && initFailures < MAX_INIT_FAILURES; }

    /** Returns true when Powdi's pipeline is actively running optimizations. */
    public boolean isPowdiActive() { return initialized && !fallbackMode; }
    public PerformanceMonitor getPerformanceMonitor() { return perfMonitor; }

    // ---- Internal helpers ----

    private void logStatus() {
        PowdiConfig cfg = PowdiConfig.getInstance();
        PowdiMod.LOGGER.info("[Powdi] Pipeline status:");
        PowdiMod.LOGGER.info("[Powdi]   Chunk Culling:         {}", cfg.isEnableChunkOptimization() && chunkOptimizer != null ? "ON" : "OFF");
        PowdiMod.LOGGER.info("[Powdi]   Entity Culling:        {}", cfg.isEnableEntityOptimization() && entityOptimizer != null ? "ON" : "OFF");
        PowdiMod.LOGGER.info("[Powdi]   Render Dist. Opt.:     {}", cfg.isRenderDistanceOptimization() ? "ON" : "OFF");
        PowdiMod.LOGGER.info("[Powdi]   GPU Compute Culling:   {}", gpuCullingSystem != null && gpuCullingSystem.isAvailable() ? "ON" : "OFF");
    }
}
