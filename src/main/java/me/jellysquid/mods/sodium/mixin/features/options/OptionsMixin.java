package me.jellysquid.mods.sodium.mixin.features.options;

import net.minecraft.client.CloudStatus;
import net.minecraft.client.GraphicsStatus;
import net.minecraft.client.Options;
import net.minecraft.client.ParticleStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Options.class)
public class OptionsMixin {
    @Unique
    private boolean embium$videoDefaultsApplied;

    // Save the marker together with the settings, including when the player edits them.
    @Inject(method = "processOptions", at = @At("TAIL"))
    private void embium$processDefaults(Options.FieldAccess fields, CallbackInfo ci) {
        embium$videoDefaultsApplied = fields.process("embiumVideoDefaultsApplied", embium$videoDefaultsApplied);
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void embium$applyVideoDefaults(CallbackInfo ci) {
        if (embium$videoDefaultsApplied) {
            return;
        }

        Options options = (Options) (Object) this;
        options.framerateLimit().set(260); // Minecraft's unlimited setting
        options.enableVsync().set(false);
        options.renderDistance().set(12);
        options.simulationDistance().set(8);
        options.particles().set(ParticleStatus.DECREASED);
        options.graphicsMode().set(GraphicsStatus.FANCY);
        options.mipmapLevels().set(0);
        options.entityShadows().set(false);
        options.cloudStatus().set(CloudStatus.OFF);
        embium$videoDefaultsApplied = true;
    }
}
