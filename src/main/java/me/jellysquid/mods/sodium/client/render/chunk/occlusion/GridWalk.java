package me.jellysquid.mods.sodium.client.render.chunk.occlusion;

import java.nio.ByteBuffer;

/**
 * {@link OcclusionCuller}'s breadth-first walk over {@link SectionGrid}'s buffers, everything in native byte order.
 *
 * <ul>
 * <li>A cell is 24 bytes: visibility (i64), chunk x, chunk z, stamp of the walk that queued it (i32 each), incoming
 * directions, present neighbors (u8 each), 2 bytes unused. Cell index: y, then z, then x, the last two wrapped.
 * <li>The queue holds cell indices (i32) in the order the sections are to be visited, the top bit set on visible ones.
 * <li>The frame holds one walk's inputs at the offsets below; the planes are the frustum's, 6 times a, b, c, d.
 * </ul>
 *
 * <p>Another library can take over {@link #kernel}; it must give the same queue as {@link #walk}.
 */
public final class GridWalk {
    static final int CELL_BYTES = 24;
    static final int VISIBILITY_AT = 0;
    static final int X_AT = 8;
    static final int Z_AT = 12;
    static final int STAMP_AT = 16;
    static final int INCOMING_AT = 20;
    static final int ADJACENCY_AT = 21;

    static final int START_AT = 0;
    static final int STAMP_NUMBER_AT = 4;
    static final int FLAGS_AT = 8;
    static final int BITS_AT = 12;
    static final int MIN_Y_AT = 16;
    static final int ORIGIN_AT = 20;
    static final int CAMERA_INT_AT = 32;
    static final int CAMERA_FRAC_AT = 44;
    static final int DISTANCE_AT = 56;
    static final int CAMERA_AT = 64;
    static final int PLANES_AT = 88;
    static final int BOXES_AT = PLANES_AT + 24 * Float.BYTES;
    static final int PLANE_COUNT_AT = BOXES_AT + 4;
    static final int REJECT_AT = BOXES_AT + 8;
    static final int ACCEPT_AT = BOXES_AT + 16;
    static final int SHAPE_PLANES_AT = BOXES_AT + 24;
    static final int FRAME_BYTES = SHAPE_PLANES_AT + 52 * Float.BYTES;

    static final int OCCLUSION = 1;
    static final int VIEW_ANGLE = 2;
    static final int SHAPE = 4;
    static final int REJECTS = 1;
    static final int ACCEPTS = 2;
    static final int VISIBLE = Integer.MIN_VALUE;

    private GridWalk() {}

    /** A replacement walk's entry: the queue length, or -1 to walk here. */
    static int kernel(ByteBuffer frame, ByteBuffer cells, ByteBuffer queue) {
        return -1;
    }

    static int walk(ByteBuffer frame, ByteBuffer cells, ByteBuffer queue) {
        Walk walk = new Walk(frame, cells, queue);
        walk.run(frame.getInt(START_AT));
        return walk.tail;
    }

    private static final class Walk {
        private final ByteBuffer cells;
        private final ByteBuffer queue;
        private final float[] planes = new float[24];
        private final int stamp;
        private final int bits;
        private final int minY;
        private final boolean occlusion;
        private final boolean viewAngle;
        private final int originX, originY, originZ;
        private final int intX, intY, intZ;
        private final float fracX, fracY, fracZ;
        private final double cameraX, cameraY, cameraZ;
        private final float maxDistance;
        private final boolean shaped;
        private final int boxes;
        private final double rejectDistance;
        private final double acceptDistance;
        private final int planeCount;
        private final float[] shape = new float[52];
        private int tail;

