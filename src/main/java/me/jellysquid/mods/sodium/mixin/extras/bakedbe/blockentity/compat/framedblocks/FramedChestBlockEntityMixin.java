package me.jellysquid.mods.sodium.mixin.extras.bakedbe.blockentity.compat.framedblocks;

import org.embeddedt.embeddium.extras.bakedbe.compat.framedblocks.FramedBlocksCompat;
import org.embeddedt.embeddium.extras.bakedbe.registry.Registry;
import org.embeddedt.embeddium.extras.bakedbe.renderer.blockentity.ext.BlockEntityExt;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xfacthd.framedblocks.common.blockentity.special.FramedChestBlockEntity;

@Mixin(value = FramedChestBlockEntity.class, remap = false)
public class FramedChestBlockEntityMixin {
    @Inject(method = "<init>", at = @At("TAIL"))
    private void embbe$register(CallbackInfo ci){

        BlockEntity be = (BlockEntity)(Object)this;
        BlockEntityExt ext = (BlockEntityExt)be;

        ext.embbe$isSupported(Registry.isSupported("chest", be));
        FramedBlocksCompat.update(be);
    }
}