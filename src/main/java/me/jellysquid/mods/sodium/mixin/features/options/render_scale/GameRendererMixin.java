package me.jellysquid.mods.sodium.mixin.features.options.render_scale;

import me.jellysquid.mods.sodium.client.render.FrameGeneration;
import me.jellysquid.mods.sodium.client.render.RenderScale;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** See {@link RenderScale}. */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void embeddium$scaleDown(CallbackInfo ci) {
        RenderScale.begin();
    }

    @Inject(method = "renderLevel", at = @At("RETURN"))
    private void embeddium$scaleUp(CallbackInfo ci) {
        RenderScale.end();
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel(Lcom/mojang/blaze3d/vertex/PoseStack;FJZLnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/GameRenderer;Lnet/minecraft/client/renderer/LightTexture;Lorg/joml/Matrix4f;)V"))
    private void embeddium$captureWorld(CallbackInfo ci) {
        FrameGeneration.captureWorld();
    }
}
