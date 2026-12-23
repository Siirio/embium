package me.jellysquid.mods.sodium.client.render.chunk;

import me.jellysquid.mods.sodium.client.gl.device.MultiDrawBatch;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What the terrain passes draw. Two cheap counters are always kept (the scene guard of the evidence harness reads
 * them): the biggest region count and draw command count of one pass since the last {@link #resetLast()}.
 * -Dembeddium.terrainStats=true additionally logs per-pass averages (regions, draw commands, triangles) every 10 s.
 * Render thread only.
 */
public final class TerrainStats {
    public static final boolean ON = Boolean.getBoolean("embeddium.terrainStats");
    private static final Logger LOGGER = LoggerFactory.getLogger("Embium/terrainStats");
    private static long passes, regions, commands, indices, windowStart = System.nanoTime();
    private static int passRegions, passCommands, lastRegions, lastDrawCommands;

    private TerrainStats() {
    }

    /** the most regions one pass drew since the last {@link #resetLast()}; 0 before any terrain was drawn */
    public static int lastRegions() {
        return lastRegions;
    }

    /** the most draw commands one pass issued since the last {@link #resetLast()} (independent of the region maximum) */
    public static int lastDrawCommands() {
        return lastDrawCommands;
    }

    /** start of a scored window */
    public static void resetLast() {
        passRegions = passCommands = lastRegions = lastDrawCommands = 0;
    }

    public static void pass() {
        passRegions = passCommands = 0;
        if (!ON) return;
        passes++;
        long now = System.nanoTime();
        if (now - windowStart < 10_000_000_000L) return;
        if (passes > 0) {
            LOGGER.info("terrain per pass over {} passes: {} regions, {} draw commands, {} k triangles",
                    passes, regions / passes, commands / passes, indices / 3 / passes / 1000);
        }
        passes = regions = commands = indices = 0;
        windowStart = now;
    }

    public static void region(MultiDrawBatch batch) {
        if (batch.size > 0) {
            passRegions++;
            passCommands += batch.size;
            if (passRegions > lastRegions) lastRegions = passRegions;
            if (passCommands > lastDrawCommands) lastDrawCommands = passCommands;
        }
        if (!ON) return;
        regions++;
        commands += batch.size;
        long sum = 0;
        for (int i = 0; i < batch.size; i++) sum += MemoryUtil.memGetInt(batch.pElementCount + ((long) i << 2));
        indices += sum;
    }
}
