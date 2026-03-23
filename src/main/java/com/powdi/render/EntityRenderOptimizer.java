package com.powdi.render;

import com.powdi.PowdiMod;
import com.powdi.config.PowdiConfig;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.Comparator;
import java.util.List;

/**
 * GPU-informed entity rendering optimizer.
 *
 * <p>Mirrors the approach used by {@link ChunkRenderOptimizer} but tailored
 * for individual entities.  Provides:
 * <ul>
 *   <li><b>Frustum culling</b> — entities outside the camera frustum are
 *       skipped entirely.</li>
 *   <li><b>Distance-based culling</b> — tiny or low-priority entities beyond
 *       a configurable distance threshold are culled.</li>
 *   <li><b>Distance sorting</b> — entities are rendered front-to-back for
 *       optimal early-Z rejection on opaque geometry.</li>
 * </ul>
 */
@Environment(EnvType.CLIENT)
public class EntityRenderOptimizer {

    private static EntityRenderOptimizer instance;

    /** Cached camera position (updated each frame). */
    private double camX, camY, camZ;

    /** Frustum planes: [plane][a,b,c,d] – 6 planes × 4 floats. */
    private final float[][] frustumPlanes = new float[6][4];

    /**
     * Maximum squared distance at which small entities (bounding-box volume
     * &lt; 1 block³) are rendered.  Beyond this they are culled.
     */
    private static final double SMALL_ENTITY_MAX_DIST_SQ = 128.0 * 128.0;

    /**
     * Maximum squared distance at which medium entities (volume &lt; 8 blocks³)
     * are rendered.
     */
    private static final double MEDIUM_ENTITY_MAX_DIST_SQ = 192.0 * 192.0;

    private EntityRenderOptimizer() {}

    public static EntityRenderOptimizer getInstance() {
        if (instance == null) {
            instance = new EntityRenderOptimizer();
        }
        return instance;
    }

    /**
     * Updates per-frame camera state.  Must be called once at the start of
     * the entity render pass.
     *
     * @param viewProjection column-major 4×4 view-projection matrix (16 floats)
     * @param cameraPos      world-space camera position
     */
    public void beginFrame(float[] viewProjection, Vec3d cameraPos) {
        this.camX = cameraPos.x;
        this.camY = cameraPos.y;
        this.camZ = cameraPos.z;
        extractFrustumPlanes(viewProjection);
    }

    /**
     * Determines whether an entity should be rendered this frame.
     *
     * @param entity the entity to test
     * @return {@code true} if it should be rendered
     */
    public boolean shouldRenderEntity(Entity entity) {
        if (!PowdiConfig.getInstance().isEnableEntityOptimization()) {
            return true;
        }

        Box box = entity.getBoundingBox();

        // 1. Frustum culling
        if (!isBoxInFrustum(box)) {
            return false;
        }

        // 2. Distance-based culling for small / medium entities
        double distSq = entity.squaredDistanceTo(camX, camY, camZ);
        double volume = boxVolume(box);

        if (volume < 1.0 && distSq > SMALL_ENTITY_MAX_DIST_SQ) {
            return false;
        }
        if (volume < 8.0 && distSq > MEDIUM_ENTITY_MAX_DIST_SQ) {
            return false;
        }

        return true;
    }

    /**
     * Sorts a mutable list of entities front-to-back relative to the camera,
     * favouring early-Z rejection for opaque entity geometry.
     *
     * @param entities the list to sort in place
     */
    public void sortByDistance(List<? extends Entity> entities) {
        entities.sort(Comparator.comparingDouble(e ->
                e.squaredDistanceTo(camX, camY, camZ)));
    }

    // ---- Private helpers ----

    /** Extracts the 6 frustum planes from a column-major MVP matrix. */
    private void extractFrustumPlanes(float[] m) {
        // Left
        frustumPlanes[0][0] = m[3] + m[0];
        frustumPlanes[0][1] = m[7] + m[4];
        frustumPlanes[0][2] = m[11] + m[8];
        frustumPlanes[0][3] = m[15] + m[12];
        // Right
        frustumPlanes[1][0] = m[3] - m[0];
        frustumPlanes[1][1] = m[7] - m[4];
        frustumPlanes[1][2] = m[11] - m[8];
        frustumPlanes[1][3] = m[15] - m[12];
        // Bottom
        frustumPlanes[2][0] = m[3] + m[1];
        frustumPlanes[2][1] = m[7] + m[5];
        frustumPlanes[2][2] = m[11] + m[9];
        frustumPlanes[2][3] = m[15] + m[13];
        // Top
        frustumPlanes[3][0] = m[3] - m[1];
        frustumPlanes[3][1] = m[7] - m[5];
        frustumPlanes[3][2] = m[11] - m[9];
        frustumPlanes[3][3] = m[15] - m[13];
        // Near
        frustumPlanes[4][0] = m[3] + m[2];
        frustumPlanes[4][1] = m[7] + m[6];
        frustumPlanes[4][2] = m[11] + m[10];
        frustumPlanes[4][3] = m[15] + m[14];
        // Far
        frustumPlanes[5][0] = m[3] - m[2];
        frustumPlanes[5][1] = m[7] - m[6];
        frustumPlanes[5][2] = m[11] - m[10];
        frustumPlanes[5][3] = m[15] - m[14];

        // Normalise
        for (float[] plane : frustumPlanes) {
            float len = (float) Math.sqrt(
                    plane[0] * plane[0] + plane[1] * plane[1] + plane[2] * plane[2]);
            if (len > 0) {
                plane[0] /= len;
                plane[1] /= len;
                plane[2] /= len;
                plane[3] /= len;
            }
        }
    }

    /**
     * AABB frustum test.  Returns {@code true} if the box is at least
     * partially inside the frustum.
     */
    private boolean isBoxInFrustum(Box box) {
        float minX = (float) box.minX;
        float minY = (float) box.minY;
        float minZ = (float) box.minZ;
        float maxX = (float) box.maxX;
        float maxY = (float) box.maxY;
        float maxZ = (float) box.maxZ;

        for (float[] plane : frustumPlanes) {
            float a = plane[0], b = plane[1], c = plane[2], d = plane[3];
            // Pick the positive vertex (furthest along the plane normal)
            float px = a >= 0 ? maxX : minX;
            float py = b >= 0 ? maxY : minY;
            float pz = c >= 0 ? maxZ : minZ;
            if (a * px + b * py + c * pz + d < 0) {
                return false;
            }
        }
        return true;
    }

    /** Approximate volume of an AABB. */
    private static double boxVolume(Box box) {
        return (box.maxX - box.minX)
                * (box.maxY - box.minY)
                * (box.maxZ - box.minZ);
    }
}
