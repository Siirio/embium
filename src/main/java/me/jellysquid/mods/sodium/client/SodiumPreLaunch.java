package me.jellysquid.mods.sodium.client;

import me.jellysquid.mods.sodium.client.compatibility.checks.EarlyDriverScanner;
import me.jellysquid.mods.sodium.client.compatibility.environment.probe.GraphicsAdapterProbe;
import me.jellysquid.mods.sodium.client.compatibility.workarounds.Workarounds;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.fml.loading.FMLPaths;
import org.embeddedt.embeddium.config.ShaderDefaults;
import org.apache.logging.log4j.LogManager;

import java.io.IOException;

public class SodiumPreLaunch {
    public static void onPreLaunch() {
        if(FMLLoader.getDist() == Dist.CLIENT) {
            GraphicsAdapterProbe.findAdapters();
            EarlyDriverScanner.scanDrivers();
            Workarounds.init();
            if (FMLLoader.getLoadingModList().getModFileById("oculus") != null) {
                try {
                    ShaderDefaults.initialize(FMLPaths.CONFIGDIR.get());
                } catch (IOException e) {
                    LogManager.getLogger("Embium").warn("Could not set the initial shadow distance", e);
                }
            }
        }
    }
}