        Walk(ByteBuffer frame, ByteBuffer cells, ByteBuffer queue) {
            this.cells = cells;
            this.queue = queue;
            this.stamp = frame.getInt(STAMP_NUMBER_AT);
            this.bits = frame.getInt(BITS_AT);
            this.minY = frame.getInt(MIN_Y_AT);
            this.occlusion = (frame.getInt(FLAGS_AT) & OCCLUSION) != 0;
            this.viewAngle = (frame.getInt(FLAGS_AT) & VIEW_ANGLE) != 0;
            this.originX = frame.getInt(ORIGIN_AT);
            this.originY = frame.getInt(ORIGIN_AT + 4);
            this.originZ = frame.getInt(ORIGIN_AT + 8);
            this.intX = frame.getInt(CAMERA_INT_AT);
            this.intY = frame.getInt(CAMERA_INT_AT + 4);
            this.intZ = frame.getInt(CAMERA_INT_AT + 8);
            this.fracX = frame.getFloat(CAMERA_FRAC_AT);
            this.fracY = frame.getFloat(CAMERA_FRAC_AT + 4);
            this.fracZ = frame.getFloat(CAMERA_FRAC_AT + 8);
            this.maxDistance = frame.getFloat(DISTANCE_AT);
            this.cameraX = frame.getDouble(CAMERA_AT);
            this.cameraY = frame.getDouble(CAMERA_AT + 8);
            this.cameraZ = frame.getDouble(CAMERA_AT + 16);

            for (int i = 0; i < this.planes.length; i++) {
                this.planes[i] = frame.getFloat(PLANES_AT + i * Float.BYTES);
            }

            this.shaped = (frame.getInt(FLAGS_AT) & SHAPE) != 0;
            this.boxes = this.shaped ? frame.getInt(BOXES_AT) : 0;
            this.planeCount = this.shaped ? frame.getInt(PLANE_COUNT_AT) : 0;
            this.rejectDistance = this.shaped ? frame.getDouble(REJECT_AT) : 0.0;
            this.acceptDistance = this.shaped ? frame.getDouble(ACCEPT_AT) : 0.0;

            for (int i = 0; i < this.planeCount * 4; i++) {
                this.shape[i] = frame.getFloat(SHAPE_PLANES_AT + i * Float.BYTES);
            }
        }

        /** The camera's own section is visible untested and leaves in every open direction. */
        void run(int start) {
            this.cells.putInt(start * CELL_BYTES + STAMP_AT, this.stamp);
            this.queue.putInt(0, start | VISIBLE);
            this.tail = 1;

            long visibility = this.cells.getLong(start * CELL_BYTES + VISIBILITY_AT);
            this.expand(start, this.occlusion ? VisibilityEncoding.getConnections(visibility) : GraphDirectionSet.ALL);

            for (int head = 1; head < this.tail; head++) {
                this.process(head);
            }
        }

        private void process(int head) {
            int cell = this.queue.getInt(head * Integer.BYTES);
            int at = cell * CELL_BYTES;
            int x = this.cells.getInt(at + X_AT);
            int y = this.minY + (cell >>> (2 * this.bits));
            int z = this.cells.getInt(at + Z_AT);

            if (!this.isWithinRenderDistance(x << 4, y << 4, z << 4)
                    || !this.isWithinFrustum((x << 4) + 8, (y << 4) + 8, (z << 4) + 8)) {
                return;
            }

            this.queue.putInt(head * Integer.BYTES, cell | VISIBLE);

            int connections = GraphDirectionSet.ALL;

            if (this.occlusion) {
                long visibility = this.cells.getLong(at + VISIBILITY_AT);

                if (this.viewAngle) {
                    visibility = OcclusionCuller.maskByViewAngle(Math.abs(this.cameraX - ((x << 4) + 8)),
                            Math.abs(this.cameraY - ((y << 4) + 8)), Math.abs(this.cameraZ - ((z << 4) + 8)),
                            visibility);
                }

                connections = VisibilityEncoding.getConnections(visibility, this.cells.get(at + INCOMING_AT));
            }

            this.expand(cell, connections & this.outward(x, y, z));
        }

        /** Away from the camera's section only. */
        private int outward(int x, int y, int z) {
            int planes = 0;

            planes |= x <= this.originX ? 1 << GraphDirection.WEST  : 0;
            planes |= x >= this.originX ? 1 << GraphDirection.EAST  : 0;

            planes |= y <= this.originY ? 1 << GraphDirection.DOWN  : 0;
            planes |= y >= this.originY ? 1 << GraphDirection.UP    : 0;

            planes |= z <= this.originZ ? 1 << GraphDirection.NORTH : 0;
            planes |= z >= this.originZ ? 1 << GraphDirection.SOUTH : 0;

            return planes;
        }

