package com.powdi.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.powdi.PowdiMod;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import org.lwjgl.opengl.*;

/**
 * GPU occlusion query-based chunk culling using GL 4.3+ conditional rendering.
 *
 * <p>Uses hardware occlusion queries to test whether a chunk section is visible
 * before rendering it. This offloads visibility testing to the GPU, which can
 * test millions of fragments in parallel while the CPU does other work.
 *
 * <p>Strategy (two-phase per frame):
 * <ol>
 *   <li><b>Phase 1 (previous frame)</b>: Issue occlusion queries for bounding
 *       boxes of all chunk sections. GPU tests depth buffer to see if any
 *       fragments would pass.</li>
 *   <li><b>Phase 2 (current frame)</b>: Read query results. Skip sections
 *       where zero fragments passed (fully occluded).</li>
 * </ol>
 *
 * <p>Also tracks per-frame draw call statistics.
 */
@Environment(EnvType.CLIENT)
public class RegionDrawBatcher {

    private static RegionDrawBatcher instance;

    /** Max query objects we maintain (one per potential chunk section). */
    private static final int MAX_QUERIES = 16384;

    /** Occlusion query ids. */
    private int[] queryIds;

    /** Whether each query result is available and visible (true = render it). */
    private boolean[] queryVisible;

    /** Number of active queries this frame. */
    private int activeQueries = 0;

    /** Whether GL occlusion queries are available. */
    private boolean available = false;
    private boolean initialized = false;

    /** Whether a query is currently active on GL_ANY_SAMPLES_PASSED. */
    private boolean queryActive = false;

    /** Stats. */
    private int drawCallsSaved = 0;
    private int totalDrawCalls = 0;

    private RegionDrawBatcher() {}

    public static RegionDrawBatcher getInstance() {
        if (instance == null) {
            instance = new RegionDrawBatcher();
        }
        return instance;
    }

    /**
     * Initializes occlusion query resources. Must be called on the render thread.
     */
    public void initialize() {
        if (initialized) return;
        RenderSystem.assertOnRenderThread();

        try {
            // Occlusion queries are available in GL 1.5+ (always available)
            // But GL_ANY_SAMPLES_PASSED (more efficient) requires GL 3.3+
            String version = GL11.glGetString(GL11.GL_VERSION);
            if (version != null) {
                String[] parts = version.trim().split("[ .]");
                int major = Integer.parseInt(parts[0]);
                available = major >= 3;
            }

            if (!available) {
                PowdiMod.LOGGER.info("[Powdi] RegionDrawBatcher: GL 3.0+ not available");
                initialized = true;
                return;
            }

            queryIds = new int[MAX_QUERIES];
            queryVisible = new boolean[MAX_QUERIES];

            // Generate all query objects upfront
            GL15.glGenQueries(queryIds);

            // Mark all as visible initially
            java.util.Arrays.fill(queryVisible, true);

            initialized = true;
            PowdiMod.LOGGER.info("[Powdi] RegionDrawBatcher: GPU occlusion queries enabled ({} queries)", MAX_QUERIES);

        } catch (Exception e) {
            PowdiMod.LOGGER.error("[Powdi] RegionDrawBatcher init failed: {}", e.getMessage());
            available = false;
            initialized = true;
        }
    }

    /**
     * Resets per-frame stats. Called at frame start.
     */
    public void resetFrameStats() {
        drawCallsSaved = 0;
        totalDrawCalls = 0;
        // Safety: if a query was left active from a previous frame, end it
        if (queryActive) {
            try { GL15.glEndQuery(GL33.GL_ANY_SAMPLES_PASSED); } catch (Exception e) { /* ignore */ }
            queryActive = false;
        }
        activeQueries = 0;
    }

    /**
     * Harvests query results from the previous frame.
     * Sections whose bounding box was fully occluded are marked invisible.
     */
    public void harvestQueries() {
        if (!available || activeQueries == 0) return;

        for (int i = 0; i < activeQueries; i++) {
            // Check if result is ready (non-blocking)
            int resultReady = GL15.glGetQueryObjecti(queryIds[i], GL15.GL_QUERY_RESULT_AVAILABLE);
            if (resultReady == GL11.GL_TRUE) {
                int samplesPassed = GL15.glGetQueryObjecti(queryIds[i], GL15.GL_QUERY_RESULT);
                queryVisible[i] = samplesPassed > 0;
            } else {
                // Result not ready — assume visible (conservative)
                queryVisible[i] = true;
            }
        }
    }

    /**
     * Checks if a section at the given index should be rendered.
     *
     * @param sectionIndex index into the chunkInfos list
     * @return true if the section was visible last frame (or no query data)
     */
    public boolean isSectionVisible(int sectionIndex) {
        if (!available || sectionIndex >= activeQueries) return true;
        return queryVisible[sectionIndex];
    }

    /**
     * Issues an occlusion query for a section's bounding box.
     *
     * @param sectionIndex index to associate with this query
     */
    public void beginQuery(int sectionIndex) {
        if (!available || sectionIndex >= MAX_QUERIES) return;
        // Safety: end any lingering active query first
        if (queryActive) {
            GL15.glEndQuery(GL33.GL_ANY_SAMPLES_PASSED);
            queryActive = false;
        }
        if (sectionIndex >= activeQueries) {
            activeQueries = sectionIndex + 1;
        }
        GL15.glBeginQuery(GL33.GL_ANY_SAMPLES_PASSED, queryIds[sectionIndex]);
        queryActive = true;
    }

    /**
     * Ends the current occlusion query.
     */
    public void endQuery() {
        if (!available || !queryActive) return;
        GL15.glEndQuery(GL33.GL_ANY_SAMPLES_PASSED);
        queryActive = false;
    }

    public void addDrawCall() { totalDrawCalls++; }
    public void addDrawCallSaved() { drawCallsSaved++; }

    public int getDrawCallsSaved() { return drawCallsSaved; }
    public int getTotalDrawCalls() { return totalDrawCalls; }
    public boolean isAvailable() { return available; }
    public boolean isInitialized() { return initialized; }

    /**
     * Releases GPU resources.
     */
    public void cleanup() {
        if (queryIds != null) {
            GL15.glDeleteQueries(queryIds);
            queryIds = null;
        }
        queryVisible = null;
        initialized = false;
        available = false;
    }
}
