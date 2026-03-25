package com.powdi.mixin;

import com.powdi.PowdiMod;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.util.Window;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Upgrades the OpenGL context from 3.2 to 4.6, enabling:
 * <ul>
 *   <li>GL 4.3: {@code glMultiDrawElementsIndirect}, compute shaders, SSBOs</li>
 *   <li>GL 4.4: Persistent mapped buffers for zero-copy uploads</li>
 *   <li>GL 4.5: Direct state access (no bind-to-edit overhead)</li>
 *   <li>GL 4.6: SPIR-V shaders, {@code gl_DrawID}, anisotropic filtering</li>
 * </ul>
 *
 * <p>Injects right before {@code glfwCreateWindow} so our hints override
 * the vanilla GL 3.2 request. RTX 3060 Ti supports GL 4.6.
 */
@Environment(EnvType.CLIENT)
@Mixin(Window.class)
public abstract class WindowMixin {

    /**
     * Overrides GL version hints right before the window is created.
     * MC sets GL 3.2 core profile, we bump it to 4.6.
     */
    @Inject(method = "<init>",
            at = @At(value = "INVOKE",
                     target = "Lorg/lwjgl/glfw/GLFW;glfwCreateWindow(IILjava/lang/CharSequence;JJ)J"))
    private void powdi$upgradeGlContext(CallbackInfo ci) {
        try {
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 4);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 6);
            PowdiMod.LOGGER.info("[Powdi] Overriding GL context to 4.6 core profile");
        } catch (Exception e) {
            PowdiMod.LOGGER.warn("[Powdi] Failed to set GL 4.6 hints: {}", e.getMessage());
        }
    }
}
