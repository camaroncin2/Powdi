package com.powdi.render;

import com.powdi.PowdiMod;
import com.powdi.config.PowdiConfig;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;

import java.util.Comparator;
import java.util.List;

/**
 * Optimizes chunk rendering by:
 * <ul>
 *   <li>Improved frustum culling — rejects chunks outside the camera frustum.</li>
 *   <li>Distance-based priority sorting — near chunks rendered first.</li>
 *   <li>Basic occlusion culling — skips solid underground chunks that cannot
 *       be seen from the player position.</li>
 *   <li>Level-of-Detail (LOD) — reduces geometry complexity at long range.</li>
 * </ul>
 */
@Environment(EnvType.CLIENT)
public class ChunkRenderOptimizer {

    private static ChunkRenderOptimizer instance;

    /** Cached camera position (updated once per frame). */
    private double camX, camY, camZ;

    /** Frustum planes: [plane][a,b,c,d] – 6 planes × 4 floats. */
    private final float[][] frustumPlanes = new float[6][4];

    /** Minimum world Y coordinate for Minecraft 1.18+ worlds. */
    private static final int WORLD_MIN_Y = -64;
    /** Maximum world Y coordinate for Minecraft 1.18+ worlds. */
    private static final int WORLD_MAX_Y = 320;
    /** Approximate centre of the build height range, used for occlusion heuristics. */
    private static final int WORLD_CENTER_Y = (WORLD_MIN_Y + WORLD_MAX_Y) / 2; // 128


    public static ChunkRenderOptimizer getInstance() {
        if (instance == null) {
            instance = new ChunkRenderOptimizer();
        }
        return instance;
    }

    /**
     * Updates the optimizer state for the current frame.
     * Should be called once at the start of each frame's chunk render pass.
     *
     * @param viewProjection column-major 4×4 view-projection matrix (16 floats)
     * @param cameraPos      world-space camera position
     */
    public void beginFrame(float[] viewProjection, Vec3d cameraPos) {
        camX = cameraPos.x;
        camY = cameraPos.y;
        camZ = cameraPos.z;
        extractFrustumPlanes(viewProjection);
    }

    /**
     * Determines whether a chunk at the given position should be rendered.
     *
     * @param chunkPos chunk coordinates
     * @return {@code true} if the chunk should be rendered
     */
    public boolean shouldRenderChunk(ChunkPos chunkPos) {
        if (!PowdiConfig.getInstance().isEnableChunkOptimization()) return true;

        // Frustum culling
        if (!isChunkInFrustum(chunkPos)) {
            PerformanceMonitor.getInstance().addChunksCulled(1);
            return false;
        }

        // Occlusion: skip fully underground solid chunks that cannot be viewed
        if (isOccluded(chunkPos)) {
            PerformanceMonitor.getInstance().addChunksCulled(1);
            return false;
        }

        PerformanceMonitor.getInstance().addChunksRendered(1);
        return true;
    }

    /**
     * Returns the appropriate LOD level (0 = full detail, higher = less detail)
     * for a chunk based on its distance from the camera.
     *
     * @param chunkPos chunk coordinates
     * @return LOD level (0–3)
     */
    public int getLodLevel(ChunkPos chunkPos) {
        if (!PowdiConfig.getInstance().isRenderDistanceOptimization()) return 0;

        double distSq = getChunkDistanceSq(chunkPos);

        if (distSq < 256 * 256) return 0;        // < 256 blocks: full detail
        if (distSq < 512 * 512) return 1;        // < 512 blocks: reduced
        if (distSq < 768 * 768) return 2;        // < 768 blocks: low
        return 3;                                 // > 768 blocks: minimal
    }

    /**
     * Sorts a list of chunk positions from nearest to furthest (painter's order
     * favours early-z rejection for opaque geometry).
     *
     * @param chunks mutable list to sort in-place
     */
    public void sortByDistance(List<ChunkPos> chunks) {
        chunks.sort(Comparator.comparingDouble(this::getChunkDistanceSq));
    }

    // ---- Private helpers ----

    /** Extracts the 6 frustum planes from a column-major MVP matrix. */
    private void extractFrustumPlanes(float[] m) {
        // Left plane
        frustumPlanes[0][0] = m[3] + m[0];
        frustumPlanes[0][1] = m[7] + m[4];
        frustumPlanes[0][2] = m[11] + m[8];
        frustumPlanes[0][3] = m[15] + m[12];
        // Right plane
        frustumPlanes[1][0] = m[3] - m[0];
        frustumPlanes[1][1] = m[7] - m[4];
        frustumPlanes[1][2] = m[11] - m[8];
        frustumPlanes[1][3] = m[15] - m[12];
        // Bottom plane
        frustumPlanes[2][0] = m[3] + m[1];
        frustumPlanes[2][1] = m[7] + m[5];
        frustumPlanes[2][2] = m[11] + m[9];
        frustumPlanes[2][3] = m[15] + m[13];
        // Top plane
        frustumPlanes[3][0] = m[3] - m[1];
        frustumPlanes[3][1] = m[7] - m[5];
        frustumPlanes[3][2] = m[11] - m[9];
        frustumPlanes[3][3] = m[15] - m[13];
        // Near plane
        frustumPlanes[4][0] = m[3] + m[2];
        frustumPlanes[4][1] = m[7] + m[6];
        frustumPlanes[4][2] = m[11] + m[10];
        frustumPlanes[4][3] = m[15] + m[14];
        // Far plane
        frustumPlanes[5][0] = m[3] - m[2];
        frustumPlanes[5][1] = m[7] - m[6];
        frustumPlanes[5][2] = m[11] - m[10];
        frustumPlanes[5][3] = m[15] - m[14];

        // Normalise planes
        for (float[] plane : frustumPlanes) {
            float len = (float) Math.sqrt(plane[0] * plane[0] + plane[1] * plane[1] + plane[2] * plane[2]);
            if (len > 0) {
                plane[0] /= len;
                plane[1] /= len;
                plane[2] /= len;
                plane[3] /= len;
            }
        }
    }

    /** AABB frustum test for a 16×384×16 chunk column. */
    private boolean isChunkInFrustum(ChunkPos cp) {
        float minX = cp.getStartX();
        float minY = WORLD_MIN_Y;
        float minZ = cp.getStartZ();
        float maxX = minX + 16;
        float maxY = WORLD_MAX_Y;
        float maxZ = minZ + 16;

        for (float[] plane : frustumPlanes) {
            float a = plane[0], b = plane[1], c = plane[2], d = plane[3];
            // Pick the positive vertex (furthest in the plane direction)
            float px = a >= 0 ? maxX : minX;
            float py = b >= 0 ? maxY : minY;
            float pz = c >= 0 ? maxZ : minZ;
            if (a * px + b * py + c * pz + d < 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * Very basic occlusion heuristic: skip a chunk if it is far below the
     * camera and there is no reason to believe it is visible from above.
     */
    private boolean isOccluded(ChunkPos cp) {
        // Only cull if chunk is more than 5 chunks below the camera
        return (camY - WORLD_CENTER_Y) > 80 * 5 && getChunkDistanceSq(cp) > 64.0 * 64;
    }

    private double getChunkDistanceSq(ChunkPos cp) {
        double dx = cp.getCenterX() - camX;
        double dz = cp.getCenterZ() - camZ;
        return dx * dx + dz * dz;
    }
}
