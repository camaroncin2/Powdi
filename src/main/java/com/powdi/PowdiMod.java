package com.powdi;

import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.powdi.config.PowdiConfig;

/**
 * Main initializer for the Powdi mod.
 * Handles server-side (and common) initialization.
 */
public class PowdiMod implements ModInitializer {

    public static final String MOD_ID = "powdi";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        LOGGER.info("[Powdi] Initializing Powdi GPU optimization mod...");

        // Load configuration
        PowdiConfig.load();

        LOGGER.info("[Powdi] Powdi initialized successfully.");
        LOGGER.info("[Powdi] GPU Batching: {}", PowdiConfig.getInstance().isEnableGpuBatching());
        LOGGER.info("[Powdi] Chunk Optimization: {}", PowdiConfig.getInstance().isEnableChunkOptimization());
        LOGGER.info("[Powdi] Entity Optimization: {}", PowdiConfig.getInstance().isEnableEntityOptimization());
        LOGGER.info("[Powdi] Draw Call Reduction: {}", PowdiConfig.getInstance().isEnableDrawCallReduction());
    }
}
