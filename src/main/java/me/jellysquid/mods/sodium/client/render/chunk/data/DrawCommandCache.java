package me.jellysquid.mods.sodium.client.render.chunk.data;

import me.jellysquid.mods.sodium.client.gl.device.MultiDrawBatch;
import me.jellysquid.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import me.jellysquid.mods.sodium.client.render.chunk.region.RenderRegion;

/**
 * The draw commands last built from one region's mesh data for one pass. Each way of drawing the pass (camera, one of
 * its distance bands, shadow map) keeps a list of its own, so that they do not overwrite each other every frame.
 * Render thread only.
 */
public final class DrawCommandCache {
    private static final int SLOT_COUNT = 8;

    private final Commands[] slots = new Commands[SLOT_COUNT];
    private int nextReplaced;

    public Commands get(boolean shadowPass, int minSectionDistance, int maxSectionDistance) {
        for (int i = 0; i < SLOT_COUNT; i++) {
            Commands commands = this.slots[i];

            if (commands == null) {
                return this.slots[i] = new Commands(shadowPass, minSectionDistance, maxSectionDistance);
            }

            if (commands.shadowPass == shadowPass && commands.minSectionDistance == minSectionDistance
                    && commands.maxSectionDistance == maxSectionDistance) {
                return commands;
            }
        }

        int replaced = this.nextReplaced;
        this.nextReplaced = (replaced + 1) % SLOT_COUNT;
        this.slots[replaced].delete();

        return this.slots[replaced] = new Commands(shadowPass, minSectionDistance, maxSectionDistance);
    }

    void delete() {
        for (int i = 0; i < SLOT_COUNT; i++) {
            if (this.slots[i] != null) {
                this.slots[i].delete();
                this.slots[i] = null;
            }
        }
    }

    /**
     * A command list and what it was built from: the mesh data's revision, the faces and sections the camera position
     * selects, and the visible sections in their order.
     */
    public static final class Commands {
        private final boolean shadowPass;
        private final int minSectionDistance;
        private final int maxSectionDistance;

        private final byte[] sections = new byte[RenderRegion.REGION_SIZE];
        private int sectionCount;
        private int revision;
        private long faces;
        private long cameraSection;

        private MultiDrawBatch batch;
        private int largestElementCount;

        private Commands(boolean shadowPass, int minSectionDistance, int maxSectionDistance) {
            this.shadowPass = shadowPass;
            this.minSectionDistance = minSectionDistance;
            this.maxSectionDistance = maxSectionDistance;
        }

        public boolean isCurrent(int revision, long faces, long cameraSection, ChunkRenderList renderList) {
            return this.batch != null && this.revision == revision && this.faces == faces && this.cameraSection == cameraSection
                    && renderList.hasSectionsWithGeometry(this.sections, this.sectionCount);
        }

        public void store(MultiDrawBatch built, int revision, long faces, long cameraSection, ChunkRenderList renderList) {
            if (this.batch == null || this.batch.capacity() < built.size) {
                this.delete();
                this.batch = new MultiDrawBatch((built.size | 15) + 1);
            }

            this.batch.copyFrom(built);
            this.largestElementCount = this.batch.getIndexBufferSize();

            this.sectionCount = renderList.copySectionsWithGeometry(this.sections);
            this.revision = revision;
            this.faces = faces;
            this.cameraSection = cameraSection;
        }

        public MultiDrawBatch batch() {
            return this.batch;
        }

        /** {@link MultiDrawBatch#getIndexBufferSize()} of the list, computed once. */
        public int largestElementCount() {
            return this.largestElementCount;
        }

        private void delete() {
            if (this.batch != null) {
                this.batch.delete();
                this.batch = null;
            }
        }
    }
}
