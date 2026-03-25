package com.powdi.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.powdi.PowdiMod;
import com.powdi.gpu.GpuMemoryManager;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.util.math.ChunkPos;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages per-chunk-section GPU buffers (VAO/VBO) so that chunk rendering is
 * done entirely by the graphics card.
 *
 * <p>Work-flow:
 * <ol>
 *   <li>Worker threads in {@link AsyncChunkBuilder} produce vertex data on the
 *       CPU (off the main thread).</li>
 *   <li>The render thread calls {@link #upload(ChunkSectionKey, float[], int)}
 *       to push that data into a dedicated VBO for each chunk section.</li>
 *   <li>During frame rendering, {@link #renderAll()} issues one draw call per
 *       uploaded section, keeping the GPU busy while the CPU is free to run
 *       game logic.</li>
 * </ol>
 *
 * <p>Sections that are rebuilt simply have their VBO re-uploaded; sections that
 * are unloaded have their buffers returned to the {@link GpuMemoryManager} pool.
 */
@Environment(EnvType.CLIENT)
public class GpuChunkUploader {

    private static GpuChunkUploader instance;

    /** Vertex format: [x, y, z, u, v, nx, ny, nz] → 8 floats per vertex. */
    private static final int FLOATS_PER_VERTEX = 8;
    private static final int BYTES_PER_VERTEX = FLOATS_PER_VERTEX * Float.BYTES;

    /** Maximum vertices per section upload (guard against corrupt data). */
    private static final int MAX_VERTICES = 65536;

    /** Per-section GPU buffers keyed by (chunkPos + sectionY). */
    private final Map<ChunkSectionKey, SectionBuffer> sections = new ConcurrentHashMap<>();

    private boolean initialized = false;

    private GpuChunkUploader() {}

    public static GpuChunkUploader getInstance() {
        if (instance == null) {
            instance = new GpuChunkUploader();
        }
        return instance;
    }

    /** Called once to mark the uploader as ready. */
    public void initialize() {
        if (initialized) return;
        initialized = true;
        PowdiMod.LOGGER.info("[Powdi] GpuChunkUploader initialized.");
    }

    /**
     * Uploads vertex data for a specific chunk section to the GPU.
     * Must be called from the render thread.
     *
     * @param key         identifies the chunk section
     * @param vertices    flat vertex array (8 floats per vertex)
     * @param vertexCount number of vertices
     */
    public void upload(ChunkSectionKey key, float[] vertices, int vertexCount) {
        if (!initialized) return;
        if (vertices == null || vertexCount <= 0) {
            remove(key);
            return;
        }
        if (vertexCount > MAX_VERTICES) {
            PowdiMod.LOGGER.warn("[Powdi] Section {} vertex count {} exceeds limit, clamping.",
                    key, MAX_VERTICES);
            vertexCount = MAX_VERTICES;
        }

        RenderSystem.assertOnRenderThread();

        SectionBuffer buf = sections.get(key);
        int requiredBytes = vertexCount * BYTES_PER_VERTEX;

        if (buf == null) {
            // Allocate new VAO + VBO
            int vao = GL30.glGenVertexArrays();
            int vbo = GpuMemoryManager.getInstance().acquireBuffer(requiredBytes);
            setupVertexAttributes(vao, vbo);
            buf = new SectionBuffer(vao, vbo, requiredBytes);
            sections.put(key, buf);
        } else if (buf.capacityBytes < requiredBytes) {
            // VBO too small — return old one and allocate bigger
            GpuMemoryManager.getInstance().releaseBuffer(buf.vbo, buf.capacityBytes);
            int vbo = GpuMemoryManager.getInstance().acquireBuffer(requiredBytes);
            setupVertexAttributes(buf.vao, vbo);
            buf.vbo = vbo;
            buf.capacityBytes = requiredBytes;
        }

        // Sub-upload vertex data
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, buf.vbo);
        GL15.glBufferSubData(GL15.GL_ARRAY_BUFFER, 0,
                java.util.Arrays.copyOf(vertices, vertexCount * FLOATS_PER_VERTEX));
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);

        buf.vertexCount = vertexCount;

        PerformanceMonitor.getInstance().addVerticesSubmitted(vertexCount);
    }

    /**
     * Removes and frees GPU resources for a chunk section.
     * Must be called from the render thread.
     */
    public void remove(ChunkSectionKey key) {
        SectionBuffer buf = sections.remove(key);
        if (buf != null) {
            RenderSystem.assertOnRenderThread();
            GL30.glDeleteVertexArrays(buf.vao);
            GpuMemoryManager.getInstance().releaseBuffer(buf.vbo, buf.capacityBytes);
        }
    }

    /**
     * Renders all uploaded chunk sections.  Each section is a single
     * {@code glDrawArrays} call; the GPU handles all the vertex processing.
     *
     * @return the number of sections drawn
     */
    public int renderAll() {
        if (!initialized || sections.isEmpty()) return 0;
        RenderSystem.assertOnRenderThread();

        int drawn = 0;
        for (SectionBuffer buf : sections.values()) {
            if (buf.vertexCount <= 0) continue;
            GL30.glBindVertexArray(buf.vao);
            GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, buf.vertexCount);
            drawn++;
        }
        GL30.glBindVertexArray(0);

        PerformanceMonitor.getInstance().addBatchedDrawCalls(drawn);
        return drawn;
    }

    /**
     * Frees all GPU resources.  Called when the world is unloaded or the
     * render context is destroyed.
     */
    public void cleanup() {
        RenderSystem.assertOnRenderThread();
        for (Map.Entry<ChunkSectionKey, SectionBuffer> entry : sections.entrySet()) {
            SectionBuffer buf = entry.getValue();
            GL30.glDeleteVertexArrays(buf.vao);
            GpuMemoryManager.getInstance().releaseBuffer(buf.vbo, buf.capacityBytes);
        }
        sections.clear();
        initialized = false;
        PowdiMod.LOGGER.info("[Powdi] GpuChunkUploader cleaned up ({} sections freed).", sections.size());
    }

    /** Returns how many chunk sections are currently stored on the GPU. */
    public int getSectionCount() {
        return sections.size();
    }

    // ---- Helpers ----

    private void setupVertexAttributes(int vao, int vbo) {
        GL30.glBindVertexArray(vao);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);

        // Position (location 0): 3 floats
        GL20.glVertexAttribPointer(0, 3, GL11.GL_FLOAT, false, BYTES_PER_VERTEX, 0);
        GL20.glEnableVertexAttribArray(0);

        // UV (location 1): 2 floats
        GL20.glVertexAttribPointer(1, 2, GL11.GL_FLOAT, false, BYTES_PER_VERTEX,
                3 * Float.BYTES);
        GL20.glEnableVertexAttribArray(1);

        // Normal (location 2): 3 floats
        GL20.glVertexAttribPointer(2, 3, GL11.GL_FLOAT, false, BYTES_PER_VERTEX,
                5 * Float.BYTES);
        GL20.glEnableVertexAttribArray(2);

        GL30.glBindVertexArray(0);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
    }

    // ---- Inner types ----

    /**
     * Composite key identifying a single 16×16×16 chunk section.
     */
    public static final class ChunkSectionKey {
        public final int chunkX;
        public final int chunkZ;
        public final int sectionY;

        public ChunkSectionKey(int chunkX, int chunkZ, int sectionY) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.sectionY = sectionY;
        }

        public ChunkSectionKey(ChunkPos pos, int sectionY) {
            this(pos.x, pos.z, sectionY);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ChunkSectionKey other)) return false;
            return chunkX == other.chunkX && chunkZ == other.chunkZ && sectionY == other.sectionY;
        }

        @Override
        public int hashCode() {
            int h = chunkX;
            h = 31 * h + chunkZ;
            h = 31 * h + sectionY;
            return h;
        }

        @Override
        public String toString() {
            return "Section[" + chunkX + "," + chunkZ + " §" + sectionY + "]";
        }
    }

    /** Holds the VAO/VBO pair for one chunk section. */
    private static final class SectionBuffer {
        final int vao;
        int vbo;
        int capacityBytes;
        int vertexCount;

        SectionBuffer(int vao, int vbo, int capacityBytes) {
            this.vao = vao;
            this.vbo = vbo;
            this.capacityBytes = capacityBytes;
            this.vertexCount = 0;
        }
    }
}
