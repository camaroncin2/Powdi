package com.powdi.render;

import com.powdi.PowdiMod;
import com.powdi.gpu.GpuCapabilities;
import com.powdi.gpu.GpuMemoryManager;
import com.powdi.gpu.GpuTimerQuery;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;

import java.lang.management.ManagementFactory;

/**
 * Tracks per-frame rendering performance metrics.
 *
 * <p>Covers: FPS, frame time, CPU %, GPU time, chunk/entity culling stats,
 * near-section GPU offload stats, render layer breakdown, and VRAM.
 */
@Environment(EnvType.CLIENT)
public class PerformanceMonitor {

    private static PerformanceMonitor instance;

    // ---- Frame-time / FPS ----
    private long frameStartNanos;
    private double frameTimeMs;
    private double fps;
    private double avgFrameTimeMs;
    private static final double SMOOTH = 0.12;

    // ---- CPU usage ----
    private com.sun.management.OperatingSystemMXBean osMxBean;
    private double cpuLoad;          // process CPU load (0.0 - 1.0)
    private double smoothedCpuLoad;
    private long lastCpuSampleNanos;
    private static final long CPU_SAMPLE_INTERVAL_NS = 500_000_000L; // 0.5s

    // ---- Per-frame counters (reset every frame) ----
    private int chunksRendered;
    private int chunksCulled;
    private int entitiesRendered;
    private int entitiesCulled;
    private int nearSections;

    // ---- CPU-side timing (nanoseconds spent in Powdi code this frame) ----
    private long cpuCullingNanos;

    // ---- Render layer tracking ----
    private int solidLayerSections;
    private int cutoutLayerSections;
    private int translucentLayerSections;

    // ---- LOD / draw call optimization tracking ----
    private int lodSkippedSections;
    private int totalDrawCalls;
    private int snapLodSkippedSections;
    private int snapTotalDrawCalls;
    private boolean debugMode = false;
    private boolean snapGpuCullingActive;

    // ---- Snapshot values (what the HUD reads) ----
    private double snapFps;
    private double snapFrameTimeMs;
    private double snapGpuTimeMs;
    private double snapCpuPercent;
    private int snapChunksRendered;
    private int snapChunksCulled;
    private int snapEntitiesRendered;
    private int snapEntitiesCulled;
    private int snapNearSections;
    private long snapGpuMemoryBytes;
    private boolean snapGpuActive;
    private double snapCpuCullingMs;
    private int snapSolidLayerSections;
    private int snapCutoutLayerSections;
    private int snapTranslucentLayerSections;

    // ---- Temp logging ----
    private boolean tempLogging = true;
    private int logFrameCounter = 0;
    private static final int LOG_EVERY_N_FRAMES = 200; // ~3 seconds at 60 FPS (testing)

    // ---- Visibility toggle ----
    private boolean visible = false;

    private PerformanceMonitor() {
        try {
            osMxBean = (com.sun.management.OperatingSystemMXBean)
                    ManagementFactory.getOperatingSystemMXBean();
        } catch (Exception e) {
            PowdiMod.LOGGER.warn("[Powdi] Could not get OperatingSystemMXBean for CPU metrics");
            osMxBean = null;
        }
    }

    public static PerformanceMonitor getInstance() {
        if (instance == null) {
            instance = new PerformanceMonitor();
        }
        return instance;
    }

    // ---- Frame lifecycle ----

    public void beginFrame() {
        frameStartNanos = System.nanoTime();
        chunksRendered = 0;
        chunksCulled = 0;
        entitiesRendered = 0;
        entitiesCulled = 0;
        nearSections = 0;
        cpuCullingNanos = 0;
        solidLayerSections = 0;
        cutoutLayerSections = 0;
        translucentLayerSections = 0;
        lodSkippedSections = 0;
        totalDrawCalls = 0;
    }

    public void endFrame() {
        long now = System.nanoTime();
        long elapsed = now - frameStartNanos;
        frameTimeMs = elapsed / 1_000_000.0;

        if (avgFrameTimeMs <= 0) {
            avgFrameTimeMs = frameTimeMs;
        } else {
            avgFrameTimeMs = avgFrameTimeMs * (1 - SMOOTH) + frameTimeMs * SMOOTH;
        }
        fps = avgFrameTimeMs > 0 ? 1000.0 / avgFrameTimeMs : 0;

        // CPU usage sampling (throttled)
        if (osMxBean != null && (now - lastCpuSampleNanos) > CPU_SAMPLE_INTERVAL_NS) {
            cpuLoad = osMxBean.getProcessCpuLoad();
            if (cpuLoad < 0) cpuLoad = 0;
            if (smoothedCpuLoad <= 0) {
                smoothedCpuLoad = cpuLoad;
            } else {
                smoothedCpuLoad = smoothedCpuLoad * 0.7 + cpuLoad * 0.3;
            }
            lastCpuSampleNanos = now;
        }

        // Snapshots
        snapFps = fps;
        snapFrameTimeMs = avgFrameTimeMs;
        snapCpuPercent = smoothedCpuLoad * 100.0;
        snapChunksRendered = chunksRendered;
        snapChunksCulled = chunksCulled;
        snapEntitiesRendered = entitiesRendered;
        snapEntitiesCulled = entitiesCulled;
        snapNearSections = nearSections;
        snapGpuMemoryBytes = GpuMemoryManager.getInstance().getAllocatedBytes();
        // Powdi is "active" when the pipeline is initialized and running
        // (not just when culling happens — the optimizations are always working)
        RenderPipelineManager pipeline = RenderPipelineManager.getInstance();
        snapGpuActive = pipeline.isPowdiActive();
        snapCpuCullingMs = cpuCullingNanos / 1_000_000.0;
        snapSolidLayerSections = solidLayerSections;
        snapCutoutLayerSections = cutoutLayerSections;
        snapTranslucentLayerSections = translucentLayerSections;
        snapLodSkippedSections = lodSkippedSections;
        snapTotalDrawCalls = totalDrawCalls;
        snapGpuCullingActive = ChunkCullingState.frameUsedGpuCulling;

        // GPU timer
        GpuTimerQuery gpuTimer = GpuTimerQuery.getInstance();
        snapGpuTimeMs = gpuTimer.isSupported() ? gpuTimer.getGpuTimeMs() : -1;

        // Temporary logging
        if (tempLogging) {
            logFrameCounter++;
            if (logFrameCounter >= LOG_EVERY_N_FRAMES) {
                logFrameCounter = 0;
                logDetailedStats();
            }
        }
    }

