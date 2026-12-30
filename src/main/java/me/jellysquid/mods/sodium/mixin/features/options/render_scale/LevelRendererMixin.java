package me.jellysquid.mods.sodium.mixin.features.options.render_scale;

import com.mojang.blaze3d.vertex.PoseStack;
import me.jellysquid.mods.sodium.client.render.FrameGeneration;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** See {@link FrameGeneration#worldMatrices}. */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void embeddium$projection(PoseStack poseStack, float partialTick, long finishNanoTime, boolean renderBlockOutline,
                                      Camera camera, GameRenderer gameRenderer, LightTexture lightTexture, Matrix4f projection,
                                      CallbackInfo ci) {
        FrameGeneration.worldMatrices(projection, poseStack.last().pose());
    }
}
