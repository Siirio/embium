package me.jellysquid.mods.sodium.client.render.immediate.model;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import org.embeddedt.embeddium.render.matrix_stack.CachingPoseStack;
import net.caffeinemc.mods.sodium.api.math.MatrixHelper;
import net.caffeinemc.mods.sodium.api.vertex.buffer.VertexBufferWriter;
import net.caffeinemc.mods.sodium.api.vertex.format.common.ModelVertex;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.core.Direction;
import org.apache.commons.lang3.ArrayUtils;
import org.embeddedt.embeddium.extras.EmbyConfig;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.util.List;

public class EntityRenderer {

    private static final int NUM_CUBE_VERTICES = 8;
    private static final int NUM_CUBE_FACES = 6;
    private static final int NUM_FACE_VERTICES = 4;

    private static final int
            FACE_NEG_Y = 0, // DOWN
            FACE_POS_Y = 1, // UP
            FACE_NEG_Z = 2, // NORTH
            FACE_POS_Z = 3, // SOUTH
            FACE_NEG_X = 4, // WEST
            FACE_POS_X = 5; // EAST

    private static final int
            VERTEX_X1_Y1_Z1 = 0,
            VERTEX_X2_Y1_Z1 = 1,
            VERTEX_X2_Y2_Z1 = 2,
            VERTEX_X1_Y2_Z1 = 3,
            VERTEX_X1_Y1_Z2 = 4,
            VERTEX_X2_Y1_Z2 = 5,
            VERTEX_X2_Y2_Z2 = 6,
            VERTEX_X1_Y2_Z2 = 7;


    private static final int ALL_FACES = (1 << NUM_CUBE_FACES) - 1;

    private static final int[][] CUBE_VERTICES = new int[][] {
            { VERTEX_X2_Y1_Z2, VERTEX_X1_Y1_Z2, VERTEX_X1_Y1_Z1, VERTEX_X2_Y1_Z1 },
            { VERTEX_X2_Y2_Z1, VERTEX_X1_Y2_Z1, VERTEX_X1_Y2_Z2, VERTEX_X2_Y2_Z2 },
            { VERTEX_X2_Y1_Z1, VERTEX_X1_Y1_Z1, VERTEX_X1_Y2_Z1, VERTEX_X2_Y2_Z1 },
            { VERTEX_X1_Y1_Z2, VERTEX_X2_Y1_Z2, VERTEX_X2_Y2_Z2, VERTEX_X1_Y2_Z2 },
            { VERTEX_X2_Y1_Z2, VERTEX_X2_Y1_Z1, VERTEX_X2_Y2_Z1, VERTEX_X2_Y2_Z2 },
            { VERTEX_X1_Y1_Z1, VERTEX_X1_Y1_Z2, VERTEX_X1_Y2_Z2, VERTEX_X1_Y2_Z1 },
    };

    /** What one cuboid is worked out in: one of these per thread, so entities can be written on several threads. */
    private static final class Scratch {
        final long buffer = MemoryUtil.nmemAlignedAlloc(64, NUM_CUBE_FACES * NUM_FACE_VERTICES * ModelVertex.STRIDE);
        final MemoryStack stack = MemoryStack.create();

        final Vector3f[] corners = new Vector3f[NUM_CUBE_VERTICES];

        final Vector3f[][] positions = new Vector3f[NUM_CUBE_FACES][NUM_FACE_VERTICES];
        final Vector3f[][] positionsMirrored = new Vector3f[NUM_CUBE_FACES][NUM_FACE_VERTICES];

        final Vector2f[][] textures = new Vector2f[NUM_CUBE_FACES][NUM_FACE_VERTICES];
        final Vector2f[][] texturesMirrored = new Vector2f[NUM_CUBE_FACES][NUM_FACE_VERTICES];

        final int[] normals = new int[NUM_CUBE_FACES];
        final int[] normalsMirrored = new int[NUM_CUBE_FACES];