    private void logDetailedStats() {
        int total = snapChunksRendered + snapChunksCulled;
        double cullPct = total > 0 ? (snapChunksCulled * 100.0 / total) : 0;
        int farSolidOnly = snapChunksRendered - snapNearSections;

        PowdiMod.LOGGER.info("[Powdi/Stats] === Frame Report ===");
        PowdiMod.LOGGER.info("[Powdi/Stats] FPS: {} | Frame: {}ms | CPU: {}% | GPU: {}ms",
                String.format("%.0f", snapFps), String.format("%.1f", snapFrameTimeMs),
                String.format("%.1f", snapCpuPercent),
                snapGpuTimeMs >= 0 ? String.format("%.1f", snapGpuTimeMs) : "N/A");
        PowdiMod.LOGGER.info("[Powdi/Stats] Sections total: {} | rendered: {} | culled: {} ({}%)",
                total, snapChunksRendered, snapChunksCulled, String.format("%.0f", cullPct));
        PowdiMod.LOGGER.info("[Powdi/Stats] GPU Offload: near(detail): {} | far(solid-only): {} | draw calls saved: ~{}",
                snapNearSections, farSolidOnly, farSolidOnly * 2 + snapChunksCulled * 3);
        PowdiMod.LOGGER.info("[Powdi/Stats] Render layers: solid={} cutout={} translucent={}",
                snapSolidLayerSections, snapCutoutLayerSections, snapTranslucentLayerSections);
        PowdiMod.LOGGER.info("[Powdi/Stats] Entities: {} rendered / {} culled",
                snapEntitiesRendered, snapEntitiesCulled);
        PowdiMod.LOGGER.info("[Powdi/Stats] CPU culling time: {}ms | VRAM tracked: {} KB",
                String.format("%.2f", snapCpuCullingMs), snapGpuMemoryBytes / 1024);
        PowdiMod.LOGGER.info("[Powdi/Stats] ========================");
    }

    // ---- Increment helpers ----

    public void addChunksRendered(int n) { chunksRendered += n; }
    public void addChunksCulled(int n)   { chunksCulled += n; }
    public void addEntitiesRendered(int n) { entitiesRendered += n; }
    public void addEntitiesCulled(int n)   { entitiesCulled += n; }
    public void setNearSections(int n) { nearSections = n; }
    public void addCpuCullingNanos(long nanos) { cpuCullingNanos += nanos; }
    public void setSolidLayerSections(int n) { solidLayerSections = n; }
    public void setCutoutLayerSections(int n) { cutoutLayerSections = n; }
    public void setTranslucentLayerSections(int n) { translucentLayerSections = n; }
    public void addLodSkipped(int n) { lodSkippedSections += n; }
    public void addTotalDrawCalls(int n) { totalDrawCalls += n; }
    // Legacy methods used by unused GPU subsystems (DrawCallReducer, GpuBatchRenderer, GpuChunkUploader)
    public void addBatchedDrawCalls(int n) { }
    public void addIndirectDrawCommands(int n) { }
    public void addVerticesSubmitted(int n) { }

    // ---- Toggle / query ----

    public void toggleVisible() { visible = !visible; }
    public boolean isVisible()  { return visible; }
    public void setVisible(boolean v) { visible = v; }
    public void setTempLogging(boolean v) { tempLogging = v; }
    public boolean isTempLogging() { return tempLogging; }
    public void toggleDebugMode() { debugMode = !debugMode; }
    public boolean isDebugMode() { return debugMode; }
    public void setDebugMode(boolean v) { debugMode = v; }

    // ---- Snapshot getters ----

    public double getSnapFps()              { return snapFps; }
    public double getSnapFrameTimeMs()      { return snapFrameTimeMs; }
    public double getSnapGpuTimeMs()        { return snapGpuTimeMs; }
    public double getSnapCpuPercent()       { return snapCpuPercent; }
    public int getSnapChunksRendered()      { return snapChunksRendered; }
    public int getSnapChunksCulled()        { return snapChunksCulled; }
    public int getSnapEntitiesRendered()    { return snapEntitiesRendered; }
    public int getSnapEntitiesCulled()      { return snapEntitiesCulled; }
    public int getSnapNearSections()        { return snapNearSections; }
    public long getSnapGpuMemoryBytes()     { return snapGpuMemoryBytes; }
    public boolean isGpuActive()            { return snapGpuActive; }
    public double getSnapCpuCullingMs()     { return snapCpuCullingMs; }
    public int getSnapSolidLayerSections()  { return snapSolidLayerSections; }
    public int getSnapCutoutLayerSections() { return snapCutoutLayerSections; }
    public int getSnapTranslucentLayerSections() { return snapTranslucentLayerSections; }
    public int getSnapLodSkippedSections() { return snapLodSkippedSections; }
    public int getSnapTotalDrawCalls() { return snapTotalDrawCalls; }
    public boolean isGpuCullingActive() { return snapGpuCullingActive; }
}
