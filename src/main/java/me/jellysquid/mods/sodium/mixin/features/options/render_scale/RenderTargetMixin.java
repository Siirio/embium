package me.jellysquid.mods.sodium.mixin.features.options.render_scale;

import com.mojang.blaze3d.pipeline.RenderTarget;
import me.jellysquid.mods.sodium.client.render.RenderScale;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Vanilla rebinds the main target without setting the viewport after drawing into a window-sized one. */
@Mixin(RenderTarget.class)
public abstract class RenderTargetMixin {
    @ModifyVariable(method = "_bindWrite", at = @At("HEAD"), argsOnly = true)
    private boolean embeddium$viewport(boolean setViewport) {
        return setViewport || RenderScale.needsViewport(this);
    }
}