        Scratch() {
            for (int cornerIndex = 0; cornerIndex < NUM_CUBE_VERTICES; cornerIndex++) {
                this.corners[cornerIndex] = new Vector3f();
            }

            for (int quadIndex = 0; quadIndex < NUM_CUBE_FACES; quadIndex++) {
                for (int vertexIndex = 0; vertexIndex < NUM_FACE_VERTICES; vertexIndex++) {
                    this.textures[quadIndex][vertexIndex] = new Vector2f();
                    this.positions[quadIndex][vertexIndex] = this.corners[CUBE_VERTICES[quadIndex][vertexIndex]];
                }
            }

            for (int quadIndex = 0; quadIndex < NUM_CUBE_FACES; quadIndex++) {
                for (int vertexIndex = 0; vertexIndex < NUM_FACE_VERTICES; vertexIndex++) {
                    this.texturesMirrored[quadIndex][vertexIndex] = this.textures[quadIndex][3 - vertexIndex];
                    this.positionsMirrored[quadIndex][vertexIndex] = this.positions[quadIndex][3 - vertexIndex];
                }
            }
        }
    }

    /** Other mods ask for this before they write models from their own threads. */
    public static final boolean THREAD_SAFE = true;

    private static final Scratch RENDER_THREAD_SCRATCH = new Scratch();
    private static final ThreadLocal<Scratch> WORKER_SCRATCH = ThreadLocal.withInitial(Scratch::new);

    private static Scratch scratch() {
        return RenderSystem.isOnRenderThread() ? RENDER_THREAD_SCRATCH : WORKER_SCRATCH.get();
    }

    @Deprecated
    public static void render(PoseStack matrixStack, VertexBufferWriter writer, ModelPart part, int light, int overlay, int color) {
        ModelPartData accessor = ModelPartData.from(part);
        
        if (!accessor.isVisible()) {
            return;
        }

        var cuboids = accessor.getCuboids();
        var children = accessor.getChildren();

        if (ArrayUtils.isEmpty(cuboids) && ArrayUtils.isEmpty(children)) {
            return;
        }

        ((CachingPoseStack)matrixStack).embeddium$setCachingEnabled(true);

        matrixStack.pushPose();

        part.translateAndRotate(matrixStack);

        if (!accessor.isHidden()) {
            renderCuboids(matrixStack.last(), writer, cuboids, light, overlay, color);
        }

        renderChildren(matrixStack, writer, light, overlay, color, children);

        matrixStack.popPose();

        ((CachingPoseStack)matrixStack).embeddium$setCachingEnabled(false);
    }

    private static void renderChildren(PoseStack matrices, VertexBufferWriter writer, int light, int overlay, int color, ModelPart[] children) {
        for (ModelPart part : children) {
            render(matrices, writer, part, light, overlay, color);
        }
    }

    @Deprecated
    private static void renderCuboids(PoseStack.Pose matrices, VertexBufferWriter writer, ModelCuboid[] cuboids, int light, int overlay, int color) {
        var scratch = scratch();

        prepareNormals(scratch, matrices);

        for (ModelCuboid cuboid : cuboids) {
            emitCuboid(scratch, matrices, writer, cuboid, light, overlay, color);
        }
    }

    public static void renderCuboidFast(PoseStack.Pose matrices, VertexBufferWriter writer, ModelCuboid cuboid, int light, int overlay, int color) {
        emitCuboid(scratch(), matrices, writer, cuboid, light, overlay, color);
    }

    private static void emitCuboid(Scratch scratch, PoseStack.Pose matrices, VertexBufferWriter writer, ModelCuboid cuboid, int light, int overlay, int color) {
        prepareVertices(scratch, matrices, cuboid);

        var vertexCount = emitQuads(scratch, cuboid, facingCamera(scratch, matrices, cuboid), color, overlay, light);

        scratch.stack.push();
        writer.push(scratch.stack, scratch.buffer, vertexCount, ModelVertex.FORMAT);
        scratch.stack.pop();
    }

