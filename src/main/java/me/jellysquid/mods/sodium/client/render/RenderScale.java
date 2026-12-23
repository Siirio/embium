package me.jellysquid.mods.sodium.client.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import me.jellysquid.mods.sodium.client.SodiumClientMod;
import me.jellysquid.mods.sodium.mixin.features.options.render_scale.MinecraftAccessor;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;

/**
 * The world (with a shader pack too) is drawn into a target smaller than the window and enlarged onto the window's
 * target before the interface is drawn, which stays sharp. The enlarge passes are AMD FidelityFX Super Resolution 1.0:
 * the edge-adaptive upsample (EASU) into a window-sized target, then the contrast-adaptive sharpening (RCAS).
 * Needs only OpenGL 3.2. At 100% nothing here runs.
 */
public final class RenderScale {
    private static final String VERTEX = """
            #version 150
            out vec2 uv;
            void main() {
                uv = vec2((gl_VertexID & 1) * 2.0, (gl_VertexID & 2) * 1.0);
                gl_Position = vec4(uv * 2.0 - 1.0, 0.0, 1.0);
            }
            """;
    private static final String EASU = """
            #version 150
            uniform sampler2D image;
            in vec2 uv;
            out vec4 color;
            vec3 at(ivec2 p) { return texelFetch(image, clamp(p, ivec2(0), textureSize(image, 0) - 1), 0).rgb; }
            float luma(vec3 c) { return c.g + 0.5 * (c.r + c.b); }
            void edge(inout vec2 dir, inout float len, float w, float a, float b, float c, float d, float e) {
                float dirX = d - b;
                float dirY = e - a;
                dir += vec2(dirX, dirY) * w;
                float lenX = clamp(abs(dirX) / max(max(abs(d - c), abs(c - b)), 1.0 / 32768.0), 0.0, 1.0);
                float lenY = clamp(abs(dirY) / max(max(abs(e - c), abs(c - a)), 1.0 / 32768.0), 0.0, 1.0);
                len += (lenX * lenX + lenY * lenY) * w;
            }
            void tap(inout vec3 sum, inout float weight, vec2 off, vec2 dir, vec2 len, float lob, float clp, vec3 c) {
                vec2 v = vec2(dot(off, dir), dot(off, vec2(-dir.y, dir.x))) * len;
                float d2 = min(dot(v, v), clp);
                float base = 0.4 * d2 - 1.0;
                float window = lob * d2 - 1.0;
                float w = (1.5625 * base * base - 0.5625) * window * window;
                sum += c * w;
                weight += w;
            }
            void main() {
                vec2 p = uv * vec2(textureSize(image, 0)) - 0.5;
                ivec2 o = ivec2(floor(p));
                vec2 f = p - vec2(o);
                vec3 b = at(o + ivec2(0, -1)), c = at(o + ivec2(1, -1));
                vec3 e = at(o + ivec2(-1, 0)), k0 = at(o), g = at(o + ivec2(1, 0)), h = at(o + ivec2(2, 0));
                vec3 i = at(o + ivec2(-1, 1)), j = at(o + ivec2(0, 1)), k = at(o + ivec2(1, 1)), l = at(o + ivec2(2, 1));
                vec3 n = at(o + ivec2(0, 2)), q = at(o + ivec2(1, 2));
                float bL = luma(b), cL = luma(c), eL = luma(e), fL = luma(k0), gL = luma(g), hL = luma(h);
                float iL = luma(i), jL = luma(j), kL = luma(k), lL = luma(l), nL = luma(n), qL = luma(q);
                vec2 dir = vec2(0.0);
                float len = 0.0;
                edge(dir, len, (1.0 - f.x) * (1.0 - f.y), bL, eL, fL, gL, jL);
                edge(dir, len, f.x * (1.0 - f.y), cL, fL, gL, hL, kL);
                edge(dir, len, (1.0 - f.x) * f.y, fL, iL, jL, kL, nL);
                edge(dir, len, f.x * f.y, gL, jL, kL, lL, qL);
                float square = dot(dir, dir);
                dir = square < 1.0 / 32768.0 ? vec2(1.0, 0.0) : dir * inversesqrt(square);
                len *= 0.5;
                len *= len;
                float stretch = dot(dir, dir) / max(abs(dir.x), abs(dir.y));
                vec2 size = vec2(1.0 + (stretch - 1.0) * len, 1.0 - 0.5 * len);
                float lob = 0.5 - 0.29 * len;
                float clp = 1.0 / lob;
                vec3 sum = vec3(0.0);
                float weight = 0.0;
                tap(sum, weight, vec2(0.0, -1.0) - f, dir, size, lob, clp, b);
                tap(sum, weight, vec2(1.0, -1.0) - f, dir, size, lob, clp, c);
                tap(sum, weight, vec2(-1.0, 1.0) - f, dir, size, lob, clp, i);
                tap(sum, weight, vec2(0.0, 1.0) - f, dir, size, lob, clp, j);
                tap(sum, weight, vec2(0.0, 0.0) - f, dir, size, lob, clp, k0);
                tap(sum, weight, vec2(-1.0, 0.0) - f, dir, size, lob, clp, e);
                tap(sum, weight, vec2(1.0, 1.0) - f, dir, size, lob, clp, k);
                tap(sum, weight, vec2(2.0, 1.0) - f, dir, size, lob, clp, l);
                tap(sum, weight, vec2(2.0, 0.0) - f, dir, size, lob, clp, h);
                tap(sum, weight, vec2(1.0, 0.0) - f, dir, size, lob, clp, g);
                tap(sum, weight, vec2(1.0, 2.0) - f, dir, size, lob, clp, q);
                tap(sum, weight, vec2(0.0, 2.0) - f, dir, size, lob, clp, n);
                vec3 low = min(min(k0, g), min(j, k)), high = max(max(k0, g), max(j, k));
                color = vec4(clamp(sum / weight, low, high), 1.0);
            }
            """;
    private static final String RCAS = """
            #version 150
            uniform sampler2D image;
            out vec4 color;
            vec3 at(ivec2 p) { return texelFetch(image, clamp(p, ivec2(0), textureSize(image, 0) - 1), 0).rgb; }
            void main() {
                ivec2 p = ivec2(gl_FragCoord.xy);
                vec3 b = at(p + ivec2(0, -1)), d = at(p + ivec2(-1, 0)), e = at(p);
                vec3 f = at(p + ivec2(1, 0)), h = at(p + ivec2(0, 1));
                vec3 low = min(min(b, d), min(f, h)), high = max(max(b, d), max(f, h));
                vec3 hitLow = low / max(4.0 * high, vec3(1.0 / 32768.0));
                vec3 hitHigh = (1.0 - high) / min(4.0 * low - 4.0, vec3(-1.0 / 32768.0));
                vec3 limit = max(-hitLow, hitHigh);
                float lobe = max(-0.1875, min(max(limit.r, max(limit.g, limit.b)), 0.0)) * 0.87;
                color = vec4((lobe * (b + d + f + h) + e) / (4.0 * lobe + 1.0), 1.0);
            }
            """;

