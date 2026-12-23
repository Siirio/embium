package me.jellysquid.mods.sodium.mixin.extras.bakedbe.blockentity.renderers.sign;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.PoseStack.Pose;
import org.embeddedt.embeddium.extras.bakedbe.compat.ModCompat;
import org.embeddedt.embeddium.extras.bakedbe.config.SettingsManager;
import org.embeddedt.embeddium.extras.bakedbe.renderer.misc.RenderModeManager;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.SignRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.WoodType;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({SignRenderer.class})
public abstract class AbstractSignRendererMixin {
   @Inject(
      method = {"renderSignText"},
      at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/client/renderer/blockentity/SignRenderer;translateSignText(Lcom/mojang/blaze3d/vertex/PoseStack;ZLnet/minecraft/world/phys/Vec3;)V"),
      cancellable = true
   )
   public void embbe$cancelSignText(
      BlockPos blockPos, SignText signText, PoseStack poseStack, MultiBufferSource multiBufferSource, int i, int j, int k, boolean bl, CallbackInfo ci
   ) {
      // Vanilla has already positioned this side. Only the cancelled path needs our pop.
      if (SettingsManager.SIGN_TEXT_CULLING.getValue() && (ModCompat.isShadowPass() || !embbe$isFacingCamera(poseStack))) {
         poseStack.popPose();
         ci.cancel();
      }
   }

   @WrapWithCondition(
      method = {"renderSignWithText"},
      at = {@At(
         value = "INVOKE",
         target = "Lnet/minecraft/client/renderer/blockentity/SignRenderer;renderSign(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IILnet/minecraft/world/level/block/state/properties/WoodType;Lnet/minecraft/client/model/Model;)V"
      )}
   )
   private boolean embbe$renderSignModel(
      SignRenderer instance,
      PoseStack poseStack,
      MultiBufferSource bufferSource,
      int light,
      int overlay,
      WoodType woodType,
      Model model,
      @Local(argsOnly = true) SignBlockEntity signBlockEntity
   ) {
      return !RenderModeManager.isBaked(signBlockEntity);
   }

   @Unique
   private static boolean embbe$isFacingCamera(PoseStack poseStack) {
      Pose topPose = poseStack.last();
      Matrix4f pose = topPose.pose();
      Matrix3f normal = topPose.normal();
      return Math.fma(normal.m20(), pose.m30(), Math.fma(normal.m21(), pose.m31(), normal.m22() * pose.m32())) < 0.0F;
   }
}
