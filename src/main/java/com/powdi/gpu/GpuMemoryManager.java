package com.powdi.gpu;

import com.powdi.PowdiMod;
import com.powdi.config.PowdiConfig;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/**
 * Manages GPU memory allocation, buffer pools and cleanup.
 *
 * <p>Maintains a pool of reusable VBOs so that per-frame allocations are
 * minimised.  Buffers are returned to the pool rather than deleted and can
 * be re-used by the next frame.
 */
@Environment(EnvType.CLIENT)
public class GpuMemoryManager {

    private static GpuMemoryManager instance;

    /** Pooled VBO ids keyed by their byte capacity. */
    private final Map<Integer, Deque<Integer>> bufferPool = new HashMap<>();

    /** Total allocated GPU memory tracked locally (bytes). */
    private long allocatedBytes = 0;

    private GpuMemoryManager() {}

    public static GpuMemoryManager getInstance() {
        if (instance == null) {
            instance = new GpuMemoryManager();
        }
        return instance;
    }

    /**
     * Acquires a VBO of at least {@code sizeBytes} from the pool,
     * or allocates a new one if none is available.
     *
     * @param sizeBytes minimum buffer size in bytes
     * @return OpenGL VBO id
     */
    public int acquireBuffer(int sizeBytes) {
        Deque<Integer> pool = bufferPool.get(sizeBytes);
        if (pool != null && !pool.isEmpty()) {
            return pool.pop();
        }

        int vbo = GL15.glGenBuffers();
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
        GL15.glBufferData(GL15.GL_ARRAY_BUFFER, sizeBytes, GL15.GL_DYNAMIC_DRAW);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);

        allocatedBytes += sizeBytes;
        checkMemoryLimit();

        return vbo;
    }

    /**
     * Returns a VBO to the pool so it can be reused.
     *
     * @param vboId     the VBO to return
     * @param sizeBytes the size the buffer was allocated with
     */
    public void releaseBuffer(int vboId, int sizeBytes) {
        bufferPool.computeIfAbsent(sizeBytes, k -> new ArrayDeque<>()).push(vboId);
    }

    /**
     * Forcibly deletes a VBO and removes it from tracking.
     *
     * @param vboId     the VBO to delete
     * @param sizeBytes the size of the buffer (for accounting)
     */
    public void deleteBuffer(int vboId, int sizeBytes) {
        GL15.glDeleteBuffers(vboId);
        allocatedBytes = Math.max(0, allocatedBytes - sizeBytes);
    }

    /**
     * Deletes all pooled buffers and resets accounting.
     * Should be called when the GL context is about to be destroyed.
     */
    public void cleanup() {
        for (Map.Entry<Integer, Deque<Integer>> entry : bufferPool.entrySet()) {
            int size = entry.getKey();
            for (int vbo : entry.getValue()) {
                GL15.glDeleteBuffers(vbo);
                allocatedBytes = Math.max(0, allocatedBytes - size);
            }
        }
        bufferPool.clear();
        PowdiMod.LOGGER.info("[Powdi] GpuMemoryManager cleaned up. Remaining tracked bytes: {}", allocatedBytes);
    }

    /**
     * Logs a warning if tracked usage exceeds the configured limit.
     */
    private void checkMemoryLimit() {
        long limitBytes = (long) PowdiConfig.getInstance().getGpuMemoryLimit() * 1024 * 1024;
        if (allocatedBytes > limitBytes) {
            PowdiMod.LOGGER.warn("[Powdi] GPU memory usage ({} MB) exceeds configured limit ({} MB). " +
                            "Consider reducing maxBatchSize or gpuMemoryLimit.",
                    allocatedBytes / (1024 * 1024),
                    PowdiConfig.getInstance().getGpuMemoryLimit());
        }
    }

    public long getAllocatedBytes() {
        return allocatedBytes;
    }
}
