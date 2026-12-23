package me.jellysquid.mods.sodium.client.render.chunk.occlusion;

import me.jellysquid.mods.sodium.client.render.chunk.RenderSection;
import me.jellysquid.mods.sodium.client.render.viewport.CameraTransform;
import me.jellysquid.mods.sodium.client.render.viewport.Viewport;
import me.jellysquid.mods.sodium.client.render.viewport.frustum.CullShape;
import net.minecraft.core.SectionPos;
import org.embeddedt.embeddium.extras.EmbyConfig;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Objects;

/**
 * The loaded sections again, as flat arrays the walk can read without following objects: one cell a section, wrapped
 * around in x and z, plain in y. {@link GridWalk} holds the layout. It gives the sections in the order
 * {@link OcclusionCuller} gives them. -Dembeddium.sectionGrid=true switches it on.
 */
public final class SectionGrid {
    public static final boolean ENABLED = Boolean.getBoolean("embeddium.sectionGrid");

    /** 256 cells across holds any render distance the game offers, with room for stragglers. */
    private static final int MAX_BITS = 8;

    private final int minSectionY;
    private final int sectionsY;
    private final ByteBuffer frame = buffer(GridWalk.FRAME_BYTES);
    private final float[] planes = new float[24];
    private final CullShape shape = new CullShape();

    private int bits;
    private RenderSection[] sections;
    private ByteBuffer cells;
    private ByteBuffer queue;
    private int stamp;
    private boolean unusable;

    public SectionGrid(int minSectionY, int sectionsY, int renderDistance) {
        this.minSectionY = minSectionY;
        this.sectionsY = sectionsY;
        // loaded chunks reach a few past the render distance on either side of the camera
        this.allocate(Math.min(MAX_BITS, 32 - Integer.numberOfLeadingZeros(2 * (renderDistance + 3))));
    }

    private void allocate(int bits) {
        this.bits = bits;
        int count = this.sectionsY << (2 * bits);
        this.sections = new RenderSection[count];
        this.cells = buffer(count * GridWalk.CELL_BYTES);
        this.queue = buffer(count * Integer.BYTES);
    }

    private static ByteBuffer buffer(int bytes) {
        return ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
    }

    public void add(RenderSection section) {
        Objects.requireNonNull(section, "section");

        if (this.unusable || !this.isWithinHeight(section.getChunkY())) {
            this.unusable = true;
            return;
        }

        int cell = this.cellOf(section.getChunkX(), section.getChunkY(), section.getChunkZ());

        // two loaded sections a whole grid apart share a cell until the grid is wider
        while (this.sections[cell] != null && this.sections[cell] != section) {
            if (!this.grow()) {
                this.unusable = true;
                return;
            }
            cell = this.cellOf(section.getChunkX(), section.getChunkY(), section.getChunkZ());
        }

        this.place(cell, section);
    }

    private void place(int cell, RenderSection section) {
        int at = cell * GridWalk.CELL_BYTES;
        this.sections[cell] = section;
        this.cells.putLong(at + GridWalk.VISIBILITY_AT, section.getVisibilityData());
        this.cells.putInt(at + GridWalk.X_AT, section.getChunkX());
        this.cells.putInt(at + GridWalk.Z_AT, section.getChunkZ());
        this.cells.putInt(at + GridWalk.STAMP_AT, 0);

        int adjacency = 0;

        for (int direction = 0; direction < GraphDirection.COUNT; direction++) {
            int neighbor = this.neighborCell(section, direction);

            if (neighbor >= 0) {
                adjacency |= GraphDirectionSet.of(direction);
                this.setAdjacency(neighbor, GraphDirection.opposite(direction), true);
            }
        }

        this.cells.put(at + GridWalk.ADJACENCY_AT, (byte) adjacency);
    }

    private boolean grow() {
        if (this.bits >= MAX_BITS) {
            return false;
        }

        RenderSection[] old = this.sections;
        this.allocate(this.bits + 1);

        for (RenderSection section : old) {
            if (section != null) {
                this.place(this.cellOf(section.getChunkX(), section.getChunkY(), section.getChunkZ()), section);
            }
        }

        return true;
    }

    public void remove(RenderSection section) {
        int cell = this.cellHolding(section);

        if (cell < 0) {
            return;
        }

        for (int direction = 0; direction < GraphDirection.COUNT; direction++) {
            int neighbor = this.neighborCell(section, direction);

            if (neighbor >= 0) {
                this.setAdjacency(neighbor, GraphDirection.opposite(direction), false);
            }
        }

        this.sections[cell] = null;
        this.cells.put(cell * GridWalk.CELL_BYTES + GridWalk.ADJACENCY_AT, (byte) 0);
    }

    /** Takes over the section's visibility data after it changed. */
    public void update(RenderSection section) {
        int cell = this.cellHolding(section);

        if (cell >= 0) {
            this.cells.putLong(cell * GridWalk.CELL_BYTES + GridWalk.VISIBILITY_AT, section.getVisibilityData());
        }
    }

    private void setAdjacency(int cell, int direction, boolean present) {
        int at = cell * GridWalk.CELL_BYTES + GridWalk.ADJACENCY_AT;
        int mask = this.cells.get(at);
        int bit = GraphDirectionSet.of(direction);

        this.cells.put(at, (byte) (present ? mask | bit : mask & ~bit));
    }

    private boolean isWithinHeight(int y) {
        return y >= this.minSectionY && y < this.minSectionY + this.sectionsY;
    }

