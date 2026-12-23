package me.jellysquid.mods.sodium.client.render.chunk.data;

/**
 * The box of a section mesh's vertices, in whole blocks from the section's origin, as one int: five bits a side, the
 * lower corner from -8 and the upper corner from -7. The GPU culling shader reads it with the same layout.
 */
public final class SectionBounds {
    /** a mesh with a vertex outside what the int holds: never culled */
    public static final int UNBOUNDED = -1;

    private static final int LOW = -8, HIGH = 24;

    private SectionBounds() {
    }

    public static int pack(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        // written so that a NaN coordinate counts as outside
        if (!(minX >= LOW && minY >= LOW && minZ >= LOW && maxX <= HIGH && maxY <= HIGH && maxZ <= HIGH)) {
            return UNBOUNDED;
        }

        return lower(minX) | lower(minY) << 5 | lower(minZ) << 10 | upper(maxX) << 15 | upper(maxY) << 20 | upper(maxZ) << 25;
    }

    /** The box around both. */
    public static int union(int a, int b) {
        if (a == UNBOUNDED || b == UNBOUNDED) {
            return UNBOUNDED;
        }

        int result = 0;

        for (int shift = 0; shift < 30; shift += 5) {
            int first = (a >>> shift) & 31, second = (b >>> shift) & 31;
            result |= (shift < 15 ? Math.min(first, second) : Math.max(first, second)) << shift;
        }

        return result;
    }

    private static int lower(float value) {
        return Math.min(31, (int) Math.floor(value) - LOW);
    }

    private static int upper(float value) {
        return Math.max(0, (int) Math.ceil(value) - LOW - 1);
    }
}
