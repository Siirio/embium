package me.jellysquid.mods.sodium.client.render.chunk.culling;

import java.lang.reflect.Field;
import com.mojang.blaze3d.pipeline.RenderTarget;
import me.jellysquid.mods.sodium.client.gl.device.CommandList;
import me.jellysquid.mods.sodium.client.gl.device.DrawCommandList;
import me.jellysquid.mods.sodium.client.gl.device.MultiDrawBatch;
import me.jellysquid.mods.sodium.client.gl.tessellation.GlTessellation;
import me.jellysquid.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import me.jellysquid.mods.sodium.client.render.chunk.region.RenderRegion;
import me.jellysquid.mods.sodium.client.render.chunk.shader.ChunkShaderInterface;
import me.jellysquid.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import me.jellysquid.mods.sodium.client.render.viewport.CameraTransform;
import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL40C;
import org.lwjgl.opengl.GL42C;
import org.lwjgl.opengl.GL43C;
import org.lwjgl.opengl.GL44C;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.Pointer;

import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Occlusion culling of the chunk multi-draws on the GPU, against a depth pyramid. On unless -Dembeddium.noGpuCulling=true.
 *
 * <p>A compute shader copies a pass's draw commands into indirect buffers, with an instance count of 0 for those it
 * leaves out, so the draws keep their order. An opaque pass goes in two phases: first the sections that were visible
 * last frame; then, against the depth they left, every section is tested and those visible now that the first phase
 * did not draw follow. Every visible section is drawn in one of the two. That builds the frame's one pyramid: any pass
 * after it from the same view into the same depth texture - the other opaque layers, the translucent one, which must
 * not be reordered - is tested once against it. Depth only gets nearer within a view, so an older pyramid leaves out
 * less, never more.
 *
 * <p>Used only when the pass draws into a frame buffer with a depth texture: the game's own frame, or the one a shader
 * pack draws its terrain into (it is read there as the pack wrote it), with the viewport over the whole texture. The
 * caller keeps it out of shadow passes and fading regions. A section is tested with the box of its mesh's vertices.
 */
public final class HiZCulling {
    public static final boolean ENABLED = !Boolean.getBoolean("embeddium.noGpuCulling");

    /** bytes of a DrawElementsIndirectCommand: count, instances, first index, base vertex, base instance */
    private static final int COMMAND = 20;
    /** bytes of a region's entry: its camera-relative origin (vec3) and first visibility slot */
    private static final int REGION = 16;
    /** visibility slots: a region by its coordinates, wrapped (16 x 8 x 16 regions), times its sections */
    private static final int SLOTS = 16 * 8 * 16 * RenderRegion.REGION_SIZE;
    /** how many storage buffer binding points the culling takes, the last ones the driver has: packs count from 0 */
    private static final int BINDINGS = 6;

    /** a frame number no frame has: nothing recorded yet */
    private static final int NO_FRAME = Integer.MIN_VALUE;

    private static final int PHASE_SINGLE = 0, PHASE_PREVIOUS = 1, PHASE_NEW = 2;

