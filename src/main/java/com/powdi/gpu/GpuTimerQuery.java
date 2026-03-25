package com.powdi.gpu;

import com.powdi.PowdiMod;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL33;

/**
 * Measures actual GPU rendering time per frame using OpenGL timer queries.
 * Requires GL_ARB_timer_query (core since GL 3.3).
 *
 * <p>Uses double-buffered queries to avoid pipeline stalls:
 * frame N reads the result from frame N-2 while frame N-1's query is pending.
 */
@Environment(EnvType.CLIENT)
public class GpuTimerQuery {

    private static GpuTimerQuery instance;

    private static final int QUERY_COUNT = 3; // triple-buffered
    private final int[] queryIds = new int[QUERY_COUNT];
    private int writeIndex = 0;
    private int readIndex = 0;
    private int frameCount = 0;

    private boolean supported = false;
    private boolean initialized = false;

    /** Smoothed GPU time in milliseconds. */
    private double gpuTimeMs = 0;
    private static final double SMOOTH = 0.1;

    private GpuTimerQuery() {}

    public static GpuTimerQuery getInstance() {
        if (instance == null) {
            instance = new GpuTimerQuery();
        }
        return instance;
    }

    /**
     * Initializes timer queries. Must be called on the render thread with GL context.
     */
    public void initialize() {
        if (initialized) return;
        try {
            supported = GL.getCapabilities().GL_ARB_timer_query;
            if (!supported) {
                PowdiMod.LOGGER.info("[Powdi] GPU timer queries not supported (GL_ARB_timer_query missing).");
                initialized = true;
                return;
            }

            for (int i = 0; i < QUERY_COUNT; i++) {
                queryIds[i] = GL15.glGenQueries();
            }
            initialized = true;
            PowdiMod.LOGGER.info("[Powdi] GPU timer queries initialized.");
        } catch (Exception e) {
            PowdiMod.LOGGER.warn("[Powdi] Failed to init GPU timer queries: {}", e.getMessage());
            supported = false;
            initialized = true;
        }
    }

    /** Call at the start of the render pass to begin timing GPU work. */
    public void beginFrame() {
        if (!supported) return;
        try {
            GL33.glBeginQuery(GL33.GL_TIME_ELAPSED, queryIds[writeIndex]);
        } catch (Exception e) {
            supported = false;
        }
    }

    /** Call at the end of the render pass to stop timing and read old results. */
    public void endFrame() {
        if (!supported) return;
        try {
            GL33.glEndQuery(GL33.GL_TIME_ELAPSED);

            // Read result from oldest query (if enough frames have elapsed)
            if (frameCount >= QUERY_COUNT) {
                int available = GL15.glGetQueryObjecti(queryIds[readIndex], GL15.GL_QUERY_RESULT_AVAILABLE);
                if (available != 0) {
                    long nanos = GL33.glGetQueryObjecti64(queryIds[readIndex], GL15.GL_QUERY_RESULT);
                    double rawMs = nanos / 1_000_000.0;
                    if (gpuTimeMs <= 0) {
                        gpuTimeMs = rawMs;
                    } else {
                        gpuTimeMs = gpuTimeMs * (1 - SMOOTH) + rawMs * SMOOTH;
                    }
                    readIndex = (readIndex + 1) % QUERY_COUNT;
                }
            }

            writeIndex = (writeIndex + 1) % QUERY_COUNT;
            frameCount++;
        } catch (Exception e) {
            supported = false;
        }
    }

    /** Returns smoothed GPU render time in milliseconds. */
    public double getGpuTimeMs() {
        return gpuTimeMs;
    }

    public boolean isSupported() {
        return supported;
    }

    /** Cleans up query objects. */
    public void cleanup() {
        if (!initialized) return;
        for (int i = 0; i < QUERY_COUNT; i++) {
            if (queryIds[i] > 0) {
                GL15.glDeleteQueries(queryIds[i]);
                queryIds[i] = 0;
            }
        }
        initialized = false;
    }
}
