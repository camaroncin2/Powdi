package com.powdi.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.powdi.PowdiMod;
import com.powdi.config.PowdiConfig;
import com.powdi.gpu.GpuMemoryManager;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;

import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * GPU batch renderer that groups similar draw calls to reduce CPU→GPU overhead.
 *
 * <p>Instead of issuing one draw call per chunk section or geometry piece,
 * this renderer accumulates draw requests into a single large VBO upload and
 * then dispatches them in one (or a small number of) draw calls using hardware
 * instancing when available.
 */
@Environment(EnvType.CLIENT)
public class GpuBatchRenderer {

    private static GpuBatchRenderer instance;

    /** VAO used for batch rendering. */
    private int vao = -1;

    /** VBO that holds batched vertex data. */
    private int vbo = -1;

    /** Shader program used for batch rendering. */
    private int shaderProgram = -1;

    /** Pending draw requests accumulated this frame. */
    private final List<DrawRequest> pendingRequests = new ArrayList<>();

    private boolean initialized = false;
    private boolean instancingAvailable = false;

    private GpuBatchRenderer() {}

    public static GpuBatchRenderer getInstance() {
        if (instance == null) {
            instance = new GpuBatchRenderer();
        }
        return instance;
    }

    /**
     * Initialises VAO/VBO resources.
     * Must be called from the render thread.
     *
     * @param instancingAvailable whether the GPU supports hardware instancing
     */
    public void initialize(boolean instancingAvailable) {
        if (initialized) return;
        RenderSystem.assertOnRenderThread();

        this.instancingAvailable = instancingAvailable;

        vao = GL30.glGenVertexArrays();
        int bufferSize = PowdiConfig.getInstance().getMaxBatchSize() * 32 * Float.BYTES;
        vbo = GpuMemoryManager.getInstance().acquireBuffer(bufferSize);

        GL30.glBindVertexArray(vao);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);

        // Position attribute (location 0): 3 floats
        GL20.glVertexAttribPointer(0, 3, GL11.GL_FLOAT, false, 8 * Float.BYTES, 0);
        GL20.glEnableVertexAttribArray(0);

        // UV attribute (location 1): 2 floats
        GL20.glVertexAttribPointer(1, 2, GL11.GL_FLOAT, false, 8 * Float.BYTES, 3 * Float.BYTES);
        GL20.glEnableVertexAttribArray(1);

        // Normal attribute (location 2): 3 floats
        GL20.glVertexAttribPointer(2, 3, GL11.GL_FLOAT, false, 8 * Float.BYTES, 5 * Float.BYTES);
        GL20.glEnableVertexAttribArray(2);

        GL30.glBindVertexArray(0);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);

        initialized = true;
        PowdiMod.LOGGER.info("[Powdi] GpuBatchRenderer initialized (instancing={})", instancingAvailable);
    }

    /**
     * Adds a geometry piece to the current frame's batch.
     *
     * @param vertices flat float array: [x, y, z, u, v, nx, ny, nz] per vertex
     * @param count    number of vertices
     */
    public void addToBatch(float[] vertices, int count) {
        if (!initialized || !PowdiConfig.getInstance().isEnableGpuBatching()) return;
        if (pendingRequests.size() >= PowdiConfig.getInstance().getMaxBatchSize()) {
            flush();
        }
        pendingRequests.add(new DrawRequest(vertices, count));
    }

    /**
     * Uploads all pending geometry to the GPU and issues draw calls.
     * Should be called once per frame after all geometry has been submitted.
     */
    public void flush() {
        if (!initialized || pendingRequests.isEmpty()) return;
        RenderSystem.assertOnRenderThread();

        // Calculate total vertex count
        int totalVertices = pendingRequests.stream().mapToInt(r -> r.count).sum();
        if (totalVertices == 0) {
            pendingRequests.clear();
            return;
        }

        // Combine all geometry into one float array
        float[] combined = new float[totalVertices * 8];
        int offset = 0;
        for (DrawRequest req : pendingRequests) {
            System.arraycopy(req.vertices, 0, combined, offset, req.count * 8);
            offset += req.count * 8;
        }

        // Upload to GPU
        GL30.glBindVertexArray(vao);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
        GL15.glBufferSubData(GL15.GL_ARRAY_BUFFER, 0, combined);

        // Single draw call for all batched geometry
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, totalVertices);

        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
        GL30.glBindVertexArray(0);

        // Report stats to performance monitor
        PerformanceMonitor perf = PerformanceMonitor.getInstance();
        perf.addBatchedDrawCalls(pendingRequests.size());
        perf.addVerticesSubmitted(totalVertices);

        pendingRequests.clear();
    }

    /**
     * Releases all GPU resources.
     * Must be called from the render thread when the renderer is no longer needed.
     */
    public void cleanup() {
        if (!initialized) return;
        RenderSystem.assertOnRenderThread();

        GL30.glDeleteVertexArrays(vao);
        // Return VBO to pool instead of deleting immediately
        int bufferSize = PowdiConfig.getInstance().getMaxBatchSize() * 32 * Float.BYTES;
        GpuMemoryManager.getInstance().releaseBuffer(vbo, bufferSize);

        vao = -1;
        vbo = -1;
        initialized = false;
    }

    public boolean isInitialized() { return initialized; }

    // ---- Inner types ----

    private static final class DrawRequest {
        final float[] vertices;
        final int count;

        DrawRequest(float[] vertices, int count) {
            this.vertices = vertices;
            this.count = count;
        }
    }
}
