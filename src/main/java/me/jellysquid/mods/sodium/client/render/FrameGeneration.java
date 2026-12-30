package me.jellysquid.mods.sodium.client.render;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.platform.Window;
import me.jellysquid.mods.sodium.client.SodiumClientMod;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;

import java.nio.ByteBuffer;

/**
 * Shows frames made between the previous and the current one. Just before the current frame goes to the window, N-1
 * in-between pictures are presented. Without VSync all of them are sent, also past the monitor's refresh rate; with
 * VSync each takes one refresh and there are never more than the monitor can show. Motion is found by block matching on the world
 * without the interface, started from the camera's turn; interface pixels are taken from the current frame unmoved.
 * Needs only OpenGL 3.2, so it works with and without a shader pack. Adds about one frame of input delay.
 * On macOS the VSync limit always applies: its compositor can hold every frame for a refresh whatever the setting says.
 * With the setting at 1, or on a driver that cannot build the shaders, nothing here runs.
 */
public final class FrameGeneration {
    /** one motion vector per this many pixels in each direction */
    private static final int BLOCK = 8;

    private static final String SEARCH = """
            #version 150
            uniform sampler2D previous;
            uniform sampler2D current;
            uniform mat3 turn;
            uniform vec2 focal;
            in vec2 uv;
            out vec4 color;
            float cost(vec2 motion, float spread, float level) {
                vec2 pixel = spread / vec2(textureSize(current, 0));
                float sum = 0.0;
                for (int y = -1; y <= 1; y++) {
                    for (int x = -1; x <= 1; x++) {
                        vec2 p = uv + vec2(x, y) * pixel;
                        vec3 d = abs(textureLod(current, p, level).rgb - textureLod(previous, p + motion, level).rgb);
                        sum += d.r + d.g + d.b;
                    }
                }
                return sum + length(motion) * 0.05;
            }
            void main() {
                vec3 ray = turn * vec3((uv * 2.0 - 1.0) / focal, -1.0);
                vec2 camera = ray.z < -0.01 ? (ray.xy * focal / -ray.z) * 0.5 + 0.5 - uv : vec2(0.0);
                // what the previous frame did not show cannot be matched: the camera's motion is the only answer
                if (any(lessThan(uv + camera, vec2(0.0))) || any(greaterThan(uv + camera, vec2(1.0)))) {
                    color = vec4(camera, 0.0, 1.0);
                    return;
                }
                vec2 best = cost(camera, 8.0, 3.0) < cost(vec2(0.0), 8.0, 3.0) ? camera : vec2(0.0);
                vec2 texel = 1.0 / vec2(textureSize(current, 0));
                for (int level = 5; level >= 0; level--) {
                    float reach = exp2(float(level));
                    float mip = float(max(level - 1, 0));
                    float spread = max(reach, 3.0);
                    vec2 centre = best;
                    float lowest = cost(centre, spread, mip);
                    // coarse levels can pull away from a camera motion that was exact: it stays in the running
                    float turned = cost(camera, spread, mip);
                    if (turned < lowest) {
                        lowest = turned;
                        best = camera;
                    }
                    for (int y = -1; y <= 1; y++) {
                        for (int x = -1; x <= 1; x++) {
                            if (x == 0 && y == 0) continue;
                            vec2 candidate = centre + vec2(x, y) * reach * texel;
                            float value = cost(candidate, spread, mip);
                            if (value < lowest) {
                                lowest = value;
                                best = candidate;
                            }
                        }
                    }
                }
                color = vec4(best, 0.0, 1.0);
            }
            """;
    /** drops single wrong vectors: of the 3x3 neighbours keeps the one closest to all others */
    private static final String MEDIAN = """
            #version 150
            uniform sampler2D image;
            out vec4 color;
            void main() {
                ivec2 last = textureSize(image, 0) - 1;
                vec2 v[9];
                for (int i = 0; i < 9; i++) {
                    ivec2 p = ivec2(gl_FragCoord.xy) + ivec2(i % 3 - 1, i / 3 - 1);
                    v[i] = texelFetch(image, clamp(p, ivec2(0), last), 0).rg;
                }
                vec2 best = v[4];
                float lowest = 1e9;
                for (int i = 0; i < 9; i++) {
                    float sum = 0.0;
                    for (int j = 0; j < 9; j++) sum += distance(v[i], v[j]);
                    if (sum < lowest) {
                        lowest = sum;
                        best = v[i];
                    }
                }
                color = vec4(best, 0.0, 1.0);
            }
            """;
    private static final String BETWEEN = """
            #version 150
            uniform sampler2D previous;
            uniform sampler2D current;
            uniform sampler2D motion;
            uniform sampler2D shown;
            uniform float time;
            in vec2 uv;
            out vec4 color;
            void main() {
                // vectors are stored where the current frame has the thing, not where it is at this time: step there
                vec2 m = texture(motion, uv).rg;
                for (int i = 0; i < 3; i++) m = texture(motion, uv - m * (1.0 - time)).rg;
                vec2 from = uv + m * time, to = uv - m * (1.0 - time);
                vec3 a = textureLod(previous, from, 0.0).rgb;
                vec3 b = textureLod(current, to, 0.0).rgb;
                // at the edges one of the two frames may not show the place at all: then only the other counts
                if (from != clamp(from, 0.0, 1.0)) a = b;
                else if (to != clamp(to, 0.0, 1.0)) b = a;
                // where the two disagree, a blend would show both: take the nearer one in time
                vec3 moved = mix(mix(a, b, time), time < 0.5 ? a : b, smoothstep(0.15, 0.4, distance(a, b)));
                vec3 ui = textureLod(shown, uv, 0.0).rgb;
                vec3 difference = abs(ui - textureLod(current, uv, 0.0).rgb);
                bool covered = max(difference.r, max(difference.g, difference.b)) > 1.5 / 255.0;
                color = vec4(covered ? ui : moved, 1.0);
            }
            """;