        private void expand(int cell, int connections) {
            int outgoing = connections & this.cells.get(cell * CELL_BYTES + ADJACENCY_AT);
            int row = 1 << this.bits;
            int layer = 1 << (2 * this.bits);
            int xMask = row - 1;
            int zMask = xMask << this.bits;

            if (GraphDirectionSet.contains(outgoing, GraphDirection.DOWN)) {
                this.enqueue(cell - layer, GraphDirection.UP);
            }

            if (GraphDirectionSet.contains(outgoing, GraphDirection.UP)) {
                this.enqueue(cell + layer, GraphDirection.DOWN);
            }

            if (GraphDirectionSet.contains(outgoing, GraphDirection.NORTH)) {
                this.enqueue((cell & ~zMask) | ((cell - row) & zMask), GraphDirection.SOUTH);
            }

            if (GraphDirectionSet.contains(outgoing, GraphDirection.SOUTH)) {
                this.enqueue((cell & ~zMask) | ((cell + row) & zMask), GraphDirection.NORTH);
            }

            if (GraphDirectionSet.contains(outgoing, GraphDirection.WEST)) {
                this.enqueue((cell & ~xMask) | ((cell - 1) & xMask), GraphDirection.EAST);
            }

            if (GraphDirectionSet.contains(outgoing, GraphDirection.EAST)) {
                this.enqueue((cell & ~xMask) | ((cell + 1) & xMask), GraphDirection.WEST);
            }
        }

        private void enqueue(int cell, int from) {
            int at = cell * CELL_BYTES;

            if (this.cells.getInt(at + STAMP_AT) != this.stamp) {
                this.cells.putInt(at + STAMP_AT, this.stamp);
                this.cells.put(at + INCOMING_AT, (byte) 0);
                this.queue.putInt(this.tail++ * Integer.BYTES, cell);
            }

            this.cells.put(at + INCOMING_AT, (byte) (this.cells.get(at + INCOMING_AT) | GraphDirectionSet.of(from)));
        }

        private boolean isWithinRenderDistance(int originX, int originY, int originZ) {
            int ox = originX - this.intX;
            int oy = originY - this.intY;
            int oz = originZ - this.intZ;

            float dx = OcclusionCuller.nearestToZero(ox, ox + 16) - this.fracX;
            float dy = OcclusionCuller.nearestToZero(oy, oy + 16) - this.fracY;
            float dz = OcclusionCuller.nearestToZero(oz, oz + 16) - this.fracZ;

            // RenderSectionDistanceFilter.DEFAULT
            return (dx * dx) + (dz * dz) < this.maxDistance * this.maxDistance && Math.abs(dy) < this.maxDistance;
        }

        private boolean isWithinShape(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
            if ((this.boxes & REJECTS) != 0
                    && isOutside(this.rejectDistance, minX, minY, minZ, maxX, maxY, maxZ)) {
                return false;
            }

            if ((this.boxes & ACCEPTS) != 0
                    && !isOutside(this.acceptDistance, minX, minY, minZ, maxX, maxY, maxZ)) {
                return true;
            }

            for (int p = 0; p < this.planeCount * 4; p += 4) {
                float a = this.shape[p];
                float b = this.shape[p + 1];
                float c = this.shape[p + 2];
                float x = a < 0 ? minX : maxX;
                float y = b < 0 ? minY : maxY;
                float z = c < 0 ? minZ : maxZ;

                if (a * x + (b * y + c * z) < -this.shape[p + 3]) {
                    return false;
                }
            }

            return true;
        }

        private static boolean isOutside(double distance, double minX, double minY, double minZ,
                double maxX, double maxY, double maxZ) {
            return maxX < -distance || minX > distance
                    || maxY < -distance || minY > distance
                    || maxZ < -distance || minZ > distance;
        }

        /** The box test of {@code FrustumIntersection.testAab}, on the box Viewport builds. */
        private boolean isWithinFrustum(int centerX, int centerY, int centerZ) {
            float x = (centerX - this.intX) - this.fracX;
            float y = (centerY - this.intY) - this.fracY;
            float z = (centerZ - this.intZ) - this.fracZ;
            float size = OcclusionCuller.CHUNK_SECTION_SIZE;
            float minX = x - size, minY = y - size, minZ = z - size;
            float maxX = x + size, maxY = y + size, maxZ = z + size;

            if (this.shaped) {
                return this.isWithinShape(minX, minY, minZ, maxX, maxY, maxZ);
            }

            for (int p = 0; p < this.planes.length; p += 4) {
                float a = this.planes[p];
                float b = this.planes[p + 1];
                float c = this.planes[p + 2];

                if (!(a * (a < 0 ? minX : maxX) + b * (b < 0 ? minY : maxY) + c * (c < 0 ? minZ : maxZ)
                        >= -this.planes[p + 3])) {
                    return false;
                }
            }

            return true;
        }
    }
}
