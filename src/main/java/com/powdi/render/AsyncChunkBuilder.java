package com.powdi.render;

import com.powdi.PowdiMod;
import com.powdi.config.PowdiConfig;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.util.math.ChunkPos;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Distributes chunk mesh-building work across multiple CPU threads so that
 * no single core is saturated.
 *
 * <p>Chunk sections that need a rebuild are submitted as {@link ChunkBuildTask}
 * instances.  The pool processes them in priority order (see
 * {@link ChunkLoadOptimizer#getBuildPriority}) and places the resulting mesh
 * data into a concurrent result queue that the render thread drains each
 * frame to upload to the GPU via {@link GpuChunkUploader}.
 *
 * <p>Thread count defaults to {@code max(1, availableProcessors - 2)} so the
 * main and render threads are not starved.
 */
@Environment(EnvType.CLIENT)
public class AsyncChunkBuilder {

    private static AsyncChunkBuilder instance;

    private final int threadCount;
    private ThreadPoolExecutor executor;

    /** Results ready to be uploaded to the GPU on the render thread. */
    private final ConcurrentLinkedQueue<ChunkBuildResult> readyQueue = new ConcurrentLinkedQueue<>();

    /** Number of tasks currently queued or running. */
    private final AtomicInteger pendingTasks = new AtomicInteger(0);

    /** Total tasks completed since initialisation. */
    private final AtomicInteger completedTasks = new AtomicInteger(0);

    private volatile boolean active = false;

    private AsyncChunkBuilder() {
        this.threadCount = Math.max(1, Runtime.getRuntime().availableProcessors() - 2);
    }

    public static AsyncChunkBuilder getInstance() {
        if (instance == null) {
            instance = new AsyncChunkBuilder();
        }
        return instance;
    }

    /** Starts the worker thread pool. Safe to call multiple times. */
    public void start() {
        if (active) return;

        AtomicInteger threadId = new AtomicInteger(0);
        executor = new ThreadPoolExecutor(
                threadCount, threadCount,
                60L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(),
                r -> {
                    Thread t = new Thread(r, "Powdi-ChunkBuilder-" + threadId.getAndIncrement());
                    t.setDaemon(true);
                    t.setPriority(Thread.NORM_PRIORITY - 1);
                    return t;
                }
        );
        executor.allowCoreThreadTimeOut(true);

        active = true;
        PowdiMod.LOGGER.info("[Powdi] AsyncChunkBuilder started with {} threads", threadCount);
    }

    /**
     * Submits a chunk section for asynchronous mesh building.
     *
     * @param task the build task describing which chunk section to rebuild
     */
    public void submit(ChunkBuildTask task) {
        if (!active || executor == null) return;
        pendingTasks.incrementAndGet();
        executor.execute(task);
    }

    /**
     * Polls one completed build result.  Called from the render thread every
     * frame to drain ready meshes and upload them to the GPU.
     *
     * @return a result, or {@code null} if none are ready
     */
    public ChunkBuildResult pollResult() {
        return readyQueue.poll();
    }

    /** Returns the number of results waiting for GPU upload. */
    public int getReadyCount() {
        return readyQueue.size();
    }

    /** Returns the number of tasks still queued or in-flight. */
    public int getPendingCount() {
        return pendingTasks.get();
    }

    /** Returns total tasks completed since start. */
    public int getCompletedCount() {
        return completedTasks.get();
    }

    /** Returns the number of worker threads. */
    public int getThreadCount() {
        return threadCount;
    }

    public boolean isActive() {
        return active;
    }

    /** Shuts down the thread pool gracefully. */
    public void shutdown() {
        if (!active || executor == null) return;
        active = false;
        executor.shutdown();
        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
        readyQueue.clear();
        PowdiMod.LOGGER.info("[Powdi] AsyncChunkBuilder shut down.");
    }

    // -----------------------------------------------------------------------
    // Task & result types
    // -----------------------------------------------------------------------

    /**
     * Represents one chunk-section mesh build job.
     *
     * <p>Implements {@link Comparable} so the {@link PriorityBlockingQueue}
     * processes the most important chunks first.
     */
    public static class ChunkBuildTask implements Runnable, Comparable<ChunkBuildTask> {
        private final ChunkPos chunkPos;
        private final int sectionY;
        private final double priority;
        private final ChunkMeshBuilder meshBuilder;

        /**
         * @param chunkPos    chunk XZ coordinates
         * @param sectionY    the 16-high section index within the chunk
         * @param priority    lower = more important (from {@link ChunkLoadOptimizer})
         * @param meshBuilder callback that produces the vertex data on a worker thread
         */
        public ChunkBuildTask(ChunkPos chunkPos, int sectionY, double priority,
                              ChunkMeshBuilder meshBuilder) {
            this.chunkPos = chunkPos;
            this.sectionY = sectionY;
            this.priority = priority;
            this.meshBuilder = meshBuilder;
        }

        @Override
        public void run() {
            AsyncChunkBuilder builder = AsyncChunkBuilder.getInstance();
            try {
                float[] vertices = meshBuilder.build(chunkPos, sectionY);
                int vertexCount = vertices != null ? vertices.length / 8 : 0;

                ChunkBuildResult result = new ChunkBuildResult(
                        chunkPos, sectionY, vertices, vertexCount);
                builder.readyQueue.add(result);
                builder.completedTasks.incrementAndGet();
            } catch (Exception e) {
                PowdiMod.LOGGER.error("[Powdi] Async chunk build failed at {} section {}: {}",
                        chunkPos, sectionY, e.getMessage());
            } finally {
                builder.pendingTasks.decrementAndGet();
            }
        }

        @Override
        public int compareTo(ChunkBuildTask other) {
            return Double.compare(this.priority, other.priority);
        }

        public ChunkPos getChunkPos() { return chunkPos; }
        public int getSectionY() { return sectionY; }
    }

    /**
     * The result of a completed async mesh build, holding vertex data ready
     * for GPU upload.
     */
    public static class ChunkBuildResult {
        private final ChunkPos chunkPos;
        private final int sectionY;
        private final float[] vertices;
        private final int vertexCount;

        public ChunkBuildResult(ChunkPos chunkPos, int sectionY,
                                float[] vertices, int vertexCount) {
            this.chunkPos = chunkPos;
            this.sectionY = sectionY;
            this.vertices = vertices;
            this.vertexCount = vertexCount;
        }

        public ChunkPos getChunkPos() { return chunkPos; }
        public int getSectionY()      { return sectionY; }
        public float[] getVertices()  { return vertices; }
        public int getVertexCount()   { return vertexCount; }
    }

    /**
     * Functional interface for the actual mesh-building logic that runs on a
     * worker thread.  Returns a flat float array in the standard Powdi vertex
     * format: {@code [x, y, z, u, v, nx, ny, nz]} per vertex.
     */
    @FunctionalInterface
    public interface ChunkMeshBuilder {
        float[] build(ChunkPos chunkPos, int sectionY);
    }
}
