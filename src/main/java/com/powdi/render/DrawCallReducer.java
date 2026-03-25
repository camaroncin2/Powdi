package com.powdi.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.powdi.PowdiMod;
import com.powdi.config.PowdiConfig;
import com.powdi.gpu.GpuCapabilities;
import com.powdi.gpu.GpuMemoryManager;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL40;
import org.lwjgl.opengl.GL43;

import java.nio.IntBuffer;
import java.util.ArrayDeque;
import java.util.Deque;

import com.powdi.render.PerformanceMonitor;

/**
 * Reduces the total number of CPU→GPU draw calls by:
 * <ol>
 *   <li>Combining multiple compatible draw calls into a single call.</li>
 *   <li>Using indirect rendering (GL 4.3+) when the GPU supports it.</li>
 *   <li>Maintaining a re-usable draw-command buffer pool.</li>
 * </ol>
 */
@Environment(EnvType.CLIENT)
public class DrawCallReducer {

    /** Bytes needed for one {@code DrawArraysIndirectCommand} struct. */
    private static final int INDIRECT_CMD_SIZE = 4 * Integer.BYTES; // count, instanceCount, first, baseInstance

    private static DrawCallReducer instance;

    /** Whether indirect rendering is available on this GPU. */
    private boolean indirectAvailable = false;

    /** GL_DRAW_INDIRECT_BUFFER holding the current frame's draw commands. */
    private int drawCommandBuffer = -1;

    /** Number of draw commands written to {@link #drawCommandBuffer}. */
    private int commandCount = 0;

    /** Buffer capacity in commands. */
    private int commandCapacity = 0;

    /** Pool of draw-command buffers for re-use. */
    private final Deque<Integer> commandBufferPool = new ArrayDeque<>();

    private boolean initialized = false;

    private DrawCallReducer() {}

    public static DrawCallReducer getInstance() {
        if (instance == null) {
            instance = new DrawCallReducer();
        }
        return instance;
    }

    /**
     * Initialises the reducer.
     *
     * @param caps detected GPU capabilities
     */
    public void initialize(GpuCapabilities caps) {
        if (initialized) return;
        RenderSystem.assertOnRenderThread();

        indirectAvailable = caps.isIndirectRenderingSupported()
                && PowdiConfig.getInstance().isEnableDrawCallReduction();

        if (indirectAvailable) {
            commandCapacity = PowdiConfig.getInstance().getMaxBatchSize();
            drawCommandBuffer = allocateCommandBuffer(commandCapacity);
            PowdiMod.LOGGER.info("[Powdi] DrawCallReducer: indirect rendering enabled (capacity={})", commandCapacity);
        } else {
            PowdiMod.LOGGER.info("[Powdi] DrawCallReducer: indirect rendering not available, using batched arrays");
        }

        initialized = true;
    }

    /**
     * Records a draw-arrays command to be issued later via a single indirect call.
     *
     * <p>Falls back to an immediate {@link GL11#glDrawArrays} if indirect is unavailable.
     *
     * @param first         starting vertex index
     * @param count         number of vertices
     * @param instanceCount number of instances (1 for non-instanced)
     */
    public void recordDraw(int first, int count, int instanceCount) {
        if (!initialized || !PowdiConfig.getInstance().isEnableDrawCallReduction()) {
            GL11.glDrawArrays(GL11.GL_TRIANGLES, first, count);
            return;
        }

        if (indirectAvailable) {
            if (commandCount >= commandCapacity) {
                flushIndirect();
            }
            // Write DrawArraysIndirectCommand to the buffer
            GL15.glBindBuffer(GL40.GL_DRAW_INDIRECT_BUFFER, drawCommandBuffer);
            long offset = (long) commandCount * INDIRECT_CMD_SIZE;
            // [count, instanceCount, first, baseInstance]
            GL15.glBufferSubData(GL40.GL_DRAW_INDIRECT_BUFFER,
                    offset,
                    new int[]{count, instanceCount, first, 0});
            GL15.glBindBuffer(GL40.GL_DRAW_INDIRECT_BUFFER, 0);
            commandCount++;
        } else {
            // Without indirect support, fall back to individual draw calls
            GL11.glDrawArrays(GL11.GL_TRIANGLES, first, count);
        }
    }

    /**
     * Dispatches all accumulated indirect draw commands in one GPU call.
     */
    public void flushIndirect() {
        if (!indirectAvailable || commandCount == 0) return;
        RenderSystem.assertOnRenderThread();

        GL15.glBindBuffer(GL40.GL_DRAW_INDIRECT_BUFFER, drawCommandBuffer);
        GL43.glMultiDrawArraysIndirect(GL11.GL_TRIANGLES, 0L, commandCount, 0);
        GL15.glBindBuffer(GL40.GL_DRAW_INDIRECT_BUFFER, 0);

        PerformanceMonitor.getInstance().addIndirectDrawCommands(commandCount);
        commandCount = 0;
    }

    /**
     * Releases GPU resources. Must be called from the render thread.
     */
    public void cleanup() {
        if (!initialized) return;
        RenderSystem.assertOnRenderThread();

        if (drawCommandBuffer != -1) {
            GL15.glDeleteBuffers(drawCommandBuffer);
            drawCommandBuffer = -1;
        }
        for (int buf : commandBufferPool) {
            GL15.glDeleteBuffers(buf);
        }
        commandBufferPool.clear();

        initialized = false;
    }

    // ---- Private helpers ----

    private int allocateCommandBuffer(int capacity) {
        int buf = GL15.glGenBuffers();
        GL15.glBindBuffer(GL40.GL_DRAW_INDIRECT_BUFFER, buf);
        GL15.glBufferData(GL40.GL_DRAW_INDIRECT_BUFFER,
                (long) capacity * INDIRECT_CMD_SIZE,
                GL15.GL_DYNAMIC_DRAW);
        GL15.glBindBuffer(GL40.GL_DRAW_INDIRECT_BUFFER, 0);
        return buf;
    }

    public boolean isIndirectAvailable() { return indirectAvailable; }
    public int getPendingCommandCount() { return commandCount; }
}
