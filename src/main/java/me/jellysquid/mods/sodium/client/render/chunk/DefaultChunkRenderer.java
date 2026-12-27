package me.jellysquid.mods.sodium.client.render.chunk;

import me.jellysquid.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import me.jellysquid.mods.sodium.client.SodiumClientMod;
import me.jellysquid.mods.sodium.client.gl.attribute.GlVertexAttributeBinding;
import me.jellysquid.mods.sodium.client.gl.device.CommandList;
import me.jellysquid.mods.sodium.client.gl.device.DrawCommandList;
import me.jellysquid.mods.sodium.client.gl.device.MultiDrawBatch;
import me.jellysquid.mods.sodium.client.gl.device.RenderDevice;
import me.jellysquid.mods.sodium.client.gl.tessellation.GlIndexType;
import me.jellysquid.mods.sodium.client.gl.tessellation.GlPrimitiveType;
import me.jellysquid.mods.sodium.client.gl.tessellation.GlTessellation;
import me.jellysquid.mods.sodium.client.gl.tessellation.TessellationBinding;
import me.jellysquid.mods.sodium.client.model.quad.properties.ModelQuadFacing;
import me.jellysquid.mods.sodium.client.render.chunk.culling.HiZCulling;
import me.jellysquid.mods.sodium.client.render.chunk.data.DrawCommandCache;
import me.jellysquid.mods.sodium.client.render.chunk.data.SectionRenderDataStorage;
import me.jellysquid.mods.sodium.client.render.chunk.data.SectionRenderDataUnsafe;
import me.jellysquid.mods.sodium.client.render.chunk.lists.ChunkRenderListIterable;
import me.jellysquid.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import me.jellysquid.mods.sodium.client.render.chunk.region.RenderRegion;
import me.jellysquid.mods.sodium.client.render.chunk.shader.ChunkShaderInterface;
import me.jellysquid.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import me.jellysquid.mods.sodium.client.render.chunk.vertex.format.ChunkVertexType;
import me.jellysquid.mods.sodium.client.render.viewport.CameraTransform;
import me.jellysquid.mods.sodium.client.util.BitwiseMath;
import net.minecraft.core.SectionPos;
import org.embeddedt.embeddium.render.ShaderModBridge;
import org.embeddedt.embeddium.render.chunk.ChunkFadeIn;
import org.lwjgl.system.MemoryUtil;
import java.util.Iterator;

public class DefaultChunkRenderer extends ShaderChunkRenderer {
    private final MultiDrawBatch batch;

    private final SharedQuadIndexBuffer sharedIndexBuffer;

    private final GlVertexAttributeBinding[] vertexAttributeBindings;

    private boolean isIndexedPass;

    private static final boolean REUSE_DRAW_COMMANDS = !Boolean.getBoolean("embeddium.noDrawCommandReuse");

    /** Values of the face key that no camera position gives (see {@link #getRegionFaceKey}). */
    private static final long ALL_FACES = -1L;
    private static final long SORTED_PASS = -2L;

    private static int minSectionDistance = 0;
    private static int maxSectionDistance = Integer.MAX_VALUE;

    /** -Dembeddium.shadowCutoutDistance=N: leaves and plants farther than N chunks are left out of the shadow map; 0 off */
    private static final int SHADOW_CUTOUT_DISTANCE = Integer.getInteger("embeddium.shadowCutoutDistance", 0);

    private final float[] fadeInProgress = new float[RenderRegion.REGION_SIZE];

    /** Null unless switched on and the driver can do it. */
    private final HiZCulling culling;
    /** the frame the passes being drawn belong to (beginFrame) */
    private int frame;

    public DefaultChunkRenderer(RenderDevice device, ChunkVertexType vertexType) {
        super(device, vertexType);

        this.batch = new MultiDrawBatch((ModelQuadFacing.COUNT * RenderRegion.REGION_SIZE) + 1);
        this.sharedIndexBuffer = new SharedQuadIndexBuffer(device.createCommandList(), SharedQuadIndexBuffer.IndexType.INTEGER);

        this.vertexAttributeBindings = vertexType.getAttributeBindings();
        this.culling = HiZCulling.ENABLED ? HiZCulling.create() : null;
    }

    @Override
    public void beginFrame(int frame) {
        this.frame = frame;
    }

