package me.jellysquid.mods.sodium.mixin.extras.bakedbe.widths;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.blockentity.SignRenderer;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.level.block.entity.SignText;
import org.embeddedt.embeddium.extras.bakedbe.renderer.blockentity.sign.ext.SignTextExt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SignRenderer.class)
public abstract class SignWidthMixin {
    @Unique private final Object embium$fontGeneration = new Object();

    @WrapOperation(method = "renderSignText", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/Font;width(Lnet/minecraft/util/FormattedCharSequence;)I"), require = 0)
    private int embium$measure(Font font, FormattedCharSequence line, Operation<Integer> measure,
                               @Local(argsOnly = true) SignText text) {
        if (!RenderSystem.isOnRenderThread() || font.getClass() != Font.class) return measure.call(font, line);
        var cache = ((SignTextExt) (Object) text).embium$widths();
        int width = cache.find(embium$fontGeneration, line);
        if (width >= 0) return width;
        width = measure.call(font, line);
        cache.remember(embium$fontGeneration, line, width);
        return width;
    }
}