    private static final String CULL = """
            #version 430
            layout(local_size_x = 64) in;
            struct Region { vec3 origin; uint firstSlot; };
            layout(std430, binding = BINDING_0) buffer InCommands { uint inWords[]; };
            layout(std430, binding = BINDING_1) buffer Regions { Region regions[]; };
            layout(std430, binding = BINDING_2) buffer VisibleBefore { uint before[]; };
            layout(std430, binding = BINDING_3) buffer VisibleNow { uint now[]; };
            layout(std430, binding = BINDING_4) buffer OutCommands { uint outWords[]; };
            layout(std430, binding = BINDING_5) buffer Bounds { uint bounds[]; };
            uniform uint commands, outBase;
            uniform int phase, levels;
            uniform mat4 viewProj;
            uniform sampler2D pyramid;
            uniform vec2 depthSize;

            // the mesh box of the section at o, 2 blocks of margin for vertices a shader animates
            bool visible(vec3 o, uint box) {
                if (box == 0xffffffffu) return true;   // a mesh of unknown extent
                vec3 lo = vec3(box & 31u, (box >> 5) & 31u, (box >> 10) & 31u) - 8.0;
                vec3 hi = vec3((box >> 15) & 31u, (box >> 20) & 31u, (box >> 25) & 31u) - 7.0;
                vec3 mn = o + lo - 2.0, mx = o + hi + 2.0;
                vec2 smin = vec2(1e9), smax = vec2(-1e9);
                float zmin = 1e9;
                for (int k = 0; k < 8; k++) {
                    vec3 c = vec3((k & 1) != 0 ? mx.x : mn.x, (k & 2) != 0 ? mx.y : mn.y, (k & 4) != 0 ? mx.z : mn.z);
                    vec4 p = viewProj * vec4(c, 1.0);
                    if (p.w <= 0.05) return true;   // reaches the near plane: no screen bounds
                    vec3 ndc = p.xyz / p.w;
                    smin = min(smin, ndc.xy);
                    smax = max(smax, ndc.xy);
                    zmin = min(zmin, ndc.z);
                }
                if (smax.x < -1.0 || smax.y < -1.0 || smin.x > 1.0 || smin.y > 1.0) return false;
                float z = zmin * 0.5 + 0.5;
                // a pixel of margin, then the level where the box spans about 2 texels
                vec2 a = clamp((smin * 0.5 + 0.5) * depthSize - 1.0, vec2(0.0), depthSize);
                vec2 b = clamp((smax * 0.5 + 0.5) * depthSize + 1.0, vec2(0.0), depthSize);
                vec2 size = b - a;
                int level = clamp(int(ceil(log2(max(max(size.x, size.y), 1.0)))) - 1, 0, levels - 1);
                ivec2 levelSize = textureSize(pyramid, level);
                vec2 scale = vec2(levelSize) / depthSize;
                ivec2 from = clamp(ivec2(floor(a * scale)) - 1, ivec2(0), levelSize - 1);
                ivec2 to = clamp(ivec2(floor(b * scale)) + 1, ivec2(0), levelSize - 1);
                for (int y = from.y; y <= to.y; y++)
                    for (int x = from.x; x <= to.x; x++)
                        if (texelFetch(pyramid, ivec2(x, y), level).r >= z) return true;
                return false;
            }

            void main() {
                uint i = gl_GlobalInvocationID.x;
                if (i >= commands) return;
                uint w = i * 5u;
                // base instance: the region's entry above the section's index in it
                uint tag = inWords[w + 4u];
                Region region = regions[tag >> 8];
                uint section = tag & 255u;
                uint slot = region.firstSlot + section;
                bool emit;
                if (phase == 1) {
                    emit = before[slot] != 0u;
                } else {
                    // LocalSectionIndex
                    vec3 local = vec3((section >> 5) & 7u, section & 3u, (section >> 2) & 7u) * 16.0;
                    bool v = visible(region.origin + local, bounds[i]);
                    if (phase == 2) now[slot] = v ? 1u : 0u;
                    emit = v && (phase == 0 || before[slot] == 0u);
                }
                uint o = (outBase + i) * 5u;
                outWords[o] = inWords[w];
                outWords[o + 1u] = emit ? 1u : 0u;
                outWords[o + 2u] = inWords[w + 2u];
                outWords[o + 3u] = inWords[w + 3u];
                outWords[o + 4u] = tag;
            }
            """;

    private record Draw(GlTessellation tessellation, float x, float y, float z, int first, int count) {}

    private final ComputeProgram cull;
    private final int binding;
    private final DepthPyramid pyramid;
    private final int uCommands, uOutBase, uPhase, uLevels, uViewProj, uDepthSize;
    private final int commandBuffer, regionBuffer, boundsBuffer;
    private final int[] visibility = new int[2];

    private int current;
    /** the frame the visibility buffers were last swapped for */
    private int visibilityFrame = NO_FRAME;

    private int outBuffer;
    private long outCapacity, outCursor, outStart;

    private final List<Draw> draws = new ArrayList<>();
    private long commandData = MemoryUtil.nmemAlloc(COMMAND * 4096L);
    private int commandCapacity = 4096;
    private long boundsData = MemoryUtil.nmemAlloc(Integer.BYTES * 4096L);
    private int commandCount;
    private long regionData = MemoryUtil.nmemAlloc(REGION * 256L);
    private int regionCapacity = 256;

