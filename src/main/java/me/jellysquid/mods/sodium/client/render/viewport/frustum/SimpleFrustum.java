package me.jellysquid.mods.sodium.client.render.viewport.frustum;

import org.joml.FrustumIntersection;
import org.joml.Matrix4fc;

public final class SimpleFrustum implements Frustum {
    private final FrustumIntersection frustum;

    /** The matrix {@code frustum} was set from, or null when unknown. */
    private final Matrix4fc matrix;

    public SimpleFrustum(FrustumIntersection frustumIntersection) {
        this(frustumIntersection, null);
    }

    public SimpleFrustum(FrustumIntersection frustumIntersection, Matrix4fc matrix) {
        this.frustum = frustumIntersection;
        this.matrix = matrix;
    }

    /** The planes as {@code FrustumIntersection.set} computes them, bit for bit. */
    @Override
    public boolean planes(float[] out) {
        Matrix4fc m = this.matrix;

        if (m == null) {
            return false;
        }

        plane(out, 0, m.m03() + m.m00(), m.m13() + m.m10(), m.m23() + m.m20(), m.m33() + m.m30());
        plane(out, 4, m.m03() - m.m00(), m.m13() - m.m10(), m.m23() - m.m20(), m.m33() - m.m30());
        plane(out, 8, m.m03() + m.m01(), m.m13() + m.m11(), m.m23() + m.m21(), m.m33() + m.m31());
        plane(out, 12, m.m03() - m.m01(), m.m13() - m.m11(), m.m23() - m.m21(), m.m33() - m.m31());
        plane(out, 16, m.m03() + m.m02(), m.m13() + m.m12(), m.m23() + m.m22(), m.m33() + m.m32());
        plane(out, 20, m.m03() - m.m02(), m.m13() - m.m12(), m.m23() - m.m22(), m.m33() - m.m32());

        return true;
    }

    private static void plane(float[] out, int at, float a, float b, float c, float d) {
        float scale = 1.0f / (float) Math.sqrt(a * a + b * b + c * c);

        out[at] = a * scale;
        out[at + 1] = b * scale;
        out[at + 2] = c * scale;
        out[at + 3] = d * scale;
    }

    @Override
    public boolean testAab(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        return this.frustum.testAab(minX, minY, minZ, maxX, maxY, maxZ);
    }

    @Override
    public boolean containsAab(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        return this.frustum.intersectAab(minX, minY, minZ, maxX, maxY, maxZ) == FrustumIntersection.INSIDE;
    }
}