    /**
     * The faces of a cuboid that can be seen, as a bit per quad index. Only in the world, not in a GUI, and only for
     * models at least 16 blocks away, where the inside of a model seen through its texture's holes does not show.
     * (The rule of Flerovium by MoePus, LGPL-3.0.)
     */
    private static int facingCamera(Scratch scratch, PoseStack.Pose matrices, ModelCuboid cuboid) {
        if (!EmbyConfig.modelBackFaceCullingCache || matrices.pose().m32() > -16.0F
                || RenderSystem.getModelViewMatrix().m32() != 0.0F || cuboid.y2 == cuboid.y1) {
            return ALL_FACES;
        }

        Matrix3f normal = matrices.normal();
        boolean mirrored = cuboid.x2 < cuboid.x1;
        int faces = ALL_FACES;

        // each test: the sum of two opposite corners of a side (its centre, doubled) along that side's axis
        if (dot(scratch, VERTEX_X1_Y1_Z1, VERTEX_X1_Y2_Z2, normal.m00, normal.m01, normal.m02) < 0.0F) {
            faces &= ~(1 << (mirrored ? FACE_NEG_X : FACE_POS_X));
        }

        if (dot(scratch, VERTEX_X2_Y1_Z1, VERTEX_X2_Y2_Z2, normal.m00, normal.m01, normal.m02) > 0.0F) {
            faces &= ~(1 << (mirrored ? FACE_POS_X : FACE_NEG_X));
        }

        if (dot(scratch, VERTEX_X1_Y1_Z1, VERTEX_X2_Y2_Z1, normal.m20, normal.m21, normal.m22) < 0.0F) {
            faces &= ~(1 << FACE_NEG_Z);
        }

        if (dot(scratch, VERTEX_X1_Y1_Z2, VERTEX_X2_Y2_Z2, normal.m20, normal.m21, normal.m22) > 0.0F) {
            faces &= ~(1 << FACE_POS_Z);
        }

        if (dot(scratch, VERTEX_X1_Y1_Z1, VERTEX_X2_Y1_Z2, normal.m10, normal.m11, normal.m12) < 0.0F) {
            faces &= ~(1 << FACE_NEG_Y);
        }

        if (dot(scratch, VERTEX_X1_Y2_Z1, VERTEX_X2_Y2_Z2, normal.m10, normal.m11, normal.m12) > 0.0F) {
            faces &= ~(1 << FACE_POS_Y);
        }

        return faces;
    }

    private static float dot(Scratch scratch, int cornerA, int cornerB, float x, float y, float z) {
        Vector3f a = scratch.corners[cornerA];
        Vector3f b = scratch.corners[cornerB];
        return (a.x + b.x) * x + (a.y + b.y) * y + (a.z + b.z) * z;
    }

    private static int emitQuads(Scratch scratch, ModelCuboid cuboid, int faces, int color, int overlay, int light) {
        final var positions = cuboid.mirror ? scratch.positionsMirrored : scratch.positions;
        final var textures = cuboid.mirror ? scratch.texturesMirrored : scratch.textures;
        final var normals = cuboid.mirror ? scratch.normalsMirrored : scratch.normals;

        var vertexCount = 0;

        long ptr = scratch.buffer;

        for (int quadIndex = 0; quadIndex < NUM_CUBE_FACES; quadIndex++) {
            if (!cuboid.shouldDrawFace(quadIndex) || (faces & (1 << quadIndex)) == 0) {
                continue;
            }

            emitVertex(ptr, positions[quadIndex][0], color, textures[quadIndex][0], overlay, light, normals[quadIndex]);
            ptr += ModelVertex.STRIDE;

            emitVertex(ptr, positions[quadIndex][1], color, textures[quadIndex][1], overlay, light, normals[quadIndex]);
            ptr += ModelVertex.STRIDE;

            emitVertex(ptr, positions[quadIndex][2], color, textures[quadIndex][2], overlay, light, normals[quadIndex]);
            ptr += ModelVertex.STRIDE;

            emitVertex(ptr, positions[quadIndex][3], color, textures[quadIndex][3], overlay, light, normals[quadIndex]);
            ptr += ModelVertex.STRIDE;

            vertexCount += 4;
        }

        return vertexCount;
    }

    private static void emitVertex(long ptr, Vector3f pos, int color, Vector2f tex, int overlay, int light, int normal) {
        ModelVertex.write(ptr, pos.x, pos.y, pos.z, color, tex.x, tex.y, overlay, light, normal);
    }

