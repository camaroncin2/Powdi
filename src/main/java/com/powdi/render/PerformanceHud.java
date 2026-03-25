package com.powdi.render;

import com.powdi.gpu.GpuCapabilities;
import com.powdi.gpu.GpuTimerQuery;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

/**
 * Draws a comprehensive on-screen overlay showing all Powdi performance metrics.
 * Toggled with F4.
 */
@Environment(EnvType.CLIENT)
public class PerformanceHud {

    private static final int PADDING = 4;
    private static final int LINE_HEIGHT = 10;
    private static final int BG_COLOR = 0xAA000000;
    private static final int TEXT_COLOR = 0xFFFFFFFF;
    private static final int GOOD_COLOR = 0xFF55FF55;
    private static final int WARN_COLOR = 0xFFFFFF55;
    private static final int BAD_COLOR  = 0xFFFF5555;
    private static final int TITLE_COLOR = 0xFF55FFFF;
    private static final int HEADER_COLOR = 0xFFFFAA00;
    private static final int LABEL_COLOR = 0xFFAAAAAA;

    private PerformanceHud() {}

    public static void render(DrawContext context, float tickDelta) {
        PerformanceMonitor mon = PerformanceMonitor.getInstance();
        if (!mon.isVisible()) return;

        MinecraftClient mc = MinecraftClient.getInstance();
        TextRenderer font = mc.textRenderer;

        int x = PADDING + 2;
        int y = PADDING + 2;

        String[] lines = buildLines(mon);

        int maxWidth = 0;
        for (String line : lines) {
            int w = font.getWidth(line);
            if (w > maxWidth) maxWidth = w;
        }
        int bgWidth = maxWidth + PADDING * 2 + 4;
        int bgHeight = lines.length * LINE_HEIGHT + PADDING * 2 + 2;

        context.fill(PADDING, PADDING, PADDING + bgWidth, PADDING + bgHeight, BG_COLOR);

        for (int i = 0; i < lines.length; i++) {
            int color = getLineColor(i, lines[i], mon);
            context.drawText(font, lines[i], x, y, color, true);
            y += LINE_HEIGHT;
        }
    }

