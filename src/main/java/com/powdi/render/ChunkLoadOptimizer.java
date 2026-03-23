package com.powdi.render;

import com.powdi.PowdiMod;
import com.powdi.config.PowdiConfig;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;

import java.util.Comparator;
import java.util.List;

/**
 * GPU-informed chunk load/build prioritizer.
 *
 * <p>Uses the same camera and frustum state maintained by
 * {@link ChunkRenderOptimizer} to decide <em>which</em> chunks should be
 * built or rebuilt first.  Chunks that are visible and close to the camera
 * are built before those that are far away or behind the player, reducing
 * perceived pop-in and improving frame pacing.</p>
 *
 * <p>Key optimizations:
 * <ul>
 *   <li>Frustum-aware priority — chunks inside the current view frustum are
 *       promoted to the front of the build queue.</li>
 *   <li>Direction-weighted distance — distance is scaled by the dot product
 *       with the camera look direction so that chunks ahead of the player
 *       are built before those behind.</li>
 *   <li>LOD-aware scheduling — chunks that will be rendered at a lower LOD
 *       level get lower build priority.</li>
 * </ul>
 */
@Environment(EnvType.CLIENT)
public class ChunkLoadOptimizer {

    private static ChunkLoadOptimizer instance;

    /** Cached camera position (updated once per frame via the render optimizer). */
    private double camX, camZ;

    /** Normalised camera look direction on the XZ plane. */
    private double lookX, lookZ;

    /** Reference to the chunk render optimizer for frustum / LOD queries. */
    private ChunkRenderOptimizer renderOptimizer;

    private ChunkLoadOptimizer() {}

    public static ChunkLoadOptimizer getInstance() {
        if (instance == null) {
            instance = new ChunkLoadOptimizer();
        }
        return instance;
    }

    /**
     * Updates per-frame camera state.
     *
     * @param cameraPos  world-space camera position
     * @param lookDir    normalised camera look direction (from the entity's yaw)
     */
    public void beginFrame(Vec3d cameraPos, Vec3d lookDir) {
        this.camX = cameraPos.x;
        this.camZ = cameraPos.z;
        this.lookX = lookDir.x;
        this.lookZ = lookDir.z;

        if (renderOptimizer == null) {
            renderOptimizer = ChunkRenderOptimizer.getInstance();
        }
    }

    /**
     * Computes a build priority score for a chunk.
     * <strong>Lower values mean higher priority</strong> (build sooner).
     *
     * <p>The score combines:
     * <ol>
     *   <li>Whether the chunk is inside the frustum (visible chunks score
     *       much lower → higher priority).</li>
     *   <li>Direction-weighted distance: a chunk directly ahead of the player
     *       scores lower than one behind them at the same distance.</li>
     *   <li>LOD level: higher LOD (less detail) adds a penalty, deferring
     *       low-detail chunks.</li>
     * </ol>
     *
     * @param chunkPos chunk coordinates
     * @return priority score (lower = build first)
     */
    public double getBuildPriority(ChunkPos chunkPos) {
        if (!PowdiConfig.getInstance().isEnableChunkOptimization()) {
            return getPlainDistanceSq(chunkPos);
        }

        double dx = chunkPos.getCenterX() - camX;
        double dz = chunkPos.getCenterZ() - camZ;
        double distSq = dx * dx + dz * dz;

        // Direction factor: 0.5 (directly behind) – 1.5 (directly ahead)
        double dist = Math.sqrt(distSq) + 1e-6;
        double dot = (dx * lookX + dz * lookZ) / dist;
        double directionFactor = 1.0 - dot * 0.5; // 0.5 (ahead) to 1.5 (behind)

        // Frustum bonus: visible chunks get a significant reduction
        double frustumMultiplier = 1.0;
        if (renderOptimizer != null && !renderOptimizer.shouldRenderChunk(chunkPos)) {
            frustumMultiplier = 4.0; // invisible chunks are deprioritised
        }

        // LOD penalty: higher LOD → lower priority
        int lod = renderOptimizer != null ? renderOptimizer.getLodLevel(chunkPos) : 0;
        double lodMultiplier = 1.0 + lod * 0.5;

        return distSq * directionFactor * frustumMultiplier * lodMultiplier;
    }

    /**
     * Sorts a mutable list of chunk positions by build priority (most
     * important first).
     *
     * @param chunks the list to sort in place
     */
    public void sortByBuildPriority(List<ChunkPos> chunks) {
        chunks.sort(Comparator.comparingDouble(this::getBuildPriority));
    }

    private double getPlainDistanceSq(ChunkPos cp) {
        double dx = cp.getCenterX() - camX;
        double dz = cp.getCenterZ() - camZ;
        return dx * dx + dz * dz;
    }
}
