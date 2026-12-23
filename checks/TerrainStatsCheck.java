import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import me.jellysquid.mods.sodium.client.gl.device.MultiDrawBatch;
import me.jellysquid.mods.sodium.client.render.chunk.TerrainStats;

/**
 * W1 (spec: workstations/SleepiumContinued/goals/wave1-test-spec.md): the scene guard reads what the terrain passes drew
 * through {@code TerrainStats.lastRegions()} and {@code lastDrawCommands()}, also when the log switch
 * (-Dembeddium.terrainStats) is OFF. This check runs with it OFF and drives the existing {@code pass()} and
 * {@code region(MultiDrawBatch)} the way DefaultChunkRenderer does. The three new methods are reached by reflection so
 * the file compiles before they exist; a missing method is the failure message.
 *
 * Meaning fixed here: the two numbers are, per pass, the biggest value seen since the last {@code resetLast()} (so
 * a small empty translucent pass after a big solid pass does not hide that terrain was drawn). A harness calls
 * {@code resetLast()} at the start of a scored window and reads both at its end.
 */
public final class TerrainStatsCheck {
    private static final String CLASS = "me.jellysquid.mods.sodium.client.render.chunk.TerrainStats";

    public static void main(String[] args) {
        check(!TerrainStats.ON, "this check needs the log switch OFF (do not pass -Dembeddium.terrainStats)");

        call("resetLast");
        check(read("lastRegions") == 0 && read("lastDrawCommands") == 0, "after resetLast and before any pass: 0 and 0");

        MultiDrawBatch three = batch(3);
        MultiDrawBatch five = batch(5);
        MultiDrawBatch nine = batch(9);
        try {
            // a solid pass of two regions, 3 and 5 commands
            TerrainStats.pass();
            TerrainStats.region(three);
            TerrainStats.region(five);
            check(read("lastRegions") == 2, "2 regions after the pass, with the switch off, was " + read("lastRegions"));
            check(read("lastDrawCommands") == 8, "8 commands after the pass, was " + read("lastDrawCommands"));

            // an empty translucent pass right after must not erase it
            TerrainStats.pass();
            check(read("lastRegions") == 2 && read("lastDrawCommands") == 8,
                    "an empty later pass keeps the window's biggest: " + read("lastRegions") + " / " + read("lastDrawCommands"));

            // a smaller pass in regions but bigger in commands raises only the commands
            TerrainStats.pass();
            TerrainStats.region(nine);
            check(read("lastRegions") == 2, "regions stay at the biggest pass, was " + read("lastRegions"));
            check(read("lastDrawCommands") == 9, "commands rise to 9, was " + read("lastDrawCommands"));

            // the window starts again: the sky scene reads 0 and 0 even after earlier terrain
            call("resetLast");
            check(read("lastRegions") == 0 && read("lastDrawCommands") == 0, "resetLast clears both");
            TerrainStats.pass();
            TerrainStats.pass();
            check(read("lastRegions") == 0 && read("lastDrawCommands") == 0, "passes that drew nothing read 0 and 0");

            // a batch with 0 commands is not drawn terrain
            MultiDrawBatch empty = batch(0);
            try {
                TerrainStats.pass();
                TerrainStats.region(empty);
                check(read("lastDrawCommands") == 0, "an empty batch adds no commands");
            } finally {
                empty.delete();
            }
        } finally {
            three.delete();
            five.delete();
            nine.delete();
        }
        System.out.println("TerrainStatsCheck passed");
    }

    private static MultiDrawBatch batch(int size) {
        MultiDrawBatch b = new MultiDrawBatch(Math.max(size, 1));
        b.size = size;
        for (int i = 0; i < size; i++) org.lwjgl.system.MemoryUtil.memPutInt(b.pElementCount + ((long) i << 2), 6);
        return b;
    }

    private static int read(String name) {
        Object value = call(name);
        check(value instanceof Integer, "TerrainStats." + name + " must return int, returned " + value);
        return (Integer) value;
    }

    private static Object call(String name) {
        Method method;
        try {
            method = Class.forName(CLASS).getMethod(name);
        } catch (NoSuchMethodException e) {
            throw new AssertionError("missing public static method TerrainStats." + name + "()", e);
        } catch (ClassNotFoundException e) {
            throw new AssertionError("missing class " + CLASS, e);
        }
        check(java.lang.reflect.Modifier.isStatic(method.getModifiers()), "TerrainStats." + name + " must be static");
        try {
            return method.invoke(null);
        } catch (IllegalAccessException e) {
            throw new AssertionError("TerrainStats." + name + " must be public", e);
        } catch (InvocationTargetException e) {
            throw new AssertionError("TerrainStats." + name + " threw " + e.getCause(), e.getCause());
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