    private static int search, median, between, vertices;
    private static boolean unsupported;
    private static int turnUniform, focalUniform, timeUniform;
    private static int previous, current, shown, motion, rawMotion, framebuffer;
    private static int width, height;

    private static final Matrix3f view = new Matrix3f();
    private static final Matrix3f previousView = new Matrix3f();
    private static final Matrix4f projection = new Matrix4f();
    /** world frames captured in a row; two are needed */
    private static int captured;
    private static boolean fresh;
    private static long lastFrame;
    private static float frameSeconds;
    private static int presentedPerFrame = 1;
    private static long countingSince;
    private static int sentToWindow;
    private static int renderedSinceCounting;
    private static int shownPerSecond;
    private static int renderedPerSecond;

    private FrameGeneration() {}

    /** false after the graphics driver has refused the shaders */
    public static boolean supported() {
        return !unsupported;
    }

    public static boolean active() {
        return !unsupported && SodiumClientMod.options().performance.frameGeneration > 1;
    }

    /** frames shown for each rendered one in the last frame */
    public static int presentedPerFrame() {
        return presentedPerFrame;
    }

    /** frames sent to the window in the last second, the generated ones included */
    public static int shownPerSecond() {
        return shownPerSecond;
    }

    /** frames the game rendered itself in that same second */
    public static int renderedPerSecond() {
        return renderedPerSecond;
    }

    private static void countShown(long now, int frames) {
        sentToWindow += frames;
        renderedSinceCounting++;
        long elapsed = now - countingSince;
        if (elapsed < 1_000_000_000L) return;
        shownPerSecond = (int) Math.round(sentToWindow * 1e9 / elapsed);
        renderedPerSecond = (int) Math.round(renderedSinceCounting * 1e9 / elapsed);
        sentToWindow = 0;
        renderedSinceCounting = 0;
        countingSince = now;
    }

    /** the world's projection; the one bound after the world belongs to the hand */
    public static void worldProjection(Matrix4f matrix) {
        projection.set(matrix);
    }

