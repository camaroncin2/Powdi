package com.powdi.gpu;

import com.powdi.PowdiMod;
import org.lwjgl.opengl.*;
import org.lwjgl.system.MemoryUtil;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

/**
 * GPU-accelerated chunk culling using GL 4.3 compute shaders and SSBOs.
 *
 * <p>Inspired by Nvidium's GPU-driven rendering pipeline:
 * <ul>
 *   <li>All chunk positions uploaded to SSBO once per frame</li>
 *   <li>Compute shader performs behind-camera, fog-edge, and LOD culling in parallel</li>
 *   <li>Output: 4-bit visibility mask per chunk (solid/cutoutMip/cutout/translucent)</li>
 *   <li>Results read back to CPU for draw list construction</li>
 * </ul>
 *
 * <p>This moves the O(n) per-chunk culling + LOD classification from the CPU to GPU,
 * freeing CPU time for other work and leveraging the underutilized GPU.
 */
public class GpuCullingSystem {

    private static final int MAX_CHUNKS = 16384;
    private static final int LOCAL_SIZE = 256;

    private int computeProgram;
    private int chunkPosSSBO;       // binding 0: vec4[] chunk centers
    private int cullingParamsSSBO;  // binding 1: camera + distance + LOD params
    private int visibilitySSBO;     // binding 2: int[] output masks

    private int chunkCountLoc = -1;

    private boolean initialized;
    private boolean failed;

    // Off-heap CPU buffers – persistent, reused every frame
    private FloatBuffer chunkUploadBuf;    // MAX_CHUNKS * 4 floats (vec4 per chunk)
    private FloatBuffer cullingUploadBuf;  // 16 floats (4 vec4s of params)
    private IntBuffer   visibilityReadBuf; // MAX_CHUNKS ints

    private final int[] visibilityResults = new int[MAX_CHUNKS];

    public GpuCullingSystem() {}

    public boolean isAvailable() { return initialized && !failed; }

    public void initialize() {
        if (initialized || failed) return;

        try {
            if (!GL.getCapabilities().GL_ARB_compute_shader) {
                PowdiMod.LOGGER.warn("[Powdi] Compute shaders not supported – GPU culling disabled");
                failed = true;
                return;
            }

            String source = loadShaderSource();
            computeProgram = compileComputeProgram(source);
            chunkCountLoc = GL20.glGetUniformLocation(computeProgram, "uChunkCount");

            // Create SSBOs
            chunkPosSSBO      = GL15.glGenBuffers();
            cullingParamsSSBO = GL15.glGenBuffers();
            visibilitySSBO    = GL15.glGenBuffers();

            // Chunk positions: vec4 * MAX_CHUNKS = 256 KB
            GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, chunkPosSSBO);
            GL15.glBufferData(GL43.GL_SHADER_STORAGE_BUFFER, (long) MAX_CHUNKS * 16, GL15.GL_DYNAMIC_DRAW);

            // Culling params: 4 vec4 = 64 bytes
            GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, cullingParamsSSBO);
            GL15.glBufferData(GL43.GL_SHADER_STORAGE_BUFFER, 16L * 4, GL15.GL_DYNAMIC_DRAW);