    @Override
    public void render(ChunkRenderMatrices matrices,
                       CommandList commandList,
                       ChunkRenderListIterable renderLists,
                       TerrainRenderPass renderPass,
                       CameraTransform camera) {
        super.begin(renderPass);

        boolean useBlockFaceCulling = SodiumClientMod.options().performance.useBlockFaceCulling;

        ChunkShaderInterface shader = this.activeProgram.getInterface();
        shader.setProjectionMatrix(matrices.projection());
        shader.setModelViewMatrix(matrices.modelView());

        Iterator<ChunkRenderList> iterator = renderLists.iterator(renderPass.isReverseOrder());

        this.isIndexedPass = renderPass.isSorted();

        boolean fadeIn = ChunkFadeIn.active();
        int fadeInNow = fadeIn ? ChunkFadeIn.now() : 0;
        boolean fadeInBound = false;

        boolean shadowPass = ShaderModBridge.isRenderingShadowPass();

        int maxDistance = maxSectionDistance;

        if (shadowPass && SHADOW_CUTOUT_DISTANCE > 0 && renderPass == DefaultTerrainRenderPasses.CUTOUT) {
            maxSectionDistance = Math.min(maxDistance, SHADOW_CUTOUT_DISTANCE + 1);
        }

        // a fading section is see-through but writes depth, so nothing is culled while one is on screen
        boolean culled = this.culling != null && !shadowPass
                && !(fadeIn && isAnyFadingIn(renderLists, fadeInNow))
                && this.culling.begin(renderPass, matrices, camera, this.frame);

        TerrainStats.pass();
        while (iterator.hasNext()) {
            ChunkRenderList renderList = iterator.next();

            var region = renderList.getRegion();
            var storage = region.getStorage(renderPass);

            if (storage == null) {
                continue;
            }

            MultiDrawBatch draws;
            int largestElementCount;

            if (REUSE_DRAW_COMMANDS) {
                var commands = prepareCommands(this.batch, region, storage, renderList, camera, renderPass, useBlockFaceCulling, shadowPass);
                draws = commands.batch();
                largestElementCount = commands.largestElementCount();
            } else {
                fillCommandBuffer(this.batch, region, storage, renderList, camera, renderPass, useBlockFaceCulling);
                draws = this.batch;
                largestElementCount = this.isIndexedPass ? 0 : draws.getIndexBufferSize();
            }

            if (draws.isEmpty()) {
                continue;
            }

            if (!this.isIndexedPass) {
                this.sharedIndexBuffer.ensureCapacity(commandList, largestElementCount);
            }

            TerrainStats.region(draws);
            var tessellation = this.prepareTessellation(commandList, region);

            if (culled) {
                this.culling.add(region, tessellation, draws,
                        getCameraTranslation(region.getOriginX(), camera.intX, camera.fracX),
                        getCameraTranslation(region.getOriginY(), camera.intY, camera.fracY),
                        getCameraTranslation(region.getOriginZ(), camera.intZ, camera.fracZ));
                continue;
            }

            if (fadeIn) {
                boolean regionFadingIn = region.isFadingIn(fadeInNow);

                if (regionFadingIn != fadeInBound) {
                    fadeInBound = regionFadingIn;
                    shader = fadeInBound ? this.bindFadeInProgram(renderPass, matrices) : this.bindActiveProgram();
                }

                if (fadeInBound) {
                    region.writeFadeIn(this.fadeInProgress, fadeInNow);
                    shader.setFadeIn(this.fadeInProgress);
                }
            }

            setModelMatrixUniforms(shader, region, camera);
            executeDrawBatch(commandList, tessellation, draws);
        }

        if (culled) {
            this.culling.draw(commandList, shader);
        }

        maxSectionDistance = maxDistance;

        super.end(renderPass);
    }

    private static boolean isAnyFadingIn(ChunkRenderListIterable renderLists, int now) {
        Iterator<ChunkRenderList> iterator = renderLists.iterator();

        while (iterator.hasNext()) {
            if (iterator.next().getRegion().isFadingIn(now)) {
                return true;
            }
        }

        return false;
    }

