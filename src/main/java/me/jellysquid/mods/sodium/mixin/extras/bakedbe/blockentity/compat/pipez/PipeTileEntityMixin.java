package me.jellysquid.mods.sodium.mixin.extras.bakedbe.blockentity.compat.pipez;

import de.maxhenkel.pipez.blocks.tileentity.PipeTileEntity;
import org.embeddedt.embeddium.extras.bakedbe.registry.Registry;
import org.embeddedt.embeddium.extras.bakedbe.renderer.blockentity.ext.BlockEntityExt;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(value = PipeTileEntity.class, remap = false)
public class PipeTileEntityMixin {
    @Inject(method = "<init>", at = @At("TAIL"))
    public void embbe$register(CallbackInfo ci){

        BlockEntity be = (BlockEntity)(Object)this;
        BlockEntityExt ext = (BlockEntityExt)be;

        ext.embbe$hasSpecialRenderer(true);
        ext.embbe$isSupported(Registry.isSupported("pipez_pipes", be));
    }
}