    private static String[] buildLines(PerformanceMonitor mon) {
        GpuCapabilities caps = GpuCapabilities.getInstance();
        RenderPipelineManager pipeline = RenderPipelineManager.getInstance();

        double fps = mon.getSnapFps();
        double frameMs = mon.getSnapFrameTimeMs();
        double gpuMs = mon.getSnapGpuTimeMs();
        double cpuPct = mon.getSnapCpuPercent();

        String status;
        if (pipeline.isFallbackMode()) {
            status = "FALLBACK (vanilla)";
        } else if (pipeline.isRecovering()) {
            status = "RECOVERING...";
        } else if (pipeline.isPowdiActive()) {
            status = "ACTIVE";
        } else {
            status = "STARTING...";
        }

        String cullingMode = mon.isGpuCullingActive() ? "GPU Compute" : "CPU";

        String vendor = caps.isDetected() ? caps.getVendor().name() : "?";
        String glVer  = caps.isDetected() ? caps.getOpenGlVersion() : "?";
        int vramMb = caps.isDetected() ? caps.getAvailableMemoryMb() : -1;

        int rendered = mon.getSnapChunksRendered();
        int culled = mon.getSnapChunksCulled();
        int total = rendered + culled;
        double cullPct = total > 0 ? (culled * 100.0 / total) : 0;

        int lodSkipped = mon.getSnapLodSkippedSections();
        int totalDraws = mon.getSnapTotalDrawCalls();

        int entRendered = mon.getSnapEntitiesRendered();
        int entCulled = mon.getSnapEntitiesCulled();
        int entTotal = entRendered + entCulled;
        double entCullPct = entTotal > 0 ? (entCulled * 100.0 / entTotal) : 0;

        int solidL = mon.getSnapSolidLayerSections();
        int cutoutL = mon.getSnapCutoutLayerSections();
        int transL = mon.getSnapTranslucentLayerSections();

        String gpuTimeStr = gpuMs >= 0 ? String.format("%.1f ms", gpuMs) : "N/A";

        // Determine workload split
        double cpuFrameMs = frameMs;
        String cpuLoadStr;
        if (cpuPct > 0) {
            cpuLoadStr = String.format("%.0f%%", cpuPct);
        } else {
            cpuLoadStr = "measuring...";
        }

        return new String[] {
            "=== Powdi Performance Monitor ===",
            "",
            "-- Timing --",
            String.format("FPS: %.0f  |  Frame: %.1f ms", fps, frameMs),
            String.format("CPU (process): %s  |  GPU render: %s", cpuLoadStr, gpuTimeStr),
            String.format("Culling: %s (%.2f ms)", cullingMode, mon.getSnapCpuCullingMs()),
            "",
            "-- Hardware --",
            String.format("GPU: %s | GL %s", vendor, glVer),
            vramMb > 0 ? String.format("VRAM available: %d MB", vramMb) : "VRAM: unknown",
            String.format("Powdi status: %s", status),
            "",
            "-- GPU-Driven Pipeline (Nvidium-style) --",
            String.format("Culling: %s | Sorted: front-to-back", cullingMode),
            String.format("LOD tiers: solid=100%% cutoutMip=70%% cutout=65%% trans=55%%"),
            String.format("Total GPU draws: %d | Vanilla would be: ~%d",
                    totalDraws, (rendered * 3)),
            String.format("LOD savings: %d sections skipped | Draw reduction: %.0f%%",
                    lodSkipped,
                    rendered * 3 > 0 ? (1.0 - (double)totalDraws / (rendered * 3)) * 100 : 0),
            "",
            "-- Chunk Sections --",
            String.format("Total: %d | Rendered: %d | Culled: %d (%.0f%%)", total, rendered, culled, cullPct),
            "",
            "-- Render Layers --",
            String.format("Solid: %d | Cutout: %d | Translucent: %d", solidL, cutoutL, transL),
            "",
            "-- Entities --",
            String.format("Rendered: %d | Culled: %d (%.0f%%)", entRendered, entCulled, entCullPct),
            "",
            mon.isTempLogging() ? "[LOGGING: ON - check logs/latest.log]" : "[LOGGING: OFF]",
            "Press F4 to hide"
        };
    }

    private static int getLineColor(int idx, String line, PerformanceMonitor mon) {
        if (line.startsWith("===")) return TITLE_COLOR;
        if (line.startsWith("--")) return HEADER_COLOR;
        if (line.isEmpty()) return TEXT_COLOR;

        // FPS line
        if (line.startsWith("FPS:")) {
            double fps = mon.getSnapFps();
            if (fps >= 60) return GOOD_COLOR;
            if (fps >= 30) return WARN_COLOR;
            return BAD_COLOR;
        }

        // CPU/GPU timing
        if (line.startsWith("CPU (process):") || line.startsWith("Culling:")) return TEXT_COLOR;

        // Status
        if (line.startsWith("Powdi status:")) {
            if (line.contains("ACTIVE") && !line.contains("INACTIVE")) return GOOD_COLOR;
            if (line.contains("STARTING") || line.contains("RECOVERING")) return WARN_COLOR;
            return BAD_COLOR;
        }

        // Draw calls / LOD
        if (line.startsWith("Draw calls") || line.startsWith("LOD savings") || line.startsWith("Total GPU draws")) return GOOD_COLOR;

        // Logging status
        if (line.startsWith("[LOGGING:")) {
            return line.contains("ON") ? WARN_COLOR : LABEL_COLOR;
        }

        // Footer
        if (line.startsWith("Press")) return LABEL_COLOR;

        // Workload split lines
        if (line.startsWith("CPU:") || line.startsWith("GPU:")) return TEXT_COLOR;

        return TEXT_COLOR;
    }
}
