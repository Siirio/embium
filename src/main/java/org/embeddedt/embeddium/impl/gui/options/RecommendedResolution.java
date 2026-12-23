package org.embeddedt.embeddium.impl.gui.options;

import com.mojang.blaze3d.platform.Monitor;
import com.mojang.blaze3d.platform.VideoMode;
import com.mojang.blaze3d.platform.Window;
import me.jellysquid.mods.sodium.client.SodiumClientMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraftforge.client.event.ScreenEvent;

import java.io.IOException;
import java.util.Optional;

/**
 * The fullscreen resolution advised on a screen larger than 1080p class: the game is limited by the pixels the GPU has
 * to fill, so the largest mode of the screen's shape that is at most 1920 wide, at its highest refresh rate. It is set
 * once for a player who never chose a mode; the slider says what a larger one costs.
 */
public final class RecommendedResolution {
    private static final int WIDTH = 1920;

    private RecommendedResolution() {}

    /** the index of the advised mode, or -1 when the screen is not larger than it */
    public static int index(Monitor monitor) {
        VideoMode largest = null;
        for (int i = 0; i < monitor.getModeCount(); i++) {
            VideoMode mode = monitor.getMode(i);
            if (largest == null || (long) mode.getWidth() * mode.getHeight() > (long) largest.getWidth() * largest.getHeight()) {
                largest = mode;
            }
        }
        if (largest == null || largest.getWidth() <= WIDTH) return -1;

        int best = -1;
        for (int i = 0; i < monitor.getModeCount(); i++) {
            VideoMode mode = monitor.getMode(i);
            // the screen's shape, within the rounding of modes such as 1366x768
            if (mode.getWidth() > WIDTH || Math.abs((double) mode.getWidth() / mode.getHeight()
                    - (double) largest.getWidth() / largest.getHeight()) > 0.01) continue;
            if (best < 0 || isBetter(mode, monitor.getMode(best))) best = i;
        }
        return best;
    }

    private static boolean isBetter(VideoMode mode, VideoMode than) {
        if (mode.getWidth() != than.getWidth()) return mode.getWidth() > than.getWidth();
        return mode.getRefreshRate() > than.getRefreshRate();
    }

    /** once, at the first title screen: a player who already chose a fullscreen mode keeps it */
    public static void onTitleScreen(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof TitleScreen) || SodiumClientMod.options().notifications.resolutionAdvised) return;

        Minecraft client = Minecraft.getInstance();
        Window window = client.getWindow();
        Monitor monitor = window.findBestMonitor();
        if (monitor == null) return;

        int index = index(monitor);
        if (index >= 0 && window.getPreferredFullscreenVideoMode().isEmpty()) {
            window.setPreferredFullscreenVideoMode(Optional.of(monitor.getMode(index)));
            window.changeFullscreenVideoMode();
            client.options.save();
        }

        SodiumClientMod.options().notifications.resolutionAdvised = true;
        try {
            SodiumClientMod.options().writeChanges();
        } catch (IOException e) {
            SodiumClientMod.logger().error("Could not save the options", e);
        }
    }
}
