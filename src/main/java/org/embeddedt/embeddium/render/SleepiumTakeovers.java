package org.embeddedt.embeddium.render;

import java.util.Set;

/**
 * Parts Sleepium does in Embium's place, named in the property {@code sleepium.takes} that it sets while the mixin
 * plugins load. Read after that: from the plugin's mixin list and from code that runs in game.
 */
public final class SleepiumTakeovers {
    private static final Set<String> TAKEN = Set.of(System.getProperty("sleepium.takes", "").split(","));

    private SleepiumTakeovers() {}

    /** set by Sleepium's builder mixin when its quad drawing applies; null otherwise */
    public static QuadSink quads;

    public static boolean takes(String what) {
        if (!TAKEN.contains(what)) return false;
        // Sleepium's answer whether its replacement really applies (it gives way to third mods)
        try {
            return (boolean) Class.forName("dev.lull.optsupport.Takeovers", true, SleepiumTakeovers.class.getClassLoader())
                    .getMethod("applies", String.class).invoke(null, what);
        } catch (ClassNotFoundException | NoSuchMethodException e) {
            return true;   // a Sleepium without the question: its list is the answer
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Sleepium did not answer whether it takes " + what, e);
        }
    }
}
