package com.powdi.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.powdi.PowdiMod;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Configuration class for the Powdi mod.
 * Stores all user-configurable optimization settings.
 */
public class PowdiConfig {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String CONFIG_FILE = "powdi.json";

    private static PowdiConfig instance;

    // GPU Batching
    private boolean enableGpuBatching = true;

    // Chunk optimization
    private boolean enableChunkOptimization = true;

    // Entity optimization
    private boolean enableEntityOptimization = true;

    // Draw call reduction
    private boolean enableDrawCallReduction = true;

    // Maximum number of draw calls combined into a single batch
    private int maxBatchSize = 4096;

    // Render distance optimization
    private boolean renderDistanceOptimization = true;

    // GPU memory limit in megabytes
    private int gpuMemoryLimit = 512;

    // Performance overlay (toggled with F4 in-game)
    private boolean enablePerformanceOverlay = false;

    /**
     * Returns the singleton config instance.
     */
    public static PowdiConfig getInstance() {
        if (instance == null) {
            instance = new PowdiConfig();
        }
        return instance;
    }

    /**
     * Loads the configuration from disk, creating defaults if absent.
     */
    public static void load() {
        Path configPath = FabricLoader.getInstance().getConfigDir().resolve(CONFIG_FILE);

        if (Files.exists(configPath)) {
            try (Reader reader = Files.newBufferedReader(configPath)) {
                instance = GSON.fromJson(reader, PowdiConfig.class);
                PowdiMod.LOGGER.info("[Powdi] Configuration loaded from {}", configPath);
            } catch (IOException e) {
                PowdiMod.LOGGER.error("[Powdi] Failed to read config, using defaults: {}", e.getMessage());
                instance = new PowdiConfig();
            }
        } else {
            instance = new PowdiConfig();
            save();
            PowdiMod.LOGGER.info("[Powdi] Default configuration created at {}", configPath);
        }
    }

    /**
     * Saves the current configuration to disk.
     */
    public static void save() {
        Path configPath = FabricLoader.getInstance().getConfigDir().resolve(CONFIG_FILE);
        try (Writer writer = Files.newBufferedWriter(configPath)) {
            GSON.toJson(getInstance(), writer);
        } catch (IOException e) {
            PowdiMod.LOGGER.error("[Powdi] Failed to save config: {}", e.getMessage());
        }
    }

    // ---- Getters and setters ----

    public boolean isEnableGpuBatching() {
        return enableGpuBatching;
    }

    public void setEnableGpuBatching(boolean enableGpuBatching) {
        this.enableGpuBatching = enableGpuBatching;
    }

    public boolean isEnableChunkOptimization() {
        return enableChunkOptimization;
    }

    public void setEnableChunkOptimization(boolean enableChunkOptimization) {
        this.enableChunkOptimization = enableChunkOptimization;
    }

    public boolean isEnableEntityOptimization() {
        return enableEntityOptimization;
    }

    public void setEnableEntityOptimization(boolean enableEntityOptimization) {
        this.enableEntityOptimization = enableEntityOptimization;
    }

    public boolean isEnableDrawCallReduction() {
        return enableDrawCallReduction;
    }

    public void setEnableDrawCallReduction(boolean enableDrawCallReduction) {
        this.enableDrawCallReduction = enableDrawCallReduction;
    }

    public int getMaxBatchSize() {
        return maxBatchSize;
    }

    public void setMaxBatchSize(int maxBatchSize) {
        this.maxBatchSize = maxBatchSize;
    }

    public boolean isRenderDistanceOptimization() {
        return renderDistanceOptimization;
    }

    public void setRenderDistanceOptimization(boolean renderDistanceOptimization) {
        this.renderDistanceOptimization = renderDistanceOptimization;
    }

    public int getGpuMemoryLimit() {
        return gpuMemoryLimit;
    }

    public void setGpuMemoryLimit(int gpuMemoryLimit) {
        this.gpuMemoryLimit = gpuMemoryLimit;
    }

    public boolean isEnablePerformanceOverlay() {
        return enablePerformanceOverlay;
    }

    public void setEnablePerformanceOverlay(boolean enablePerformanceOverlay) {
        this.enablePerformanceOverlay = enablePerformanceOverlay;
    }
}