    /** after the world is drawn and enlarged, before the interface */
    public static void captureWorld() {
        Minecraft client = Minecraft.getInstance();
        if (!active()) return;
        var target = client.getMainRenderTarget();
        allocate(target.width, target.height);

        int swapped = previous;
        previous = current;
        current = swapped;
        copy(target.frameBufferId, current);
        GL30C.glGenerateMipmap(GL11C.GL_TEXTURE_2D);
        RenderSystem.bindTexture(0);
        target.bindWrite(true);

        Camera camera = client.gameRenderer.getMainCamera();
        previousView.set(view);
        view.rotationX((float) Math.toRadians(camera.getXRot()))
                .rotateY((float) Math.toRadians(camera.getYRot() + 180.0f));
        captured = Math.min(captured + 1, 2);
        fresh = true;
    }

    /** the current frame is complete in the main target and not yet on the window */
    public static void present() {
        Minecraft client = Minecraft.getInstance();
        int chosen = SodiumClientMod.options().performance.frameGeneration;
        if (!active() || !build()) {
            release();
            return;
        }

        long now = System.nanoTime();
        float seconds = Math.min((now - lastFrame) * 1e-9f, 0.25f);
        lastFrame = now;
        frameSeconds = frameSeconds == 0 ? seconds : frameSeconds * 0.9f + seconds * 0.1f;

        boolean usable = fresh && client.screen == null && client.getOverlay() == null;
        fresh = false;
        if (!usable) captured = 0;

        Window window = client.getWindow();
        // with VSync every frame waits for a refresh: more than fit into one rendered frame would slow the game down
        int count = chosen;
        if (Minecraft.ON_OSX || client.options.enableVsync().get()) {
            count = Math.min(chosen, Math.max(1, (int) (frameSeconds * window.getRefreshRate() + 0.25f)));
        }
        if (captured < 2 || count < 2) {
            presentedPerFrame = 1;
            countShown(now, 1);
            return;
        }
        var target = client.getMainRenderTarget();
        if (target.width != width || target.height != height) return;
        presentedPerFrame = count;
        countShown(now, count);

        int unit = GlStateManager._getActiveTexture();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableBlend();
        RenderSystem.disableCull();
        RenderSystem.colorMask(true, true, true, true);
        GlStateManager._glBindVertexArray(vertices);
        RenderSystem.activeTexture(GL20C.GL_TEXTURE0);
        copy(target.frameBufferId, shown);

        findMotion();

        GlStateManager._glBindFramebuffer(GL30C.GL_FRAMEBUFFER, 0);
        GlStateManager._viewport(0, 0, window.getWidth(), window.getHeight());
        bind(0, previous);
        bind(1, current);
        bind(2, motion);
        bind(3, shown);
        GlStateManager._glUseProgram(between);
        for (int i = 1; i < count; i++) {
            GL20C.glUniform1f(timeUniform, (float) i / count);
            GL20C.glDrawArrays(GL20C.GL_TRIANGLES, 0, 3);
            GLFW.glfwSwapBuffers(window.getWindow());
        }

        for (int i = 3; i >= 0; i--) bind(i, 0);
        RenderSystem.activeTexture(unit);
        GlStateManager._glBindVertexArray(0);
        BufferUploader.invalidate();
        GlStateManager._glUseProgram(0);
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
    }

    private static void findMotion() {
        int w = Math.max(1, width / BLOCK);
        int h = Math.max(1, height / BLOCK);
        GlStateManager._viewport(0, 0, w, h);
        GlStateManager._glBindFramebuffer(GL30C.GL_FRAMEBUFFER, framebuffer);

        GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER, GL30C.GL_COLOR_ATTACHMENT0, GL11C.GL_TEXTURE_2D, rawMotion, 0);
        bind(0, previous);
        bind(1, current);
        GlStateManager._glUseProgram(search);
        // view space of the current frame to view space of the previous one
        Matrix3f turn = new Matrix3f(view).transpose();
        previousView.mul(turn, turn);
        GL20C.glUniformMatrix3fv(turnUniform, false, turn.get(new float[9]));
        GL20C.glUniform2f(focalUniform, projection.m00(), projection.m11());
        GL20C.glDrawArrays(GL20C.GL_TRIANGLES, 0, 3);

        GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER, GL30C.GL_COLOR_ATTACHMENT0, GL11C.GL_TEXTURE_2D, motion, 0);
        bind(1, 0);
        bind(0, rawMotion);
        GlStateManager._glUseProgram(median);
        GL20C.glDrawArrays(GL20C.GL_TRIANGLES, 0, 3);
    }

    private static void bind(int unit, int texture) {
        RenderSystem.activeTexture(GL20C.GL_TEXTURE0 + unit);
        RenderSystem.bindTexture(texture);
    }

    /** leaves the texture bound on the active unit */
    private static void copy(int source, int texture) {
        GlStateManager._glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, source);
        RenderSystem.bindTexture(texture);
        GL11C.glCopyTexSubImage2D(GL11C.GL_TEXTURE_2D, 0, 0, 0, 0, 0, width, height);
    }

    private static void allocate(int w, int h) {
        if (w == width && h == height && current != 0) return;
        deleteTextures();
        width = w;
        height = h;
        previous = texture(w, h, GL11C.GL_RGBA8, GL11C.GL_LINEAR_MIPMAP_NEAREST, true);
        current = texture(w, h, GL11C.GL_RGBA8, GL11C.GL_LINEAR_MIPMAP_NEAREST, true);
        shown = texture(w, h, GL11C.GL_RGBA8, GL11C.GL_LINEAR, false);
        rawMotion = texture(Math.max(1, w / BLOCK), Math.max(1, h / BLOCK), GL30C.GL_RG16F, GL11C.GL_NEAREST, false);
        motion = texture(Math.max(1, w / BLOCK), Math.max(1, h / BLOCK), GL30C.GL_RG16F, GL11C.GL_LINEAR, false);
        framebuffer = GL30C.glGenFramebuffers();
    }

    private static int texture(int w, int h, int format, int minFilter, boolean mipmaps) {
        int id = GlStateManager._genTexture();
        RenderSystem.bindTexture(id);
        int magFilter = minFilter == GL11C.GL_NEAREST ? GL11C.GL_NEAREST : GL11C.GL_LINEAR;
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, minFilter);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, magFilter);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_S, GL30C.GL_CLAMP_TO_EDGE);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_T, GL30C.GL_CLAMP_TO_EDGE);
        GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, format, w, h, 0, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        if (mipmaps) GL30C.glGenerateMipmap(GL11C.GL_TEXTURE_2D);
        RenderSystem.bindTexture(0);
        return id;
    }

    private static boolean build() {
        if (search != 0) return true;
        try {
            create();
            GlStateManager._glUseProgram(0);
            return true;
        } catch (IllegalStateException refused) {
            unsupported = true;
            GlStateManager._glUseProgram(0);
            SodiumClientMod.logger().warn("Frame generation is off: the graphics driver refused its shaders", refused);
            return false;
        }
    }

    private static void create() {
        int vertex = RenderScale.compile(GL20C.GL_VERTEX_SHADER, RenderScale.VERTEX);
        search = RenderScale.link(vertex, SEARCH);
        median = RenderScale.link(vertex, MEDIAN);
        between = RenderScale.link(vertex, BETWEEN);
        GL20C.glDeleteShader(vertex);
        vertices = GL30C.glGenVertexArrays();
        sampler(search, "previous", 0);
        sampler(search, "current", 1);
        sampler(between, "previous", 0);
        sampler(between, "current", 1);
        sampler(between, "motion", 2);
        sampler(between, "shown", 3);
        turnUniform = GL20C.glGetUniformLocation(search, "turn");
        focalUniform = GL20C.glGetUniformLocation(search, "focal");
        timeUniform = GL20C.glGetUniformLocation(between, "time");
    }

    private static void sampler(int program, String name, int unit) {
        GlStateManager._glUseProgram(program);
        GL20C.glUniform1i(GL20C.glGetUniformLocation(program, name), unit);
    }

    private static void release() {
        presentedPerFrame = 1;
        captured = 0;
        deleteTextures();
    }

    private static void deleteTextures() {
        if (current == 0) return;
        for (int id : new int[] {previous, current, shown, rawMotion, motion}) GlStateManager._deleteTexture(id);
        GL30C.glDeleteFramebuffers(framebuffer);
        previous = current = shown = rawMotion = motion = framebuffer = 0;
        captured = 0;
    }
}