    /** whether the pass being collected is tested once, against the pyramid an earlier pass of the frame built */
    private boolean reuses;
    private boolean pyramidValid;
    private int pyramidDepth;
    /** the frame the pyramid was built in: only passes of that frame read it */
    private int pyramidFrame = NO_FRAME;
    private final Matrix4f viewProj = new Matrix4f();
    private final Matrix4f pyramidViewProj = new Matrix4f();
    private double cameraX, cameraY, cameraZ;
    private double pyramidX, pyramidY, pyramidZ;

    private HiZCulling(ComputeProgram cull, DepthPyramid pyramid, int binding) {
        this.cull = cull;
        this.binding = binding;
        this.pyramid = pyramid;
        this.uCommands = cull.uniform("commands");
        this.uOutBase = cull.uniform("outBase");
        this.uPhase = cull.uniform("phase");
        this.uLevels = cull.uniform("levels");
        this.uViewProj = cull.uniform("viewProj");
        this.uDepthSize = cull.uniform("depthSize");

        cull.use();
        GL20C.glUniform1i(cull.uniform("pyramid"), DepthPyramid.UNIT);
        GL20C.glUseProgram(0);

        this.commandBuffer = GL15C.glGenBuffers();
        this.regionBuffer = GL15C.glGenBuffers();
        this.boundsBuffer = GL15C.glGenBuffers();

        for (int i = 0; i < 2; i++) {
            this.visibility[i] = GL15C.glGenBuffers();
            GL15C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER, this.visibility[i]);
            GL44C.glBufferStorage(GL43C.GL_SHADER_STORAGE_BUFFER, (long) SLOTS * Integer.BYTES, 0);
            GL43C.glClearBufferData(GL43C.GL_SHADER_STORAGE_BUFFER, GL30C.GL_R32UI, GL30C.GL_RED_INTEGER,
                    GL11C.GL_UNSIGNED_INT, (IntBuffer) null);
        }

