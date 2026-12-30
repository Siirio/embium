package me.jellysquid.mods.sodium.mixin.features.options.render_scale;

import me.jellysquid.mods.sodium.client.render.FrameGeneration;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** See {@link FrameGeneration}. */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/pipeline/RenderTarget;blitToScreen(II)V"))
    private void embeddium$generateFrames(CallbackInfo ci) {
        FrameGeneration.present();
    }
}
