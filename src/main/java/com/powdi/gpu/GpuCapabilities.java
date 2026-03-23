package com.powdi.gpu;

import com.powdi.PowdiMod;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL43;

/**
 * Detects GPU capabilities at runtime to allow graceful feature degradation.
 *
 * <p>Detection includes:
 * <ul>
 *   <li>GPU vendor (NVIDIA, AMD, Intel, other)</li>
 *   <li>OpenGL version string</li>
 *   <li>Hardware instancing (GL 3.1+)</li>
 *   <li>Indirect rendering (GL 4.3+ / ARB_multi_draw_indirect)</li>
 *   <li>Available GPU memory (via NVX_gpu_memory_info when available)</li>
 * </ul>
 */
@Environment(EnvType.CLIENT)
public class GpuCapabilities {

    public enum Vendor { NVIDIA, AMD, INTEL, OTHER }

    private static GpuCapabilities instance;

    private Vendor vendor = Vendor.OTHER;
    private String openGlVersion = "unknown";
    private boolean instancingSupported = false;
    private boolean indirectRenderingSupported = false;
    private int availableMemoryMb = -1;
    private boolean detected = false;

    /** Extension constant for {@code NVX_gpu_memory_info}: current available GPU memory in kB. */
    private static final int GL_GPU_MEM_INFO_CURRENT_AVAILABLE_MEM_NVX = 0x9049;

    private GpuCapabilities() {}

    public static GpuCapabilities getInstance() {
        if (instance == null) {
            instance = new GpuCapabilities();
        }
        return instance;
    }

    /**
     * Queries the GPU and populates all capability fields.
     * Safe to call multiple times; only detects once.
     */
    public void detect() {
        if (detected) return;

        try {
            openGlVersion = GL11.glGetString(GL11.GL_VERSION);
            String renderer = GL11.glGetString(GL11.GL_RENDERER);
            String vendorStr = GL11.glGetString(GL11.GL_VENDOR);

            if (vendorStr != null) {
                String vendorLower = vendorStr.toLowerCase();
                if (vendorLower.contains("nvidia")) {
                    vendor = Vendor.NVIDIA;
                } else if (vendorLower.contains("amd") || vendorLower.contains("ati")) {
                    vendor = Vendor.AMD;
                } else if (vendorLower.contains("intel")) {
                    vendor = Vendor.INTEL;
                }
            }

            // Instancing is available in OpenGL 3.1+
            instancingSupported = isVersionAtLeast(openGlVersion, 3, 1);

            // Indirect rendering is available in OpenGL 4.3+
            indirectRenderingSupported = isVersionAtLeast(openGlVersion, 4, 3);

            // Query available VRAM via NVX_gpu_memory_info (NVIDIA only)
            if (vendor == Vendor.NVIDIA) {
                try {
                    // GL_GPU_MEM_INFO_CURRENT_AVAILABLE_MEM_NVX = 0x9049
                    int availableKb = GL11.glGetInteger(GL_GPU_MEM_INFO_CURRENT_AVAILABLE_MEM_NVX);
                    if (GL11.glGetError() == GL11.GL_NO_ERROR) {
                        availableMemoryMb = availableKb / 1024;
                    }
                } catch (Exception e) {
                    PowdiMod.LOGGER.debug("[Powdi] NVX_gpu_memory_info not available: {}", e.getMessage());
                }
            }

            PowdiMod.LOGGER.info("[Powdi] GPU: {} ({})", renderer, vendorStr);

        } catch (Exception e) {
            PowdiMod.LOGGER.error("[Powdi] Failed to detect GPU capabilities: {}", e.getMessage());
        }

        detected = true;
    }

    /**
     * Parses the OpenGL version string (e.g. "3.3.0 ...") and checks it is
     * at least {@code major.minor}.
     */
    private boolean isVersionAtLeast(String versionStr, int major, int minor) {
        if (versionStr == null) return false;
        try {
            String[] parts = versionStr.trim().split("[ .]");
            int maj = Integer.parseInt(parts[0]);
            int min = Integer.parseInt(parts[1]);
            return maj > major || (maj == major && min >= minor);
        } catch (Exception e) {
            return false;
        }
    }

    // ---- Getters ----

    public Vendor getVendor() { return vendor; }
    public String getOpenGlVersion() { return openGlVersion; }
    public boolean isInstancingSupported() { return instancingSupported; }
    public boolean isIndirectRenderingSupported() { return indirectRenderingSupported; }
    public int getAvailableMemoryMb() { return availableMemoryMb; }
    public boolean isDetected() { return detected; }
}