        GL15C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER, 0);
    }

    /** Null when the driver lacks what this needs (GL 4.4 and 64 texture units) or a shader does not build. */
    public static HiZCulling create() {
        if (!GL.getCapabilities().OpenGL44
                || GL11C.glGetInteger(GL20C.GL_MAX_COMBINED_TEXTURE_IMAGE_UNITS) <= DepthPyramid.UNIT
                || GL11C.glGetInteger(GL43C.GL_MAX_SHADER_STORAGE_BUFFER_BINDINGS) < BINDINGS) {
            return null;
        }

        int binding = GL11C.glGetInteger(GL43C.GL_MAX_SHADER_STORAGE_BUFFER_BINDINGS) - BINDINGS;
        String source = CULL;

        for (int i = 0; i < BINDINGS; i++) {
            source = source.replace("BINDING_" + i, Integer.toString(binding + i));
        }

        ComputeProgram cull = ComputeProgram.compile("chunk culling", source);

        if (cull == null) {
            return null;
        }

        DepthPyramid pyramid = DepthPyramid.create();

        if (pyramid == null) {
            cull.delete();
            return null;
        }

        return new HiZCulling(cull, pyramid, binding);
    }

    /**
     * Whether this pass can be culled. If so, hand it every region with {@link #add}, then call {@link #draw}.
     * {@code frame} is the number of the frame being drawn, the same for all of its passes.
     */
    public boolean begin(TerrainRenderPass pass, ChunkRenderMatrices matrices, CameraTransform camera, int frame) {
        // the depth the pass draws into: the game's own frame, or the depth texture of the frame buffer a shader pack
        // draws its terrain into. A view with no depth texture to read (a portal, a mirror, fabulous graphics' own
        // layers, a pack that draws into a renderbuffer or a multisampled target) is not culled.
        if (!this.findDepth()) {
            return false;
        }

        matrices.projection().mul(matrices.modelView(), this.viewProj);
        this.cameraX = camera.x;
        this.cameraY = camera.y;
        this.cameraZ = camera.z;

        boolean ordered = pass.isReverseOrder();

        if (!ordered && frame != this.visibilityFrame) {
            // a new frame: last frame's results become the ones to read, and last frame's pyramid is no one's
            this.visibilityFrame = frame;
            this.current ^= 1;
            this.pyramidValid = false;
        }

        this.reuses = this.pyramidValid && this.pyramidFrame == frame && this.pyramidDepth == this.depthTexture
                && this.viewProj.equals(this.pyramidViewProj) && camera.x == this.pyramidX && camera.y == this.pyramidY
                && camera.z == this.pyramidZ;

        // a pass that must keep its order cannot be drawn in two phases
        if (ordered && !this.reuses) {
            return false;
        }

        this.draws.clear();
        this.commandCount = 0;

        return true;
    }

    /** the depth texture of the frame buffer being drawn into, and its size */
    private int depthTexture, depthWidth, depthHeight;

    private boolean findDepth() {
        RenderTarget target = Minecraft.getInstance().getMainRenderTarget();
        int framebuffer = GL11C.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING);

        if (framebuffer == target.frameBufferId) {
            this.depthTexture = target.getDepthTextureId();
            this.depthWidth = target.width;
            this.depthHeight = target.height;
            return coversViewport(target.width, target.height);
        }

        if (framebuffer == 0) {
            return false;
        }

        if (GL30C.glGetFramebufferAttachmentParameteri(GL30C.GL_DRAW_FRAMEBUFFER, GL30C.GL_DEPTH_ATTACHMENT,
                GL30C.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE) != GL11C.GL_TEXTURE) {
            return false;
        }

        int texture = GL30C.glGetFramebufferAttachmentParameteri(GL30C.GL_DRAW_FRAMEBUFFER, GL30C.GL_DEPTH_ATTACHMENT,
                GL30C.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME);
        int level = GL30C.glGetFramebufferAttachmentParameteri(GL30C.GL_DRAW_FRAMEBUFFER, GL30C.GL_DEPTH_ATTACHMENT,
                GL30C.GL_FRAMEBUFFER_ATTACHMENT_TEXTURE_LEVEL);

        // a pyramid is built from level 0 of a plain 2D texture
        if (texture == 0 || level != 0) {
            return false;
        }

        int previous = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, texture);
        int width = GL11C.glGetTexLevelParameteri(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_TEXTURE_WIDTH);
        int height = GL11C.glGetTexLevelParameteri(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_TEXTURE_HEIGHT);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, previous);

        // the test reads the pyramid at the screen position a box projects to: true only over the whole texture
        if (width <= 0 || height <= 0 || !coversViewport(width, height)) {
            return false;
        }

        this.depthTexture = texture;
        this.depthWidth = width;
        this.depthHeight = height;
        return true;
    }

    private static boolean coversViewport(int width, int height) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer viewport = stack.mallocInt(4);
            GL11C.glGetIntegerv(GL11C.GL_VIEWPORT, viewport);

            return viewport.get(0) == 0 && viewport.get(1) == 0 && viewport.get(2) == width && viewport.get(3) == height;
        }
    }

    /** A region's draws of the pass, with the camera-relative region offset they are drawn at. */
    public void add(RenderRegion region, GlTessellation tessellation, MultiDrawBatch batch, float x, float y, float z) {
        int entry = this.draws.size();
        this.reserve(this.commandCount + batch.size, entry + 1);

        for (int i = 0; i < batch.size; i++) {
            long command = this.commandData + (long) (this.commandCount + i) * COMMAND;

            MemoryUtil.memPutInt(command, MemoryUtil.memGetInt(batch.pElementCount + (long) i * Integer.BYTES));
            MemoryUtil.memPutInt(command + 4, 1);
            // the pointer is a byte offset into a buffer of 4-byte indices
            MemoryUtil.memPutInt(command + 8,
                    (int) (MemoryUtil.memGetAddress(batch.pElementPointer + (long) i * Pointer.POINTER_SIZE) >>> 2));
            MemoryUtil.memPutInt(command + 12, MemoryUtil.memGetInt(batch.pBaseVertex + (long) i * Integer.BYTES));
            MemoryUtil.memPutInt(command + 16,
                    (entry << 8) | MemoryUtil.memGetInt(batch.pSectionIndex + (long) i * Integer.BYTES));
            MemoryUtil.memPutInt(this.boundsData + (long) (this.commandCount + i) * Integer.BYTES,
                    MemoryUtil.memGetInt(batch.pBounds + (long) i * Integer.BYTES));
        }

        int slot = ((region.getChunkX() >> 3) & 15) | (((region.getChunkZ() >> 3) & 15) << 4)
                | (((region.getChunkY() >> 2) & 7) << 8);
        long data = this.regionData + (long) entry * REGION;

        MemoryUtil.memPutFloat(data, x);
        MemoryUtil.memPutFloat(data + 4, y);
        MemoryUtil.memPutFloat(data + 8, z);
        MemoryUtil.memPutInt(data + 12, slot * RenderRegion.REGION_SIZE);

        this.draws.add(new Draw(tessellation, x, y, z, this.commandCount, batch.size));
        this.commandCount += batch.size;
    }

    private void reserve(int commands, int regions) {
        if (commands > this.commandCapacity) {
            this.commandCapacity = Math.max(commands, this.commandCapacity * 2);
            this.commandData = MemoryUtil.nmemRealloc(this.commandData, (long) this.commandCapacity * COMMAND);
            this.boundsData = MemoryUtil.nmemRealloc(this.boundsData, (long) this.commandCapacity * Integer.BYTES);
        }

        if (regions > this.regionCapacity) {
            this.regionCapacity = Math.max(regions, this.regionCapacity * 2);
            this.regionData = MemoryUtil.nmemRealloc(this.regionData, (long) this.regionCapacity * REGION);
        }
    }

    /**
     * Culls and draws what {@link #add} collected. {@code shader} is the interface of the pass's program, which is the
     * one in use (a shader mod's own, when it draws the pass): it is bound again around every draw phase and left bound.
     */
    public void draw(CommandList commandList, ChunkShaderInterface shader) {
        if (this.commandCount == 0) {
            return;
        }

        this.upload();
        int program = GL11C.glGetInteger(GL20C.GL_CURRENT_PROGRAM);

        if (this.reuses) {
            this.cullAndDraw(commandList, shader, program, PHASE_SINGLE);
        } else {
            this.cullAndDraw(commandList, shader, program, PHASE_PREVIOUS);
            this.buildPyramid();
            this.cullAndDraw(commandList, shader, program, PHASE_NEW);
        }

        GL15C.glBindBuffer(GL40C.GL_DRAW_INDIRECT_BUFFER, 0);
        GL15C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER, 0);
    }

    /** The commands, the regions, and room in the output ring for both phases. */
    private void upload() {
        GL15C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER, this.commandBuffer);
        GL15C.nglBufferData(GL43C.GL_SHADER_STORAGE_BUFFER, (long) this.commandCount * COMMAND, this.commandData,
                GL15C.GL_STREAM_DRAW);
        GL15C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER, this.regionBuffer);
        GL15C.nglBufferData(GL43C.GL_SHADER_STORAGE_BUFFER, (long) this.draws.size() * REGION, this.regionData,
                GL15C.GL_STREAM_DRAW);

        GL15C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER, this.boundsBuffer);
        GL15C.nglBufferData(GL43C.GL_SHADER_STORAGE_BUFFER, (long) this.commandCount * Integer.BYTES, this.boundsData,
                GL15C.GL_STREAM_DRAW);

        long bytes = 2L * this.commandCount * COMMAND;

        // immutable and used as a ring: a part the GPU may still read is not written, and some drivers refuse
        // indirect draws from re-specified buffers
        if (bytes > this.outCapacity / 4) {
            this.outCapacity = Math.max(1L << 22, Long.highestOneBit(bytes) << 3);

            if (this.outBuffer != 0) {
                GL15C.glDeleteBuffers(this.outBuffer);
            }

            this.outBuffer = GL15C.glGenBuffers();
            GL15C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER, this.outBuffer);
            GL44C.glBufferStorage(GL43C.GL_SHADER_STORAGE_BUFFER, this.outCapacity, 0);
            this.outCursor = 0;
        }

        if (this.outCursor + bytes > this.outCapacity) {
            this.outCursor = 0;
        }

        this.outStart = this.outCursor;
        this.outCursor += bytes;
    }

    private void cullAndDraw(CommandList commandList, ChunkShaderInterface shader, int program, int phase) {
        // the second phase's commands follow the first's
        long outCommand = this.outStart / COMMAND + (phase == PHASE_NEW ? this.commandCount : 0);
        this.dispatch(phase, (int) outCommand);

        GL20C.glUseProgram(program);
        GL42C.glMemoryBarrier(GL42C.GL_COMMAND_BARRIER_BIT | GL43C.GL_SHADER_STORAGE_BARRIER_BIT);
        GL15C.glBindBuffer(GL40C.GL_DRAW_INDIRECT_BUFFER, this.outBuffer);

        int mode = drawMode();

        for (Draw draw : this.draws) {
            shader.setRegionOffset(draw.x, draw.y, draw.z);

            try (DrawCommandList ignored = commandList.beginTessellating(draw.tessellation)) {
                GL43C.glMultiDrawElementsIndirect(mode, GL11C.GL_UNSIGNED_INT,
                        (outCommand + draw.first) * COMMAND, draw.count, COMMAND);
            }
        }
    }

    /**
     * A shader mod's program with tessellation stages takes patches. The shader mod swaps the mode in the draws of
     * {@code GLRenderDevice}; these indirect draws do not pass there, so its flag is read here.
     */
    private static int drawMode() {
        try {
            return TESSELLATION != null && TESSELLATION.getBoolean(null) ? GL40C.GL_PATCHES : GL11C.GL_TRIANGLES;
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static final Field TESSELLATION = tessellationFlag();

    private static Field tessellationFlag() {
        try {
            return Class.forName("net.irisshaders.iris.vertices.ImmediateState").getField("usingTessellation");
        } catch (ReflectiveOperationException e) {
            return null; // no shader mod of this kind
        }
    }

    private void dispatch(int phase, int outBase) {
        this.cull.use();

        GL30C.glBindBufferBase(GL43C.GL_SHADER_STORAGE_BUFFER, this.binding, this.commandBuffer);
        GL30C.glBindBufferBase(GL43C.GL_SHADER_STORAGE_BUFFER, this.binding + 1, this.regionBuffer);
        GL30C.glBindBufferBase(GL43C.GL_SHADER_STORAGE_BUFFER, this.binding + 2, this.visibility[this.current ^ 1]);
        GL30C.glBindBufferBase(GL43C.GL_SHADER_STORAGE_BUFFER, this.binding + 3, this.visibility[this.current]);
        GL30C.glBindBufferBase(GL43C.GL_SHADER_STORAGE_BUFFER, this.binding + 4, this.outBuffer);
        GL30C.glBindBufferBase(GL43C.GL_SHADER_STORAGE_BUFFER, this.binding + 5, this.boundsBuffer);

        GL30C.glUniform1ui(this.uCommands, this.commandCount);
        GL30C.glUniform1ui(this.uOutBase, outBase);
        GL20C.glUniform1i(this.uPhase, phase);

        int previousUnit = -1;

        if (phase != PHASE_PREVIOUS) {
            previousUnit = this.pyramid.bind();
            GL20C.glUniform1i(this.uLevels, this.pyramid.levels());
            GL20C.glUniform2f(this.uDepthSize, this.depthWidth, this.depthHeight);

            try (MemoryStack stack = MemoryStack.stackPush()) {
                GL20C.glUniformMatrix4fv(this.uViewProj, false, this.viewProj.get(stack.mallocFloat(16)));
            }
        }

        GL43C.glDispatchCompute((this.commandCount + 63) / 64, 1, 1);

        if (previousUnit >= 0) {
            DepthPyramid.unbind(previousUnit);
        }
    }

    private void buildPyramid() {
        this.pyramid.build(this.depthTexture, this.depthWidth, this.depthHeight);

        this.pyramidValid = true;
        this.pyramidDepth = this.depthTexture;
        this.pyramidFrame = this.visibilityFrame;
        this.pyramidViewProj.set(this.viewProj);
        this.pyramidX = this.cameraX;
        this.pyramidY = this.cameraY;
        this.pyramidZ = this.cameraZ;
    }

    public void delete() {
        this.cull.delete();
        this.pyramid.delete();
        GL15C.glDeleteBuffers(this.commandBuffer);
        GL15C.glDeleteBuffers(this.regionBuffer);
        GL15C.glDeleteBuffers(this.boundsBuffer);
        GL15C.glDeleteBuffers(this.visibility);

        if (this.outBuffer != 0) {
            GL15C.glDeleteBuffers(this.outBuffer);
        }

        MemoryUtil.nmemFree(this.commandData);
        MemoryUtil.nmemFree(this.regionData);
        MemoryUtil.nmemFree(this.boundsData);
    }
}
