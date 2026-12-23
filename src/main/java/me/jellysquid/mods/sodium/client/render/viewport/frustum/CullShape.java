package me.jellysquid.mods.sodium.client.render.viewport.frustum;

public final class CullShape {
    public static final int MAX_PLANES = 13;

    public final float[] planes = new float[MAX_PLANES * 4];
    public int planeCount;
    public boolean rejects;
    public double rejectDistance;
    public boolean accepts;
    public double acceptDistance;

    public void clear() {
        this.planeCount = 0;
        this.rejects = false;
        this.rejectDistance = 0.0;
        this.accepts = false;
        this.acceptDistance = 0.0;
    }
}
