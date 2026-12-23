package me.jellysquid.mods.sodium.mixin.extras.bakedbe.blockentity.renderers;

import java.util.Map;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.level.block.entity.BlockEntityType;
import org.spongepowered.asm.mixin.Shadow;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;

import org.embeddedt.embeddium.extras.bakedbe.compat.signs.ModdedSignsDetection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = BlockEntityRenderDispatcher.class)
public class BlockEntityRenderDispatcherMixin {
    @Shadow
    private Map<BlockEntityType<?>, BlockEntityRenderer<?>> renderers;

    @Inject(
        method = "onResourceManagerReload",
        at = @At("RETURN")
    )
    private void embbe$onResourceManagerReload(CallbackInfo ci) {
        ModdedSignsDetection.init(this.renderers);
    }
}
