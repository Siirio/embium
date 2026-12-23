package me.jellysquid.mods.sodium.mixin.extras.bakedbe.blockentity.compat.lootr;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import org.embeddedt.embeddium.extras.bakedbe.registry.Registry;
import org.embeddedt.embeddium.extras.bakedbe.renderer.blockentity.ext.BlockEntityExt;
import org.embeddedt.embeddium.extras.bakedbe.renderer.misc.RenderModeManager;
import org.embeddedt.embeddium.extras.bakedbe.renderer.misc.RenderModeManager.RenderMode;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity.AnimationStatus;
import net.minecraft.world.level.block.state.BlockState;
import noobanidus.mods.lootr.block.entities.LootrShulkerBlockEntity;

@Pseudo
@Mixin(value = LootrShulkerBlockEntity.class, remap = false)
public abstract class LootrShulkerBoxBlockEntityMixin {
    @Inject(method = "<init>", at = @At("TAIL"))
    private void embbe$register(CallbackInfo ci){
        
        BlockEntity be = (BlockEntity)(Object)this;
        BlockEntityExt ext = (BlockEntityExt)be;
        
        ext.embbe$isSupported(Registry.isSupported("shulker_box", be));
        ext.embbe$hasSpecialRenderer(true);
    }

    @Inject(method = "updateAnimation", at = @At("HEAD"))
    private void embbe$lidAnimateTick(final Level level, final BlockPos pos, final BlockState state, CallbackInfo ci) {
        LootrShulkerBlockEntity be = (LootrShulkerBlockEntity)(Object)this;

        BlockEntityExt ext = (BlockEntityExt)be;
        if(!ext.embbe$isSupported() || !ext.embbe$isEnabled()) return;

        if(be.getAnimationStatus() != AnimationStatus.CLOSED){
            RenderModeManager.setRenderModeDelayed(be, RenderMode.ENTITY, be.getBlockPos());
        }
        else{
            RenderModeManager.setRenderModeDelayed(be, RenderMode.TERRAIN, be.getBlockPos());
        }
    }
}