    /** The commands of a region and pass, built again only when something they are built from has changed. */
    private static DrawCommandCache.Commands prepareCommands(MultiDrawBatch scratch,
                                                             RenderRegion region,
                                                             SectionRenderDataStorage storage,
                                                             ChunkRenderList renderList,
                                                             CameraTransform camera,
                                                             TerrainRenderPass pass,
                                                             boolean useBlockFaceCulling,
                                                             boolean shadowPass) {
        long faces = pass.isSorted() ? SORTED_PASS : useBlockFaceCulling ? getRegionFaceKey(camera, region) : ALL_FACES;
        long cameraSection = filtersByDistance() ? SectionPos.asLong(camera.intX >> 4, camera.intY >> 4, camera.intZ >> 4) : 0L;

        var commands = storage.getDrawCommands().get(shadowPass, minSectionDistance, maxSectionDistance);

        if (!commands.isCurrent(storage.getRevision(), faces, cameraSection, renderList)) {
            fillCommandBuffer(scratch, region, storage, renderList, camera, pass, useBlockFaceCulling);
            commands.store(scratch, storage.getRevision(), faces, cameraSection, renderList);
        }

        return commands;
    }

    private static boolean filtersByDistance() {
        return minSectionDistance > 0 || maxSectionDistance != Integer.MAX_VALUE;
    }

    private static void fillCommandBuffer(MultiDrawBatch batch,
                                          RenderRegion renderRegion,
                                          SectionRenderDataStorage renderDataStorage,
                                          ChunkRenderList renderList,
                                          CameraTransform camera,
                                          TerrainRenderPass pass,
                                          boolean useBlockFaceCulling) {
        batch.clear();

        var iterator = renderList.sectionsWithGeometryIterator(pass.isReverseOrder());

        if (iterator == null) {
            return;
        }

        int originX = renderRegion.getChunkX();
        int originY = renderRegion.getChunkY();
        int originZ = renderRegion.getChunkZ();

        int indexPointerMask = pass.isSorted() ? 0xFFFFFFFF : 0;
        boolean mergeDraws = !pass.isSorted();

        boolean filterByDistance = filtersByDistance();
        int cameraSectionX = camera.intX >> 4;
        int cameraSectionY = camera.intY >> 4;
        int cameraSectionZ = camera.intZ >> 4;

        while (iterator.hasNext()) {
            int sectionIndex = iterator.nextByteAsInt();

            int chunkX = originX + LocalSectionIndex.unpackX(sectionIndex);
            int chunkY = originY + LocalSectionIndex.unpackY(sectionIndex);
            int chunkZ = originZ + LocalSectionIndex.unpackZ(sectionIndex);

            if (filterByDistance) {
                int distance = Math.max(Math.abs(chunkX - cameraSectionX), Math.max(Math.abs(chunkY - cameraSectionY), Math.abs(chunkZ - cameraSectionZ)));

                if (distance < minSectionDistance || distance >= maxSectionDistance) {
                    continue;
                }
            }

            var pMeshData = renderDataStorage.getDataPointer(sectionIndex);

            int slices;

            if (useBlockFaceCulling && !pass.isSorted()) {
                slices = getVisibleFaces(camera.intX, camera.intY, camera.intZ, chunkX, chunkY, chunkZ);
            } else {
                slices = ModelQuadFacing.ALL;
            }

            slices &= SectionRenderDataUnsafe.getSliceMask(pMeshData);

            if (slices == 0) {
                continue;
            }

            int first = batch.size;

            if (mergeDraws) {
                addMergedDrawCommands(batch, pMeshData, slices);
            } else {
                addDrawCommands(batch, pMeshData, slices, indexPointerMask);
            }

            int bounds = renderDataStorage.getBounds(sectionIndex);

            for (int command = first; command < batch.size; command++) {
                MemoryUtil.memPutInt(batch.pSectionIndex + ((long) command << 2), sectionIndex);
                MemoryUtil.memPutInt(batch.pBounds + ((long) command << 2), bounds);
            }
        }
    }