    private static TextureTarget small, upsampled;
    private static RenderTarget full;
    private static int easu, rcas, vertices;

    private RenderScale() {}

    /**
     * true when the small target is bound while the viewport still has the window's size. Any other viewport stays:
     * the shader mod rebinds the main target in the middle of its shadow pass and goes on drawing the shadow map.
     */
    public static boolean needsViewport(Object target) {
        return target == small && full != null
                && GlStateManager.Viewport.width() == full.width && GlStateManager.Viewport.height() == full.height;
    }

    /** before the world is drawn */
    public static void begin() {
        Minecraft client = Minecraft.getInstance();
        int percent = SodiumClientMod.options().performance.renderScalePercent;
        // Fabulous keeps its own window-sized layers that copy the main depth: not scalable
        if (percent >= 100 || client.level == null || Minecraft.useShaderTransparency()) {
            release();
            return;
        }
        RenderTarget window = client.getMainRenderTarget();
        int width = Math.max(1, window.width * percent / 100);
        int height = Math.max(1, window.height * percent / 100);
        if (small == null) {
            small = new TextureTarget(width, height, true, Minecraft.ON_OSX);
        } else if (small.width != width || small.height != height) {
            small.resize(width, height, Minecraft.ON_OSX);
        }
        // a mod may have enabled stencil on the window's target and expects it while the world is drawn
        if (window.isStencilEnabled() && !small.isStencilEnabled()) small.enableStencil();

        full = window;
        ((MinecraftAccessor) client).embeddium$setMainRenderTarget(small);
        small.clear(Minecraft.ON_OSX);
        small.bindWrite(true);
    }

