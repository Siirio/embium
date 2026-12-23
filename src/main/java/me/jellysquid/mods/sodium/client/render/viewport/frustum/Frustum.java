package me.jellysquid.mods.sodium.client.render.viewport.frustum;

public interface Frustum {
    boolean testAab(float minX, float minY, float minZ, float maxX, float maxY, float maxZ);

    default boolean containsAab(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        return false;
    }

    /**
     * Writes the six planes (a, b, c, d; a point is inside when ax + by + cz >= -d) that {@link #testAab} tests, in
     * camera space. False when this frustum is not made of planes it knows.
     */
    default boolean planes(float[] out) {
        return false;
    }

    default boolean shape(CullShape out) {
        return false;
    }
}