    private int cellOf(int x, int y, int z) {
        int mask = (1 << this.bits) - 1;

        return ((y - this.minSectionY) << (2 * this.bits)) | ((z & mask) << this.bits) | (x & mask);
    }

    /** The cell of the section at these chunk coordinates, or -1. */
    private int cellAt(int x, int y, int z) {
        if (!this.isWithinHeight(y)) {
            return -1;
        }

        int cell = this.cellOf(x, y, z);
        RenderSection section = this.sections[cell];

        return section != null && section.getChunkX() == x && section.getChunkZ() == z ? cell : -1;
    }

    private int cellHolding(RenderSection section) {
        if (!this.isWithinHeight(section.getChunkY())) {
            return -1;
        }

        int cell = this.cellOf(section.getChunkX(), section.getChunkY(), section.getChunkZ());

        return this.sections[cell] == section ? cell : -1;
    }

    private int neighborCell(RenderSection section, int direction) {
        return this.cellAt(section.getChunkX() + GraphDirection.x(direction),
                section.getChunkY() + GraphDirection.y(direction),
                section.getChunkZ() + GraphDirection.z(direction));
    }

    /**
     * Walks the grid and hands the visitor what {@link OcclusionCuller#findVisible} would. False, with nothing done,
     * when only that one can: a frustum or distance filter of another mod, or a camera outside the loaded sections.
     */
    public boolean findVisible(OcclusionCuller.Visitor visitor,
                               Viewport viewport,
                               float searchDistance,
                               boolean useOcclusionCulling,
                               int frameNumber)
    {
        if (this.unusable || !OcclusionCuller.usesDefaultDistanceFilter()) {
            return false;
        }

        boolean shaped = !viewport.frustumPlanes(this.planes);

        if (shaped) {
            this.shape.clear();

            if (!viewport.frustumShape(this.shape)) {
                return false;
            }
        }

        SectionPos origin = viewport.getChunkCoord();
        int start = this.cellAt(origin.getX(), origin.getY(), origin.getZ());

        if (start < 0) {
            return false;
        }

        if (++this.stamp == 0) {
            this.stamp = 1;
        }

        this.writeFrame(viewport.getTransform(), origin, start, searchDistance, useOcclusionCulling);

        if (shaped) {
            this.writeShape();
        }

        int count = GridWalk.kernel(this.frame, this.cells, this.queue);

        if (count < 0) {
            count = GridWalk.walk(this.frame, this.cells, this.queue);
        }

        for (int i = 0; i < count; i++) {
            int entry = this.queue.getInt(i * Integer.BYTES);
            RenderSection section = this.sections[entry & ~GridWalk.VISIBLE];

            section.setLastVisibleFrame(frameNumber);
            visitor.visit(section, entry < 0);
        }

        return true;
    }

    private void writeShape() {
        CullShape shape = this.shape;

        this.frame.putInt(GridWalk.FLAGS_AT, this.frame.getInt(GridWalk.FLAGS_AT) | GridWalk.SHAPE)
                .putInt(GridWalk.BOXES_AT, (shape.rejects ? GridWalk.REJECTS : 0)
                        | (shape.accepts ? GridWalk.ACCEPTS : 0))
                .putInt(GridWalk.PLANE_COUNT_AT, shape.planeCount)
                .putDouble(GridWalk.REJECT_AT, shape.rejectDistance)
                .putDouble(GridWalk.ACCEPT_AT, shape.acceptDistance);

        for (int i = 0; i < shape.planeCount * 4; i++) {
            this.frame.putFloat(GridWalk.SHAPE_PLANES_AT + i * Float.BYTES, shape.planes[i]);
        }
    }

    private void writeFrame(CameraTransform camera, SectionPos origin, int start, float searchDistance,
                            boolean useOcclusionCulling)
    {
        int flags = (useOcclusionCulling ? GridWalk.OCCLUSION : 0)
                | (EmbyConfig.occlusionAngleCullingCache ? GridWalk.VIEW_ANGLE : 0);

        this.frame.putInt(GridWalk.START_AT, start)
                .putInt(GridWalk.STAMP_NUMBER_AT, this.stamp)
                .putInt(GridWalk.FLAGS_AT, flags)
                .putInt(GridWalk.BITS_AT, this.bits)
                .putInt(GridWalk.MIN_Y_AT, this.minSectionY)
                .putInt(GridWalk.ORIGIN_AT, origin.getX())
                .putInt(GridWalk.ORIGIN_AT + 4, origin.getY())
                .putInt(GridWalk.ORIGIN_AT + 8, origin.getZ())
                .putInt(GridWalk.CAMERA_INT_AT, camera.intX)
                .putInt(GridWalk.CAMERA_INT_AT + 4, camera.intY)
                .putInt(GridWalk.CAMERA_INT_AT + 8, camera.intZ)
                .putFloat(GridWalk.CAMERA_FRAC_AT, camera.fracX)
                .putFloat(GridWalk.CAMERA_FRAC_AT + 4, camera.fracY)
                .putFloat(GridWalk.CAMERA_FRAC_AT + 8, camera.fracZ)
                .putFloat(GridWalk.DISTANCE_AT, searchDistance)
                .putDouble(GridWalk.CAMERA_AT, camera.x)
                .putDouble(GridWalk.CAMERA_AT + 8, camera.y)
                .putDouble(GridWalk.CAMERA_AT + 16, camera.z);

        for (int i = 0; i < this.planes.length; i++) {
            this.frame.putFloat(GridWalk.PLANES_AT + i * Float.BYTES, this.planes[i]);
        }
    }
}
