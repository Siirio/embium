package me.jellysquid.mods.sodium.mixin.features.render.entity.item_lod;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ItemEntityRenderer.class)
public abstract class ItemEntityRendererMixin extends EntityRenderer<ItemEntity> {
    protected ItemEntityRendererMixin(EntityRendererProvider.Context context) {
        super(context);
    }

    // Flerovium's distance budget for decorative stack copies, measured from the actual camera.
    @ModifyExpressionValue(method = "render(Lnet/minecraft/world/entity/item/ItemEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/ItemEntityRenderer;getRenderAmount(Lnet/minecraft/world/item/ItemStack;)I"),
            require = 0)
    private int embium$limitStackCopies(int copies, ItemEntity entity) {
        if (copies <= 1 || this.entityRenderDispatcher.camera == null) {
            return copies;
        }
        double distanceSquared = this.entityRenderDispatcher.distanceToSqr(entity);
        if (distanceSquared >= 360.0) return 1;
        if (distanceSquared >= 180.0) return Math.min(copies, 2);
        if (distanceSquared >= 120.0) return Math.min(copies, 3);
        if (distanceSquared >= 90.0) return Math.min(copies, 4);
        return copies;
    }
}
