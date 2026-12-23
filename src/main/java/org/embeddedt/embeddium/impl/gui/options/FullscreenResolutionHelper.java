package org.embeddedt.embeddium.impl.gui.options;

import com.mojang.blaze3d.platform.Monitor;
import com.mojang.blaze3d.platform.VideoMode;
import com.mojang.blaze3d.platform.Window;
import me.jellysquid.mods.sodium.client.gui.SodiumGameOptionPages;
import me.jellysquid.mods.sodium.client.gui.options.OptionImpact;
import me.jellysquid.mods.sodium.client.gui.options.OptionImpl;
import net.minecraft.ChatFormatting;
import me.jellysquid.mods.sodium.client.gui.options.control.ControlValueFormatter;
import me.jellysquid.mods.sodium.client.gui.options.control.SliderControl;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.fml.ModList;
import org.embeddedt.embeddium.client.gui.options.StandardOptions;

import java.util.Optional;

/**
 * Helper class to avoid breaking lambda offsets in main option pages class.
 */
public class FullscreenResolutionHelper {
    public static boolean isFullscreenResAlreadyAdded() {
        return ModList.get().isLoaded("embeddium_extra") || ModList.get().isLoaded("rubidium_extra");
    }

    public static OptionImpl<?, ?> createFullScreenResolutionOption() {
        Window window = Minecraft.getInstance().getWindow();
        Monitor monitor = window.findBestMonitor();
        int maxMode;
        if (monitor != null) {
            maxMode = monitor.getModeCount() - 1;
        } else {
            maxMode = -1;
        }
        int advised = monitor != null ? RecommendedResolution.index(monitor) : -1;
        ControlValueFormatter formatter = value -> {
            if (monitor == null) {
                return Component.translatable("options.fullscreen.unavailable");
            }
            Component mode = value == -1 ? Component.translatable("options.fullscreen.current")
                    : Component.literal(monitor.getMode(value).toString());
            if (advised < 0) {
                return mode;
            }
            if (value == advised) {
                return Component.translatable("embeddium.options.fullscreen.resolution.recommended", mode).withStyle(ChatFormatting.GREEN);
            }
            // "current" is the desktop's own resolution, larger than the advised one here
            boolean heavier = value == -1 || pixels(monitor.getMode(value)) > pixels(monitor.getMode(advised));
            return heavier ? Component.translatable("embeddium.options.fullscreen.resolution.slower", mode).withStyle(ChatFormatting.RED) : mode;
        };
        return OptionImpl.createBuilder(int.class, SodiumGameOptionPages.getVanillaOpts())
                .setId(StandardOptions.Option.FULLSCREEN_RESOLUTION)
                .setName(Component.translatable("options.fullscreen.resolution"))
                .setTooltip(advised < 0 ? Component.translatable("embeddium.options.fullscreen.resolution.tooltip")
                        : Component.translatable("embeddium.options.fullscreen.resolution.tooltip.advised", monitor.getMode(advised).toString()))
                .setImpact(OptionImpact.HIGH)
                .setControl(option -> new SliderControl(option, -1, maxMode, 1, formatter))
                .setBinding((opts, value) -> {
                    if (monitor != null) {
                        window.setPreferredFullscreenVideoMode(value == -1 ? Optional.empty() : Optional.of(monitor.getMode(value)));
                        window.changeFullscreenVideoMode();
                    }
                }, (opts) -> monitor != null ? window.getPreferredFullscreenVideoMode().map(monitor::getVideoModeIndex).orElse(-1) : -1)
                .build();
    }

    private static long pixels(VideoMode mode) {
        return (long) mode.getWidth() * mode.getHeight();
    }
}
