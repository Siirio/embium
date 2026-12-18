package me.jellysquid.mods.sodium.client.render.chunk.culling;

import com.mojang.blaze3d.platform.GlStateManager;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.opengl.GL42C;
import org.lwjgl.opengl.GL43C;

/**
 * The hierarchical depth of a depth texture: per texel the farthest depth below it, from half resolution down to about
 * 8 texels across.
 */
final class DepthPyramid {
    /** A texture unit neither the game nor a mod is known to use. */
    static final int UNIT = 63;

    private static final String DOWNSAMPLE = """
            #version 430
            layout(local_size_x = 8, local_size_y = 8) in;
            uniform sampler2D src;
            uniform int srcLevel;
            uniform ivec2 srcSize, dstSize;
            layout(r32f, binding = 0) uniform writeonly image2D dst;
            void main() {
                ivec2 p = ivec2(gl_GlobalInvocationID.xy);
                if (p.x >= dstSize.x || p.y >= dstSize.y) return;
                ivec2 s = p * 2;
                // an odd source edge folds into the last texel
                int ex = (p.x == dstSize.x - 1 && (srcSize.x & 1) == 1) ? 2 : 1;
                int ey = (p.y == dstSize.y - 1 && (srcSize.y & 1) == 1) ? 2 : 1;
                float m = 0.0;
                for (int y = 0; y <= ey; y++)
                    for (int x = 0; x <= ex; x++) m = max(m, texelFetch(src, min(s + ivec2(x, y), srcSize - 1), srcLevel).r);
                imageStore(dst, p, vec4(m));
            }
            """;

    private final ComputeProgram program;
    private final int srcLevel, srcSize, dstSize;
    /** read with texelFetch: no depth comparison, and a filter the one-level depth texture is complete under */
    private final int depthSampler, pyramidSampler;

    private int texture;
    private int width, height, levels;

    private DepthPyramid(ComputeProgram program) {
        this.program = program;
        this.srcLevel = program.uniform("srcLevel");
        this.srcSize = program.uniform("srcSize");
        this.dstSize = program.uniform("dstSize");
        this.depthSampler = sampler(GL11C.GL_NEAREST);
        this.pyramidSampler = sampler(GL11C.GL_NEAREST_MIPMAP_NEAREST);

        program.use();
        GL20C.glUniform1i(program.uniform("src"), UNIT);
        GL20C.glUseProgram(0);
    }

    /** Null when the shader does not build. */
    static DepthPyramid create() {
        ComputeProgram program = ComputeProgram.compile("depth pyramid", DOWNSAMPLE);

        return program == null ? null : new DepthPyramid(program);
    }

    private static int sampler(int minFilter) {
        int sampler = GL33C.glGenSamplers();
        GL33C.glSamplerParameteri(sampler, GL30C.GL_TEXTURE_COMPARE_MODE, GL11C.GL_NONE);
        GL33C.glSamplerParameteri(sampler, GL11C.GL_TEXTURE_MIN_FILTER, minFilter);
        GL33C.glSamplerParameteri(sampler, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_NEAREST);
        return sampler;
    }

    /** Builds the pyramid of {@code depth}, a depth texture of the given size. Leaves its program in use. */
    void build(int depth, int width, int height) {
        int active = GlStateManager._getActiveTexture();
        GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + UNIT);

        if (this.texture == 0 || width != this.width || height != this.height) {
            this.allocate(width, height);
        }

        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, depth);
        GL33C.glBindSampler(UNIT, this.depthSampler);
        this.program.use();

        int sourceWidth = width;
        int sourceHeight = height;

        for (int level = 0; level < this.levels; level++) {
            int targetWidth = Math.max(1, sourceWidth / 2);
            int targetHeight = Math.max(1, sourceHeight / 2);

            if (level == 1) {
                GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, this.texture);
                GL33C.glBindSampler(UNIT, this.pyramidSampler);
            }

            if (level > 0) {
                GL42C.glMemoryBarrier(GL42C.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT | GL42C.GL_TEXTURE_FETCH_BARRIER_BIT);
            }

            GL20C.glUniform1i(this.srcLevel, Math.max(0, level - 1));
            GL20C.glUniform2i(this.srcSize, sourceWidth, sourceHeight);
            GL20C.glUniform2i(this.dstSize, targetWidth, targetHeight);
            GL42C.glBindImageTexture(0, this.texture, level, false, 0, GL15C.GL_WRITE_ONLY, GL30C.GL_R32F);
            GL43C.glDispatchCompute((targetWidth + 7) / 8, (targetHeight + 7) / 8, 1);

            sourceWidth = targetWidth;
            sourceHeight = targetHeight;
        }

        GL42C.glMemoryBarrier(GL42C.GL_TEXTURE_FETCH_BARRIER_BIT);
        GL42C.glBindImageTexture(0, 0, 0, false, 0, GL15C.GL_WRITE_ONLY, GL30C.GL_R32F);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, 0);
        GL33C.glBindSampler(UNIT, 0);
        GL13C.glActiveTexture(active);
    }

    private void allocate(int width, int height) {
        if (this.texture != 0) {
            GL11C.glDeleteTextures(this.texture);
        }

        this.width = width;
        this.height = height;

        int levelWidth = Math.max(1, width / 2);
        int levelHeight = Math.max(1, height / 2);
        this.levels = 1;

        while (Math.max(levelWidth, levelHeight) > 8) {
            levelWidth = Math.max(1, levelWidth / 2);
            levelHeight = Math.max(1, levelHeight / 2);
            this.levels++;
        }

        this.texture = GL11C.glGenTextures();
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, this.texture);
        GL42C.glTexStorage2D(GL11C.GL_TEXTURE_2D, this.levels, GL30C.GL_R32F, Math.max(1, width / 2), Math.max(1, height / 2));
    }

    /** Binds the pyramid to {@link #UNIT}; {@link #unbind} undoes it. Returns the texture unit that was active. */
    int bind() {
        int active = GlStateManager._getActiveTexture();
        GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + UNIT);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, this.texture);
        GL33C.glBindSampler(UNIT, this.pyramidSampler);
        return active;
    }

    static void unbind(int previousUnit) {
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, 0);
        GL33C.glBindSampler(UNIT, 0);
        GL13C.glActiveTexture(previousUnit);
    }

    int levels() {
        return this.levels;
    }

    void delete() {
        this.program.delete();
        GL33C.glDeleteSamplers(this.depthSampler);
        GL33C.glDeleteSamplers(this.pyramidSampler);

        if (this.texture != 0) {
            GL11C.glDeleteTextures(this.texture);
        }
    }
}
