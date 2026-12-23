package me.jellysquid.mods.sodium.mixin.features.gui.toasts;

import net.minecraft.client.gui.components.toasts.ToastComponent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Deque;
import java.util.List;

@Mixin(ToastComponent.class)
public abstract class ToastComponentMixin {
    @Shadow @Final private List<?> visible;
    @Shadow @Final private Deque<?> queued;

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void embium$skipIdleToasts(CallbackInfo ci) {
        if (visible.isEmpty() && queued.isEmpty()) ci.cancel();
    }
}
