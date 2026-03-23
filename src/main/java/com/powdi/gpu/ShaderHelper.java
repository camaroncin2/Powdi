package com.powdi.gpu;

import com.powdi.PowdiMod;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Utility class for loading, compiling and linking GLSL shaders.
 *
 * <p>Shaders are read from the mod's resource path
 * ({@code assets/powdi/shaders/}).
 */
@Environment(EnvType.CLIENT)
public class ShaderHelper {

    private ShaderHelper() {}

    /**
     * Loads and compiles a GLSL shader from the mod's resources.
     *
     * @param resourcePath classpath resource path (e.g. {@code assets/powdi/shaders/chunk_batch.vsh})
     * @param shaderType   {@link GL20#GL_VERTEX_SHADER} or {@link GL20#GL_FRAGMENT_SHADER}
     * @return compiled shader id, or {@code -1} on failure
     */
    public static int loadShader(String resourcePath, int shaderType) {
        String source = readResource(resourcePath);
        if (source == null) {
            PowdiMod.LOGGER.error("[Powdi] Shader source not found: {}", resourcePath);
            return -1;
        }

        int shaderId = GL20.glCreateShader(shaderType);
        GL20.glShaderSource(shaderId, source);
        GL20.glCompileShader(shaderId);

        if (GL20.glGetShaderi(shaderId, GL20.GL_COMPILE_STATUS) == GL11.GL_FALSE) {
            String log = GL20.glGetShaderInfoLog(shaderId);
            PowdiMod.LOGGER.error("[Powdi] Shader compilation failed ({}): {}", resourcePath, log);
            GL20.glDeleteShader(shaderId);
            return -1;
        }

        PowdiMod.LOGGER.debug("[Powdi] Shader compiled: {}", resourcePath);
        return shaderId;
    }

    /**
     * Links a vertex shader and a fragment shader into a program.
     *
     * @param vertexShaderId   compiled vertex shader id
     * @param fragmentShaderId compiled fragment shader id
     * @return program id, or {@code -1} on failure
     */
    public static int createProgram(int vertexShaderId, int fragmentShaderId) {
        if (vertexShaderId == -1 || fragmentShaderId == -1) {
            return -1;
        }

        int programId = GL20.glCreateProgram();
        GL20.glAttachShader(programId, vertexShaderId);
        GL20.glAttachShader(programId, fragmentShaderId);
        GL20.glLinkProgram(programId);

        if (GL20.glGetProgrami(programId, GL20.GL_LINK_STATUS) == GL11.GL_FALSE) {
            String log = GL20.glGetProgramInfoLog(programId);
            PowdiMod.LOGGER.error("[Powdi] Shader program linking failed: {}", log);
            GL20.glDeleteProgram(programId);
            return -1;
        }

        // Detach shaders after successful linking – they are no longer needed
        GL20.glDetachShader(programId, vertexShaderId);
        GL20.glDetachShader(programId, fragmentShaderId);

        return programId;
    }

    /**
     * Loads the chunk-batch shader program from the built-in resources.
     *
     * @return program id, or {@code -1} if compilation/linking failed
     */
    public static int loadChunkBatchProgram() {
        int vert = loadShader("assets/powdi/shaders/chunk_batch.vsh", GL20.GL_VERTEX_SHADER);
        int frag = loadShader("assets/powdi/shaders/chunk_batch.fsh", GL20.GL_FRAGMENT_SHADER);
        int program = createProgram(vert, frag);

        // Shaders can be deleted after linking
        if (vert != -1) GL20.glDeleteShader(vert);
        if (frag != -1) GL20.glDeleteShader(frag);

        return program;
    }

    /**
     * Deletes a shader program.
     *
     * @param programId the program to delete
     */
    public static void deleteProgram(int programId) {
        if (programId > 0) {
            GL20.glDeleteProgram(programId);
        }
    }

    // ---- Internal helpers ----

    private static String readResource(String path) {
        try (InputStream is = ShaderHelper.class.getClassLoader().getResourceAsStream(path)) {
            if (is == null) return null;
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            PowdiMod.LOGGER.error("[Powdi] Failed to read resource {}: {}", path, e.getMessage());
            return null;
        }
    }
}