    /** after the world is drawn, before the interface */
    public static void end() {
        if (full == null) return;
        ((MinecraftAccessor) Minecraft.getInstance()).embeddium$setMainRenderTarget(full);
        full.bindWrite(true);
        full = null;
        enlarge();
    }

    private static void release() {
        if (small != null) {
            small.destroyBuffers();
            small = null;
            if (upsampled != null) {
                upsampled.destroyBuffers();
                upsampled = null;
            }
            Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
        }
    }

    private static void enlarge() {
        if (easu == 0) create();
        RenderTarget window = Minecraft.getInstance().getMainRenderTarget();
        if (upsampled == null) {
            upsampled = new TextureTarget(window.width, window.height, false, Minecraft.ON_OSX);
        } else if (upsampled.width != window.width || upsampled.height != window.height) {
            upsampled.resize(window.width, window.height, Minecraft.ON_OSX);
        }
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableBlend();
        RenderSystem.disableCull();
        RenderSystem.colorMask(true, true, true, true);
        int unit = GlStateManager._getActiveTexture();
        RenderSystem.activeTexture(GL20C.GL_TEXTURE0);
        GlStateManager._glBindVertexArray(vertices);
        upsampled.bindWrite(true);
        RenderSystem.bindTexture(small.getColorTextureId());
        GlStateManager._glUseProgram(easu);
        GL20C.glDrawArrays(GL20C.GL_TRIANGLES, 0, 3);
        window.bindWrite(true);
        RenderSystem.bindTexture(upsampled.getColorTextureId());
        GlStateManager._glUseProgram(rcas);
        GL20C.glDrawArrays(GL20C.GL_TRIANGLES, 0, 3);
        GlStateManager._glBindVertexArray(0);
        BufferUploader.invalidate();
        GlStateManager._glUseProgram(0);
        RenderSystem.bindTexture(0);
        RenderSystem.activeTexture(unit);
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
    }

    private static void create() {
        int vertex = compile(GL20C.GL_VERTEX_SHADER, VERTEX);
        easu = link(vertex, EASU);
        rcas = link(vertex, RCAS);
        GL20C.glDeleteShader(vertex);
        vertices = GL30C.glGenVertexArrays();
    }

    private static int link(int vertex, String source) {
        int fragment = compile(GL20C.GL_FRAGMENT_SHADER, source);
        int program = GL20C.glCreateProgram();
        GL20C.glAttachShader(program, vertex);
        GL20C.glAttachShader(program, fragment);
        GL30C.glBindFragDataLocation(program, 0, "color");
        GL20C.glLinkProgram(program);
        if (GL20C.glGetProgrami(program, GL20C.GL_LINK_STATUS) == 0) {
            throw new IllegalStateException("render scale program: " + GL20C.glGetProgramInfoLog(program));
        }
        GL20C.glDeleteShader(fragment);
        GlStateManager._glUseProgram(program);
        GL20C.glUniform1i(GL20C.glGetUniformLocation(program, "image"), 0);
        return program;
    }

    private static int compile(int type, String source) {
        int shader = GL20C.glCreateShader(type);
        GL20C.glShaderSource(shader, source);
        GL20C.glCompileShader(shader);
        if (GL20C.glGetShaderi(shader, GL20C.GL_COMPILE_STATUS) == 0) {
            throw new IllegalStateException("render scale shader: " + GL20C.glGetShaderInfoLog(shader));
        }
        return shader;
    }
}