    private static void prepareVertices(Scratch scratch, PoseStack.Pose matrices, ModelCuboid cuboid) {
        buildVertexPosition(scratch.corners[VERTEX_X1_Y1_Z1], cuboid.x1, cuboid.y1, cuboid.z1, matrices.pose());
        buildVertexPosition(scratch.corners[VERTEX_X2_Y1_Z1], cuboid.x2, cuboid.y1, cuboid.z1, matrices.pose());
        buildVertexPosition(scratch.corners[VERTEX_X2_Y2_Z1], cuboid.x2, cuboid.y2, cuboid.z1, matrices.pose());
        buildVertexPosition(scratch.corners[VERTEX_X1_Y2_Z1], cuboid.x1, cuboid.y2, cuboid.z1, matrices.pose());
        buildVertexPosition(scratch.corners[VERTEX_X1_Y1_Z2], cuboid.x1, cuboid.y1, cuboid.z2, matrices.pose());
        buildVertexPosition(scratch.corners[VERTEX_X2_Y1_Z2], cuboid.x2, cuboid.y1, cuboid.z2, matrices.pose());
        buildVertexPosition(scratch.corners[VERTEX_X2_Y2_Z2], cuboid.x2, cuboid.y2, cuboid.z2, matrices.pose());
        buildVertexPosition(scratch.corners[VERTEX_X1_Y2_Z2], cuboid.x1, cuboid.y2, cuboid.z2, matrices.pose());

        buildVertexTexCoord(scratch.textures[FACE_NEG_Y], cuboid.u1, cuboid.v0, cuboid.u2, cuboid.v1);
        buildVertexTexCoord(scratch.textures[FACE_POS_Y], cuboid.u2, cuboid.v1, cuboid.u3, cuboid.v0);
        buildVertexTexCoord(scratch.textures[FACE_NEG_Z], cuboid.u1, cuboid.v1, cuboid.u2, cuboid.v2);
        buildVertexTexCoord(scratch.textures[FACE_POS_Z], cuboid.u4, cuboid.v1, cuboid.u5, cuboid.v2);
        buildVertexTexCoord(scratch.textures[FACE_NEG_X], cuboid.u2, cuboid.v1, cuboid.u4, cuboid.v2);
        buildVertexTexCoord(scratch.textures[FACE_POS_X], cuboid.u0, cuboid.v1, cuboid.u1, cuboid.v2);
    }

    /** For {@link #renderCuboidFast} on the same thread. */
    public static void prepareNormals(PoseStack.Pose matrices) {
        prepareNormals(scratch(), matrices);
    }

    private static void prepareNormals(Scratch scratch, PoseStack.Pose matrices) {
        scratch.normals[FACE_NEG_Y] = MatrixHelper.transformNormal(matrices.normal(), Direction.DOWN);
        scratch.normals[FACE_POS_Y] = MatrixHelper.transformNormal(matrices.normal(), Direction.UP);
        scratch.normals[FACE_NEG_Z] = MatrixHelper.transformNormal(matrices.normal(), Direction.NORTH);
        scratch.normals[FACE_POS_Z] = MatrixHelper.transformNormal(matrices.normal(), Direction.SOUTH);
        scratch.normals[FACE_POS_X] = MatrixHelper.transformNormal(matrices.normal(), Direction.WEST);
        scratch.normals[FACE_NEG_X] = MatrixHelper.transformNormal(matrices.normal(), Direction.EAST);

        // When mirroring is used, the normals for EAST and WEST are swapped.
        scratch.normalsMirrored[FACE_NEG_Y] = scratch.normals[FACE_NEG_Y];
        scratch.normalsMirrored[FACE_POS_Y] = scratch.normals[FACE_POS_Y];
        scratch.normalsMirrored[FACE_NEG_Z] = scratch.normals[FACE_NEG_Z];
        scratch.normalsMirrored[FACE_POS_Z] = scratch.normals[FACE_POS_Z];
        scratch.normalsMirrored[FACE_POS_X] = scratch.normals[FACE_NEG_X]; // mirrored
        scratch.normalsMirrored[FACE_NEG_X] = scratch.normals[FACE_POS_X]; // mirrored
    }

    private static void buildVertexPosition(Vector3f vector, float x, float y, float z, Matrix4f matrix) {
        vector.x = MatrixHelper.transformPositionX(matrix, x, y, z);
        vector.y = MatrixHelper.transformPositionY(matrix, x, y, z);
        vector.z = MatrixHelper.transformPositionZ(matrix, x, y, z);
    }

    private static void buildVertexTexCoord(Vector2f[] uvs, float u1, float v1, float u2, float v2) {
        uvs[0].set(u2, v1);
        uvs[1].set(u1, v1);
        uvs[2].set(u1, v2);
        uvs[3].set(u2, v2);
    }
}
