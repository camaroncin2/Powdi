package com.powdi;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;

import com.powdi.gpu.GpuCapabilities;
import com.powdi.render.RenderPipelineManager;

/**
 * Client-side initializer for the Powdi mod.
 * Sets up GPU detection and rendering pipeline on the client.
 */
@Environment(EnvType.CLIENT)
public class PowdiClientMod implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        PowdiMod.LOGGER.info("[Powdi] Initializing client-side rendering optimizations...");

        // Detect GPU capabilities
        GpuCapabilities capabilities = GpuCapabilities.getInstance();
        capabilities.detect();

        PowdiMod.LOGGER.info("[Powdi] GPU Vendor: {}", capabilities.getVendor());
        PowdiMod.LOGGER.info("[Powdi] OpenGL Version: {}", capabilities.getOpenGlVersion());
        PowdiMod.LOGGER.info("[Powdi] Instancing support: {}", capabilities.isInstancingSupported());
        PowdiMod.LOGGER.info("[Powdi] Indirect rendering support: {}", capabilities.isIndirectRenderingSupported());
        PowdiMod.LOGGER.info("[Powdi] Available GPU memory: {} MB", capabilities.getAvailableMemoryMb());

        // Initialize the rendering pipeline manager
        RenderPipelineManager.getInstance().initialize(capabilities);

        PowdiMod.LOGGER.info("[Powdi] Client initialization complete.");
    }
}
