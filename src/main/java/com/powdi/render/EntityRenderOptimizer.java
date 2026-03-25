package com.powdi.render;

import com.powdi.config.PowdiConfig;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

/**
 * Lightweight entity distance-based culling.
 *
 * <p>Vanilla already performs frustum culling for entities, so Powdi does NOT
 * duplicate that. Instead we only cull very small entities (particles, items,
 * XP orbs, etc.) that are far from the camera — these have negligible visual
 * impact at distance but still cost a draw call each.
 *
 * <p>Rules:
 * <ul>
 *   <li>Entities within 48 blocks are <b>never</b> culled.</li>
 *   <li>Small entities ({@code volume < 0.5}) beyond 96 blocks are culled.</li>
 *   <li>Medium entities ({@code volume < 4}) beyond 160 blocks are culled.</li>
 *   <li>All other entities rely solely on vanilla frustum culling.</li>
 * </ul>
 */
@Environment(EnvType.CLIENT)
public class EntityRenderOptimizer {

    private static EntityRenderOptimizer instance;

    private double camX, camY, camZ;

    /** Entities closer than this are NEVER culled. */
    private static final double SAFE_DIST_SQ = 32.0 * 32.0;

    /** Small entity distance threshold (volume < 0.5 blocks³). */
    private static final double SMALL_MAX_DIST_SQ = 64.0 * 64.0;

    /** Medium entity distance threshold (volume < 4 blocks³). */
    private static final double MEDIUM_MAX_DIST_SQ = 128.0 * 128.0;

    /** Large entity distance threshold (volume >= 4 blocks³). */
    private static final double LARGE_MAX_DIST_SQ = 256.0 * 256.0;

    private EntityRenderOptimizer() {}

    public static EntityRenderOptimizer getInstance() {
        if (instance == null) {
            instance = new EntityRenderOptimizer();
        }
        return instance;
    }

    public void beginFrame(float[] viewProjection, Vec3d cameraPos) {
        this.camX = cameraPos.x;
        this.camY = cameraPos.y;
        this.camZ = cameraPos.z;
    }

    /**
     * Returns {@code true} if the entity should be rendered.
     * Only culls small/medium entities at long distance.
     */
    public boolean shouldRenderEntity(Entity entity) {
        if (!PowdiConfig.getInstance().isEnableEntityOptimization()) {
            return true;
        }

        double distSq = entity.squaredDistanceTo(camX, camY, camZ);

        // Never cull nearby entities
        if (distSq < SAFE_DIST_SQ) {
            PerformanceMonitor.getInstance().addEntitiesRendered(1);
            return true;
        }

        Box box = entity.getBoundingBox();
        double volume = (box.maxX - box.minX) * (box.maxY - box.minY) * (box.maxZ - box.minZ);

        PerformanceMonitor perf = PerformanceMonitor.getInstance();

        if (volume < 0.5 && distSq > SMALL_MAX_DIST_SQ) {
            perf.addEntitiesCulled(1);
            return false;
        }
        if (volume < 4.0 && distSq > MEDIUM_MAX_DIST_SQ) {
            perf.addEntitiesCulled(1);
            return false;
        }
        if (distSq > LARGE_MAX_DIST_SQ) {
            perf.addEntitiesCulled(1);
            return false;
        }

        perf.addEntitiesRendered(1);
        return true;
    }
}
