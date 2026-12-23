package me.jellysquid.mods.sodium.mixin.extras.bakedbe.blockentity.compat.lootr;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import org.embeddedt.embeddium.extras.bakedbe.renderer.blockentity.ext.BlockEntityExt;
import org.embeddedt.embeddium.extras.bakedbe.renderer.misc.RenderModeManager;
import org.embeddedt.embeddium.extras.bakedbe.renderer.misc.RenderModeManager.RenderMode;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import noobanidus.mods.lootr.block.entities.LootrChestBlockEntity;

@Pseudo
@Mixin(value = LootrChestBlockEntity.class, remap = false)
public abstract class LootrChestBlockEntityMixin {
    @Inject(method = "<init>", at = @At("TAIL"))
    private void embbe$register(CallbackInfo ci){
        
        BlockEntity be = (BlockEntity)(Object)this;
        BlockEntityExt ext = (BlockEntityExt)be;
        
        ext.embbe$hasSpecialRenderer(true);
    }

    @Inject(method = "lootrLidAnimateTick", at = @At("HEAD"))
    private static <T extends BlockEntity> void embbe$lidAnimateTick(Level level, BlockPos pos, BlockState state, T blockEntity, CallbackInfo ci) {
        LootrChestBlockEntity be = (LootrChestBlockEntity)blockEntity;

        BlockEntityExt ext = (BlockEntityExt)be;
        if(!ext.embbe$isSupported() || !ext.embbe$isEnabled()) return;

        if(be.getOpenNess(0.5f) > 0.0001){
            RenderModeManager.setRenderModeDelayed(ext, RenderMode.ENTITY, pos);
        }
        else{
            RenderModeManager.setRenderModeDelayed(ext, RenderMode.TERRAIN, pos);
        }
    }
}
