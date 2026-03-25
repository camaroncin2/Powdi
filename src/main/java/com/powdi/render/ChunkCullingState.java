package com.powdi.render;

import it.unimi.dsi.fastutil.ints.IntArrays;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.render.chunk.ChunkBuilder;

/**
 * Static state shared between chunk culling and rendering mixins on the render thread.
 *
 * <p>Stores pre-computed per-frame draw data produced by {@code ChunkCullingMixin}
 * and consumed by {@code RenderLayerOptMixin}. All data is in pre-allocated arrays
 * to avoid GC pressure.
 *
 * <p>Nvidium-inspired design: culling + LOD classification happens once per frame
 * (via GPU compute shader or CPU fallback), results stored in parallel arrays,
 * then sorted front-to-back for optimal GPU early-Z rejection.
 */
@Environment(EnvType.CLIENT)
public final class ChunkCullingState {

    private ChunkCullingState() {}

    private static final int MAX_FRAME_CHUNKS = 16384;

    // --- Pre-allocated reusable buffer for chunkInfos replacement ---
    @SuppressWarnings("rawtypes")
    private static final ObjectArrayList survivingBuffer = new ObjectArrayList(8192);

    /** Current render distance (set by culling mixin). */
    public static int currentRenderDist;

    // =====================================================================
    //  Per-frame pre-computed draw data (filled by ChunkCullingMixin,
    //  consumed by RenderLayerOptMixin)
    // =====================================================================

    /** Whether frame data is valid for this frame. Reset each frame. */
    public static boolean frameDataValid = false;

    /** Number of surviving (visible) chunks this frame. */
    public static int frameChunkCount = 0;

    /** Whether GPU compute culling was used this frame. */
    public static boolean frameUsedGpuCulling = false;

    /** ChunkInfo objects, sorted front-to-back by distance. */
    public static Object[] frameInfos = new Object[MAX_FRAME_CHUNKS];

    /** Cached BuiltChunk references (avoids ChunkInfoAccessor cast in draw loop). */
    public static ChunkBuilder.BuiltChunk[] frameChunks = new ChunkBuilder.BuiltChunk[MAX_FRAME_CHUNKS];

    /** Pre-computed camera offsets (origin.getX/Y/Z - camX/Y/Z). */
    public static float[] frameDx = new float[MAX_FRAME_CHUNKS];
    public static float[] frameDy = new float[MAX_FRAME_CHUNKS];
    public static float[] frameDz = new float[MAX_FRAME_CHUNKS];

    /** 4-bit layer visibility mask (bit0=solid, bit1=cutoutMip, bit2=cutout, bit3=translucent). */
    public static int[] frameMasks = new int[MAX_FRAME_CHUNKS];

    /** Distance² from camera to chunk center (XZ), used for sorting. */
    public static float[] frameDistSq = new float[MAX_FRAME_CHUNKS];

    // Sort index array (used internally during sort, then data is rearranged)
    private static int[] sortIndices = new int[MAX_FRAME_CHUNKS];

    // Temp arrays for rearranging after sort
    private static Object[] tmpInfos = new Object[MAX_FRAME_CHUNKS];
    private static ChunkBuilder.BuiltChunk[] tmpChunks = new ChunkBuilder.BuiltChunk[MAX_FRAME_CHUNKS];
    private static float[] tmpDx = new float[MAX_FRAME_CHUNKS];
    private static float[] tmpDy = new float[MAX_FRAME_CHUNKS];
    private static float[] tmpDz = new float[MAX_FRAME_CHUNKS];
    private static int[] tmpMasks = new int[MAX_FRAME_CHUNKS];
    private static float[] tmpDistSq = new float[MAX_FRAME_CHUNKS];

    // Chunk centers buffer for GPU upload
    private static float[] centersBuffer = new float[MAX_FRAME_CHUNKS * 3];

    // =====================================================================
    //  Buffer accessors
    // =====================================================================

    @SuppressWarnings("rawtypes")
    public static ObjectArrayList getSurvivingBuffer() {
        survivingBuffer.clear();
        return survivingBuffer;
    }

    /** Returns a reusable float[] for chunk center data. Grows if needed. */
    public static float[] getCentersBuffer(int chunkCount) {
        int needed = chunkCount * 3;
        if (centersBuffer.length < needed) {
            centersBuffer = new float[needed];
        }
        return centersBuffer;
    }

    // =====================================================================
    //  Front-to-back sort (parallel arrays, using fastutil quicksort)
    // =====================================================================

    /**
     * Sorts all frame data arrays front-to-back by XZ distance from camera.
     * This improves GPU early-Z rejection for solid/cutout layers.
     */
    public static void sortFrameDataByDistance() {
        int n = frameChunkCount;
        if (n <= 1) return;

        // Initialize index array
        for (int i = 0; i < n; i++) sortIndices[i] = i;

        // Sort indices by ascending distSq
        IntArrays.quickSort(sortIndices, 0, n,
                (a, b) -> Float.compare(frameDistSq[a], frameDistSq[b]));

        // Rearrange all parallel arrays according to sorted order
        for (int si = 0; si < n; si++) {
            int src = sortIndices[si];
            tmpInfos[si] = frameInfos[src];
            tmpChunks[si] = frameChunks[src];
            tmpDx[si] = frameDx[src];
            tmpDy[si] = frameDy[src];
            tmpDz[si] = frameDz[src];
            tmpMasks[si] = frameMasks[src];
            tmpDistSq[si] = frameDistSq[src];
        }

        System.arraycopy(tmpInfos, 0, frameInfos, 0, n);
        System.arraycopy(tmpChunks, 0, frameChunks, 0, n);
        System.arraycopy(tmpDx, 0, frameDx, 0, n);
        System.arraycopy(tmpDy, 0, frameDy, 0, n);
        System.arraycopy(tmpDz, 0, frameDz, 0, n);
        System.arraycopy(tmpMasks, 0, frameMasks, 0, n);
        System.arraycopy(tmpDistSq, 0, frameDistSq, 0, n);

        // Clear old references in tmp arrays to avoid leaking
        for (int i = 0; i < n; i++) {
            tmpInfos[i] = null;
            tmpChunks[i] = null;
        }
    }

    /** Resets frame data validity. Called at the start of each frame. */
    public static void resetFrame() {
        frameDataValid = false;
        frameChunkCount = 0;
        frameUsedGpuCulling = false;
    }
}
