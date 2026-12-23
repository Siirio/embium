package me.jellysquid.mods.sodium.client.render.chunk.occlusion;

import me.jellysquid.mods.sodium.client.render.chunk.RenderSection;
import me.jellysquid.mods.sodium.client.render.viewport.CameraTransform;
import me.jellysquid.mods.sodium.client.render.viewport.Viewport;
import org.embeddedt.embeddium.extras.EmbyConfig;

import java.util.Arrays;

/**
 * Keeps what the last walk of the section graph handed its visitor, and hands the next visitor the same, in the same
 * order, when everything the walk reads is bit for bit what it was: the camera, the frustum planes, the search distance,
 * the culling settings, and the graph (the owner calls {@link #invalidate} when a section is added or removed or its
 * visibility data changes). Visitors read a section's flags, pending update and build token themselves, so those may
 * differ between the walk and its replay.
 *
 * <p>A walk whose frustum does not report its planes (the shader mod's shadow frustums) or that uses another mod's
 * distance filter cannot be compared: it runs, and the record of the last comparable walk stays.
 *
 * <p>-Dembeddium.noWalkReplay=true switches it off.
 */
public final class WalkReplay implements OcclusionCuller.Visitor {
    public static final boolean ENABLED = !Boolean.getBoolean("embeddium.noWalkReplay");

    private float[] planes = new float[24];
    private float[] nextPlanes = new float[24];
    private double cameraX, cameraY, cameraZ;
    private float searchDistance;
    private boolean useOcclusionCulling;
    private boolean angleCulling;

    private RenderSection[] sections = new RenderSection[256];
    private boolean[] visible = new boolean[256];
    private int count;

    /** The visits above are a whole walk of the inputs above, on the present graph. */
    private boolean recorded;
    private OcclusionCuller.Visitor target;

    /** The walk this one records and replays. */
    @FunctionalInterface
    public interface Walk {
        void findVisible(OcclusionCuller.Visitor visitor, Viewport viewport, float searchDistance,
                         boolean useOcclusionCulling, int frame);
    }

    public void invalidate() {
        this.recorded = false;
    }

    /** Hands the visitor what {@code walk} would, running it only when an input is different. */
    public void findVisible(Walk walk, OcclusionCuller.Visitor visitor, Viewport viewport, float searchDistance,
                            boolean useOcclusionCulling, int frame) {
        if (!OcclusionCuller.usesDefaultDistanceFilter() || !viewport.frustumPlanes(this.nextPlanes)) {
            walk.findVisible(visitor, viewport, searchDistance, useOcclusionCulling, frame);
            return;
        }

        CameraTransform camera = viewport.getTransform();

        if (this.recorded && this.matches(camera, searchDistance, useOcclusionCulling)) {
            this.replay(visitor, frame);
            return;
        }

        float[] previousPlanes = this.planes;
        this.planes = this.nextPlanes;
        this.nextPlanes = previousPlanes;
        this.cameraX = camera.x;
        this.cameraY = camera.y;
        this.cameraZ = camera.z;
        this.searchDistance = searchDistance;
        this.useOcclusionCulling = useOcclusionCulling;
        this.angleCulling = EmbyConfig.occlusionAngleCullingCache;

        int previousCount = this.count;
        this.recorded = false;
        this.count = 0;
        this.target = visitor;

        try {
            walk.findVisible(this, viewport, searchDistance, useOcclusionCulling, frame);
            this.recorded = true;
        } finally {
            this.target = null;

            // no reference to a section of an older walk stays behind
            if (previousCount > this.count) {
                Arrays.fill(this.sections, this.count, previousCount, null);
            }
        }
    }

    private boolean matches(CameraTransform camera, float searchDistance, boolean useOcclusionCulling) {
        return Double.doubleToRawLongBits(camera.x) == Double.doubleToRawLongBits(this.cameraX)
                && Double.doubleToRawLongBits(camera.y) == Double.doubleToRawLongBits(this.cameraY)
                && Double.doubleToRawLongBits(camera.z) == Double.doubleToRawLongBits(this.cameraZ)
                && Float.floatToRawIntBits(searchDistance) == Float.floatToRawIntBits(this.searchDistance)
                && useOcclusionCulling == this.useOcclusionCulling
                && EmbyConfig.occlusionAngleCullingCache == this.angleCulling
                && Arrays.equals(this.nextPlanes, this.planes);
    }

    private void replay(OcclusionCuller.Visitor visitor, int frame) {
        for (int i = 0; i < this.count; i++) {
            RenderSection section = this.sections[i];

            section.setLastVisibleFrame(frame);
            visitor.visit(section, this.visible[i]);
        }
    }

    @Override
    public void visit(RenderSection section, boolean visible) {
        if (this.count == this.sections.length) {
            this.sections = Arrays.copyOf(this.sections, this.count * 2);
            this.visible = Arrays.copyOf(this.visible, this.count * 2);
        }

        this.sections[this.count] = section;
        this.visible[this.count] = visible;
        this.count++;

        this.target.visit(section, visible);
    }
}