    @SuppressWarnings("IntegerMultiplicationImplicitCastToLong")
    private static void addDrawCommands(MultiDrawBatch batch, long pMeshData, int mask, int indexPointerMask) {
        final var pBaseVertex = batch.pBaseVertex;
        final var pElementCount = batch.pElementCount;
        final var pElementPointer = batch.pElementPointer;

        int size = batch.size;

        for (int facing = 0; facing < ModelQuadFacing.COUNT; facing++) {
            MemoryUtil.memPutInt(pBaseVertex + (size << 2), SectionRenderDataUnsafe.getVertexOffset(pMeshData, facing));
            MemoryUtil.memPutInt(pElementCount + (size << 2), SectionRenderDataUnsafe.getElementCount(pMeshData, facing));
            MemoryUtil.memPutAddress(pElementPointer + (size << 3), SectionRenderDataUnsafe.getIndexOffset(pMeshData, facing) & indexPointerMask);

            size += (mask >> facing) & 1;
        }

        batch.size = size;
    }

    private static void addMergedDrawCommands(MultiDrawBatch batch, long pMeshData, int mask) {
        final var pBaseVertex = batch.pBaseVertex;
        final var pElementCount = batch.pElementCount;
        final var pElementPointer = batch.pElementPointer;

        int size = batch.size;
        int end = -1;
        int order = SectionRenderDataUnsafe.getFacingOrder(pMeshData);

        for (int i = 0; i < ModelQuadFacing.COUNT; i++) {
            int facing = (order >>> (i * 3)) & 7;

            if (((mask >> facing) & 1) == 0) {
                continue;
            }

            int vertexOffset = SectionRenderDataUnsafe.getVertexOffset(pMeshData, facing);
            int elementCount = SectionRenderDataUnsafe.getElementCount(pMeshData, facing);

            if (vertexOffset == end) {
                long pCount = pElementCount + ((size - 1) << 2);
                MemoryUtil.memPutInt(pCount, MemoryUtil.memGetInt(pCount) + elementCount);
            } else {
                MemoryUtil.memPutInt(pBaseVertex + (size << 2), vertexOffset);
                MemoryUtil.memPutInt(pElementCount + (size << 2), elementCount);
                MemoryUtil.memPutAddress(pElementPointer + (size << 3), 0L);
                size++;
            }

            end = vertexOffset + (elementCount / 6) * 4;
        }

        batch.size = size;
    }

    private static final int MODEL_UNASSIGNED = ModelQuadFacing.UNASSIGNED.ordinal();
    private static final int MODEL_POS_X      = ModelQuadFacing.POS_X.ordinal();
    private static final int MODEL_POS_Y      = ModelQuadFacing.POS_Y.ordinal();
    private static final int MODEL_POS_Z      = ModelQuadFacing.POS_Z.ordinal();

    private static final int MODEL_NEG_X      = ModelQuadFacing.NEG_X.ordinal();
    private static final int MODEL_NEG_Y      = ModelQuadFacing.NEG_Y.ordinal();
    private static final int MODEL_NEG_Z      = ModelQuadFacing.NEG_Z.ordinal();

    public static int getVisibleFaces(int originX, int originY, int originZ, int chunkX, int chunkY, int chunkZ) {
        // This is carefully written so that we can keep everything branch-less.
        //
        // Normally, this would be a ridiculous way to handle the problem. But the Hotspot VM's
        // heuristic for generating SETcc/CMOV instructions is broken, and it will always create a
        // branch even when a trivial ternary is encountered.
        //
        // For example, the following will never be transformed into a SETcc:
        //   (a > b) ? 1 : 0
        //
        // So we have to instead rely on sign-bit extension and masking (which generates a ton
        // of unnecessary instructions) to get this to be branch-less.
        //
        // To do this, we can transform the previous expression into the following.
        //   (b - a) >> 31
        //
        // This works because if (a > b) then (b - a) will always create a negative number. We then shift the sign bit
        // into the least significant bit's position (which also discards any bits following the sign bit) to get the
        // output we are looking for.
        //
        // If you look at the output which LLVM produces for a series of ternaries, you will instantly become distraught,
        // because it manages to a) correctly evaluate the cost of instructions, and b) go so far
        // as to actually produce vector code.  (https://godbolt.org/z/GaaEx39T9)

        int boundsMinX = (chunkX << 4), boundsMaxX = boundsMinX + 16;
        int boundsMinY = (chunkY << 4), boundsMaxY = boundsMinY + 16;
        int boundsMinZ = (chunkZ << 4), boundsMaxZ = boundsMinZ + 16;

        // the "unassigned" plane is always front-facing, since we can't check it
        int planes = (1 << MODEL_UNASSIGNED);

        planes |= BitwiseMath.greaterThan(originX, (boundsMinX - 3)) << MODEL_POS_X;
        planes |= BitwiseMath.greaterThan(originY, (boundsMinY - 3)) << MODEL_POS_Y;
        planes |= BitwiseMath.greaterThan(originZ, (boundsMinZ - 3)) << MODEL_POS_Z;

        planes |=    BitwiseMath.lessThan(originX, (boundsMaxX + 3)) << MODEL_NEG_X;
        planes |=    BitwiseMath.lessThan(originY, (boundsMaxY + 3)) << MODEL_NEG_Y;
        planes |=    BitwiseMath.lessThan(originZ, (boundsMaxZ + 3)) << MODEL_NEG_Z;

        return planes;
    }

