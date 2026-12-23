package me.jellysquid.mods.sodium.mixin.features.render.world.breaking;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelRenderer.class)
public abstract class BreakingProgressMixin {
    @Shadow(remap = false) public abstract Frustum getFrustum();

    // Only filter the crack overlay. The map and the block entity pass still see all progress.
    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", remap = false,
            target = "Lit/unimi/dsi/fastutil/longs/Long2ObjectMap$Entry;getValue()Ljava/lang/Object;"), require = 0)
    private Object embium$visibleCracks(Long2ObjectMap.Entry<?> entry, Operation<Object> original) {
        Frustum view = getFrustum();
        if (view != null) {
            long key = entry.getLongKey();
            double x = BlockPos.getX(key), y = BlockPos.getY(key), z = BlockPos.getZ(key);
            // Allow overhangs and shader animation beyond the block itself.
            if (!view.isVisible(new AABB(x - 1, y - 1, z - 1, x + 2, y + 2, z + 2))) return null;
        }
        return original.call(entry);
    }
}