            // Visibility output: int * MAX_CHUNKS = 64 KB
            GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, visibilitySSBO);
            GL15.glBufferData(GL43.GL_SHADER_STORAGE_BUFFER, (long) MAX_CHUNKS * 4, GL15.GL_DYNAMIC_READ);

            GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, 0);

            // Off-heap CPU buffers (persistent, freed on cleanup)
            chunkUploadBuf    = MemoryUtil.memAllocFloat(MAX_CHUNKS * 4);
            cullingUploadBuf  = MemoryUtil.memAllocFloat(16);
            visibilityReadBuf = MemoryUtil.memAllocInt(MAX_CHUNKS);

            initialized = true;
            PowdiMod.LOGGER.info("[Powdi] GPU culling system initialized (compute shader, max {} chunks)", MAX_CHUNKS);

        } catch (Exception e) {
            PowdiMod.LOGGER.error("[Powdi] GPU culling init failed: {}", e.getMessage());
            cleanup();
            failed = true;
        }
    }

    /**
     * Dispatches the compute shader to perform culling + LOD classification.
     *
     * @param centers       flat float array of chunk centers [cx0,cy0,cz0, cx1,cy1,cz1, ...]
     * @param count         number of chunks
     * @param camX/Y/Z      camera world position
     * @param lookX/Z       camera XZ look direction (unnormalized OK)
     * @param safeDistSq    safe zone squared
     * @param medDistSq     medium distance squared
     * @param veryFarDistSq very far distance squared
     * @param fogEdgeSq     fog edge distance squared
     * @param cutoutMipSq   LOD threshold for cutout_mipped
     * @param cutoutSq      LOD threshold for cutout
     * @param translucentSq LOD threshold for translucent
     * @return int[] visibility masks (4 bits each), indexed 0..count-1, or null on failure
     */
    public int[] dispatch(float[] centers, int count,
                          float camX, float camY, float camZ,
                          float lookX, float lookZ,
                          float safeDistSq, float medDistSq,
                          float veryFarDistSq, float fogEdgeSq,
                          float cutoutMipSq, float cutoutSq, float translucentSq) {
        if (!initialized || failed || count <= 0) return null;
        int n = Math.min(count, MAX_CHUNKS);

        try {
            // --- Upload chunk positions (vec4 per chunk) ---
            chunkUploadBuf.clear();
            for (int i = 0; i < n; i++) {
                int base = i * 3;
                chunkUploadBuf.put(centers[base]);
                chunkUploadBuf.put(centers[base + 1]);
                chunkUploadBuf.put(centers[base + 2]);
                chunkUploadBuf.put(0f); // w padding
            }
            chunkUploadBuf.flip();

            GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, chunkPosSSBO);
            GL15.glBufferSubData(GL43.GL_SHADER_STORAGE_BUFFER, 0, chunkUploadBuf);

            // --- Upload culling parameters (4 vec4) ---
            cullingUploadBuf.clear();
            cullingUploadBuf.put(camX).put(camY).put(camZ).put(0f);           // cameraPos
            cullingUploadBuf.put(lookX).put(lookZ).put(0f).put(0f);           // cameraLook
            cullingUploadBuf.put(safeDistSq).put(medDistSq)
                            .put(veryFarDistSq).put(fogEdgeSq);              // distThresholds
            cullingUploadBuf.put(cutoutMipSq).put(cutoutSq)
                            .put(translucentSq).put(0f);                     // lodThresholds
            cullingUploadBuf.flip();

            GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, cullingParamsSSBO);
            GL15.glBufferSubData(GL43.GL_SHADER_STORAGE_BUFFER, 0, cullingUploadBuf);

            GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, 0);

            // --- Bind SSBOs to shader binding points ---
            GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 0, chunkPosSSBO);
            GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 1, cullingParamsSSBO);
            GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 2, visibilitySSBO);

            // --- Dispatch compute shader ---
            GL20.glUseProgram(computeProgram);
            GL20.glUniform1i(chunkCountLoc, n);

            int groups = (n + LOCAL_SIZE - 1) / LOCAL_SIZE;
            GL43.glDispatchCompute(groups, 1, 1);

            // Ensure compute writes are visible to subsequent buffer reads
            GL43.glMemoryBarrier(GL43.GL_BUFFER_UPDATE_BARRIER_BIT);

            GL20.glUseProgram(0);

            // --- Read back visibility masks ---
            GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, visibilitySSBO);
            visibilityReadBuf.clear();
            GL15.glGetBufferSubData(GL43.GL_SHADER_STORAGE_BUFFER, 0, visibilityReadBuf);
            GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, 0);

            // Unbind SSBOs to avoid interfering with vanilla rendering
            GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 0, 0);
            GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 1, 0);
            GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, 2, 0);

            visibilityReadBuf.position(0);
            visibilityReadBuf.get(visibilityResults, 0, n);

            return visibilityResults;

        } catch (Exception e) {
            PowdiMod.LOGGER.error("[Powdi] GPU culling dispatch failed: {}", e.getMessage());
            return null;
        }
    }

    /**
     * CPU fallback: computes the same visibility mask as the compute shader.
     * Used when GPU culling is unavailable or fails.
     */
    public static int computeCpuMask(float cx, float cy, float cz,
                                     float camX, float camY, float camZ,
                                     float lookX, float lookZ,
                                     float safeDistSq, float medDistSq,
                                     float veryFarDistSq, float fogEdgeSq,
                                     float cutoutMipSq, float cutoutSq,
                                     float translucentSq) {
        float dx = cx - camX;
        float dy = cy - camY;
        float dz = cz - camZ;
        float distSqXZ = dx * dx + dz * dz;
        float distSq3D = distSqXZ + dy * dy;

        if (distSq3D < safeDistSq) return 0xF;

        float dotXZ = dx * lookX + dz * lookZ;

        if (distSqXZ > veryFarDistSq) {
            float distXZ = (float) Math.sqrt(distSqXZ);
            if (dotXZ < 0.17f * distXZ) return 0;
        } else if (distSqXZ > medDistSq) {
            if (dotXZ < 0f) return 0;
        } else {
            float distXZ = (float) Math.sqrt(distSqXZ);
            if (dotXZ < -0.3f * distXZ) return 0;
        }

        if (distSqXZ > fogEdgeSq) return 0;

        int mask = 1;
        if (distSqXZ <= cutoutMipSq) mask |= 2;
        if (distSqXZ <= cutoutSq) mask |= 4;
        if (distSqXZ <= translucentSq) mask |= 8;
        return mask;
    }

    private String loadShaderSource() {
        try (InputStream is = GpuCullingSystem.class.getResourceAsStream(
                "/assets/powdi/shaders/frustum_cull.comp")) {
            if (is == null) {
                throw new RuntimeException("Compute shader not found: /assets/powdi/shaders/frustum_cull.comp");
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(is))) {
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            }
            return sb.toString();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("Failed to load compute shader: " + e.getMessage(), e);
        }
    }

    private int compileComputeProgram(String source) {
        int shader = GL20.glCreateShader(GL43.GL_COMPUTE_SHADER);
        GL20.glShaderSource(shader, source);
        GL20.glCompileShader(shader);

        if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == GL11.GL_FALSE) {
            String log = GL20.glGetShaderInfoLog(shader);
            GL20.glDeleteShader(shader);
            throw new RuntimeException("Compute shader compile error: " + log);
        }

        int program = GL20.glCreateProgram();
        GL20.glAttachShader(program, shader);
        GL20.glLinkProgram(program);

        if (GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) == GL11.GL_FALSE) {
            String log = GL20.glGetProgramInfoLog(program);
            GL20.glDeleteProgram(program);
            GL20.glDeleteShader(shader);
            throw new RuntimeException("Compute program link error: " + log);
        }

        GL20.glDeleteShader(shader); // already attached to program
        return program;
    }

    public void cleanup() {
        if (computeProgram != 0) { GL20.glDeleteProgram(computeProgram); computeProgram = 0; }
        if (chunkPosSSBO != 0)   { GL15.glDeleteBuffers(chunkPosSSBO); chunkPosSSBO = 0; }
        if (cullingParamsSSBO != 0) { GL15.glDeleteBuffers(cullingParamsSSBO); cullingParamsSSBO = 0; }
        if (visibilitySSBO != 0) { GL15.glDeleteBuffers(visibilitySSBO); visibilitySSBO = 0; }
        if (chunkUploadBuf != null)    { MemoryUtil.memFree(chunkUploadBuf); chunkUploadBuf = null; }
        if (cullingUploadBuf != null)  { MemoryUtil.memFree(cullingUploadBuf); cullingUploadBuf = null; }
        if (visibilityReadBuf != null) { MemoryUtil.memFree(visibilityReadBuf); visibilityReadBuf = null; }
        initialized = false;
    }
}