    /**
     * Which faces {@link #getVisibleFaces} leaves on in every section of a region, as one number. Per axis it holds how
     * many section layers can see their positive faces and how many can no longer see their negative faces, so two
     * camera positions with the same number give every section of the region the same face mask.
     */
    private static long getRegionFaceKey(CameraTransform camera, RenderRegion region) {
        return getAxisFaceKey(camera.intX - region.getOriginX(), RenderRegion.REGION_WIDTH)
                | getAxisFaceKey(camera.intY - region.getOriginY(), RenderRegion.REGION_HEIGHT) << 8
                | getAxisFaceKey(camera.intZ - region.getOriginZ(), RenderRegion.REGION_LENGTH) << 16;
    }

    private static long getAxisFaceKey(int cameraOffset, int sections) {
        int positive = Math.max(0, Math.min((cameraOffset + 18) >> 4, sections));
        int negative = Math.max(0, Math.min((cameraOffset - 3) >> 4, sections));

        return positive | (negative << 4);
    }

    private static void setModelMatrixUniforms(ChunkShaderInterface shader, RenderRegion region, CameraTransform camera) {
        float x = getCameraTranslation(region.getOriginX(), camera.intX, camera.fracX);
        float y = getCameraTranslation(region.getOriginY(), camera.intY, camera.fracY);
        float z = getCameraTranslation(region.getOriginZ(), camera.intZ, camera.fracZ);

        shader.setRegionOffset(x, y, z);
    }

    private static float getCameraTranslation(int chunkBlockPos, int cameraBlockPos, float cameraPos) {
        return (chunkBlockPos - cameraBlockPos) - cameraPos;
    }

    private GlTessellation prepareTessellation(CommandList commandList, RenderRegion region) {
        var resources = region.getResources();
        var tessellation = this.isIndexedPass ? resources.getIndexedTessellation() : resources.getTessellation();

        if (tessellation == null) {
            tessellation = this.createRegionTessellation(commandList, resources);
            if (this.isIndexedPass) {
                resources.updateIndexedTessellation(commandList, tessellation);
            } else {
                resources.updateTessellation(commandList, tessellation);
            }
        }

        return tessellation;
    }

    private GlTessellation createRegionTessellation(CommandList commandList, RenderRegion.DeviceResources resources) {
        return commandList.createTessellation(GlPrimitiveType.TRIANGLES, new TessellationBinding[] {
                TessellationBinding.forVertexBuffer(resources.getVertexBuffer(), this.vertexAttributeBindings),
                TessellationBinding.forElementBuffer(this.isIndexedPass ? resources.getIndexBuffer() : this.sharedIndexBuffer.getBufferObject())
        });
    }

    private static void executeDrawBatch(CommandList commandList, GlTessellation tessellation, MultiDrawBatch batch) {
        try (DrawCommandList drawCommandList = commandList.beginTessellating(tessellation)) {
            drawCommandList.multiDrawElementsBaseVertex(batch, GlIndexType.UNSIGNED_INT);
        }
    }

    @Override
    public void setSectionDistanceRange(int min, int max) {
        minSectionDistance = min;
        maxSectionDistance = max;
    }

    @Override
    public void delete(CommandList commandList) {
        super.delete(commandList);

        this.sharedIndexBuffer.delete(commandList);
        this.batch.delete();

        if (this.culling != null) {
            this.culling.delete();
        }
    }
}
