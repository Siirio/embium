import me.jellysquid.mods.sodium.client.render.chunk.culling.HiZCulling;
import me.jellysquid.mods.sodium.client.render.chunk.data.SectionBounds;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL14C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL42C;
import org.lwjgl.system.MemoryUtil;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.FloatBuffer;
import java.util.List;
import java.util.Random;

/**
 * The GPU chunk culling on this machine's driver, in a hidden window: a wall fills the depth buffer 20 blocks ahead
 * and sections in front of it, behind it and with meshes reaching past their section are tested. Also that a packed
 * mesh box always holds its vertices.
 *
 *   java -cp <classpath> checks/GpuCullingCheck.java
 */
public class GpuCullingCheck {
    private static final int WIDTH = 1365, HEIGHT = 767;

    private record Case(String name, float x, float y, float z, int box, int drawn) {}

    public static void main(String[] args) throws Exception {
        checkBounds();

        if (!GLFW.glfwInit()) {
            throw new IllegalStateException("no GLFW");
        }

        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
        long window = GLFW.glfwCreateWindow(64, 64, "check", 0, 0);
        GLFW.glfwMakeContextCurrent(window);
        GL.createCapabilities();
        com.mojang.blaze3d.systems.RenderSystem.initRenderThread();

        HiZCulling culling = HiZCulling.create();

        if (culling == null) {
            throw new IllegalStateException("culling was not created (see the log above)");
        }

        Matrix4f viewProj = new Matrix4f().perspective((float) Math.toRadians(70), WIDTH / (float) HEIGHT, 0.05f, 512f);
        float wall = viewProj.transformProject(new org.joml.Vector3f(0, 0, -20)).z * 0.5f + 0.5f;

        int depth = GL11C.glGenTextures();
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, depth);
        FloatBuffer pixels = MemoryUtil.memAllocFloat(WIDTH * HEIGHT);
        for (int i = 0; i < WIDTH * HEIGHT; i++) pixels.put(i, wall);
        GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL14C.GL_DEPTH_COMPONENT24, WIDTH, HEIGHT, 0, GL11C.GL_DEPTH_COMPONENT, GL11C.GL_FLOAT, pixels);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, 0);

        int whole = SectionBounds.pack(0, 0, 0, 16, 16, 16);
        List<Case> cases = List.of(
                new Case("behind the wall", -8, -8, -60, whole, 0),
                new Case("in front of it", -8, -8, -18, whole, 1),
                new Case("behind, mesh reaching 8 blocks towards the camera", -8, -8, -52, SectionBounds.pack(0, 0, 0, 16, 16, 24), 0),
                new Case("straddling, mesh reaching in front", -8, -8, -38, SectionBounds.pack(0, 0, 0, 16, 16, 24), 1),
                new Case("beside the view", 200, -8, -22, whole, 0),
                new Case("behind, extent unknown", -8, -8, -60, SectionBounds.UNBOUNDED, 1),
                new Case("behind, one floor layer", -8, -8, -60, SectionBounds.pack(0, 0, 0, 16, 1, 16), 0));

        int[] drawn = run(culling, cases, viewProj, depth);
        int failures = 0;

        for (int i = 0; i < cases.size(); i++) {
            boolean ok = drawn[i] == cases.get(i).drawn();
            failures += ok ? 0 : 1;
            System.out.println((ok ? "ok    " : "FAIL  ") + cases.get(i).name() + ": drawn " + drawn[i]);
        }

        int error = GL11C.glGetError();
        culling.delete();
        GLFW.glfwDestroyWindow(window);
        GLFW.glfwTerminate();

        if (failures != 0 || error != 0) {
            throw new AssertionError(failures + " cases failed, GL error " + error);
        }

        System.out.println("GPU culling check passed");
    }

    /** Drives the culling's own buffers and shader, with one region per case at the case's position. */
    private static int[] run(HiZCulling culling, List<Case> cases, Matrix4f viewProj, int depth) throws Exception {
        long commands = field(culling, "commandData").getLong(culling);
        long regions = field(culling, "regionData").getLong(culling);
        long bounds = field(culling, "boundsData").getLong(culling);
        Class<?> draw = Class.forName(HiZCulling.class.getName() + "$Draw");
        Constructor<?> make = draw.getDeclaredConstructors()[0];
        make.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<Object> draws = (List<Object>) field(culling, "draws").get(culling);

        for (int i = 0; i < cases.size(); i++) {
            Case c = cases.get(i);
            long command = commands + i * 20L;
            MemoryUtil.memPutInt(command, 6);
            MemoryUtil.memPutInt(command + 4, 1);
            MemoryUtil.memPutInt(command + 8, 0);
            MemoryUtil.memPutInt(command + 12, 0);
            MemoryUtil.memPutInt(command + 16, i << 8);
            MemoryUtil.memPutFloat(regions + i * 16L, c.x());
            MemoryUtil.memPutFloat(regions + i * 16L + 4, c.y());
            MemoryUtil.memPutFloat(regions + i * 16L + 8, c.z());
            MemoryUtil.memPutInt(regions + i * 16L + 12, i * 256);
            MemoryUtil.memPutInt(bounds + i * 4L, c.box());
            draws.add(make.newInstance(null, 0f, 0f, 0f, i, 1));
        }

        field(culling, "commandCount").setInt(culling, cases.size());
        ((Matrix4f) field(culling, "viewProj").get(culling)).set(viewProj);
        field(culling, "depthTexture").setInt(culling, depth);
        field(culling, "depthWidth").setInt(culling, WIDTH);
        field(culling, "depthHeight").setInt(culling, HEIGHT);

        method(culling, "upload").invoke(culling);
        method(culling, "buildPyramid").invoke(culling);
        long start = field(culling, "outStart").getLong(culling) / 20;
        method(culling, "dispatch", int.class, int.class).invoke(culling, 0, (int) start);
        GL42C.glMemoryBarrier(GL42C.GL_BUFFER_UPDATE_BARRIER_BIT);

        int[] out = new int[cases.size() * 5];
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, field(culling, "outBuffer").getInt(culling));
        GL15C.glGetBufferSubData(GL15C.GL_ARRAY_BUFFER, start * 20, out);
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, 0);
        GL30C.glBindVertexArray(0);

        int[] drawn = new int[cases.size()];
        for (int i = 0; i < drawn.length; i++) drawn[i] = out[i * 5 + 1];
        return drawn;
    }

    private static void checkBounds() {
        Random random = new Random(1);

        for (int run = 0; run < 1_000_000; run++) {
            float[] v = new float[6];
            for (int axis = 0; axis < 3; axis++) {
                float a = random.nextInt(8) == 0 ? random.nextInt(33) - 8 : random.nextFloat() * 36 - 10;
                float b = random.nextInt(8) == 0 ? a : random.nextFloat() * 36 - 10;
                v[axis] = Math.min(a, b);
                v[axis + 3] = Math.max(a, b);
            }

            int box = SectionBounds.pack(v[0], v[1], v[2], v[3], v[4], v[5]);
            boolean inside = v[0] >= -8 && v[1] >= -8 && v[2] >= -8 && v[3] <= 24 && v[4] <= 24 && v[5] <= 24;

            if (inside == (box == SectionBounds.UNBOUNDED) && inside) {
                throw new AssertionError("no box for a mesh inside the range");
            }

            if (!inside && box != SectionBounds.UNBOUNDED) {
                throw new AssertionError("a box for a mesh outside the range");
            }

            if (box == SectionBounds.UNBOUNDED) {
                continue;
            }

            int union = SectionBounds.union(box, SectionBounds.pack(1, 2, 3, 4, 5, 6));

            for (int axis = 0; axis < 3; axis++) {
                int low = ((box >>> (5 * axis)) & 31) - 8, high = ((box >>> (15 + 5 * axis)) & 31) - 7;
                int unionLow = ((union >>> (5 * axis)) & 31) - 8, unionHigh = ((union >>> (15 + 5 * axis)) & 31) - 7;

                if (low > v[axis] || high < v[axis + 3] || unionLow > low || unionHigh < high) {
                    throw new AssertionError("vertex outside its box, axis " + axis + " " + v[axis] + ".." + v[axis + 3]);
                }
            }
        }

        System.out.println("ok    1000000 packed boxes hold their vertices");
    }

    private static Field field(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static Method method(Object target, String name, Class<?>... types) throws Exception {
        Method method = target.getClass().getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method;
    }
}
