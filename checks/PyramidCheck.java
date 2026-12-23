package me.jellysquid.mods.sodium.client.render.chunk.culling;

import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.opengl.GL;
import java.util.Arrays;
import java.util.Random;
import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.opengl.GL30C.GL_DEPTH_COMPONENT32F;

public class PyramidCheck {
    public static void main(String[] args) {
        if (!glfwInit()) throw new AssertionError();
        glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
        long window = glfwCreateWindow(64, 64, "depth", 0, 0);
        glfwMakeContextCurrent(window);
        GL.createCapabilities();
        RenderSystem.initRenderThread();
        System.out.println(glGetString(GL_RENDERER));
        DepthPyramid pyramid = DepthPyramid.create();
        int depth = glGenTextures();
        for (int[] size : new int[][]{{1,37},{47,1},{3,3},{1365,767},{1920,1080},{2560,1440}}) {
            int w = size[0], h = size[1];
            float[] data = new float[w*h];
            Random rng = new Random(42);
            for (int i = 0; i < data.length; i++) data[i] = rng.nextFloat();
            glBindTexture(GL_TEXTURE_2D, depth);
            glTexImage2D(GL_TEXTURE_2D,0,GL_DEPTH_COMPONENT32F,w,h,0,GL_DEPTH_COMPONENT,GL_FLOAT,data);
            glBindTexture(GL_TEXTURE_2D,0);
            pyramid.build(depth,w,h);
            int unit = pyramid.bind();
            for (int level = 0; level < pyramid.levels(); level++) {
                int xSize = Math.max(1,w/2), ySize = Math.max(1,h/2);
                float[] expected = new float[xSize*ySize], actual = new float[expected.length];
                for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                    int i = Math.min(y/2,ySize-1)*xSize + Math.min(x/2,xSize-1);
                    expected[i] = Math.max(expected[i],data[y*w+x]);
                }
                glGetTexImage(GL_TEXTURE_2D,level,GL_RED,GL_FLOAT,actual);
                if (!Arrays.equals(expected,actual)) throw new AssertionError(w+"x"+h+" level "+level);
                data = expected;
                w = xSize;
                h = ySize;
            }
            DepthPyramid.unbind(unit);
            if (glGetError()!=GL_NO_ERROR) throw new AssertionError("GL");
            System.out.print(size[0]+"x"+size[1]+" exact ");
            if (size[0]>1000) {
                long[] times = new long[11];
                for (int i = -3; i < times.length; i++) {
                    glFinish();
                    long start = System.nanoTime();
                    for (int j = 0; j < 200; j++) pyramid.build(depth,size[0],size[1]);
                    glFinish();
                    if (i>=0) times[i] = (System.nanoTime()-start)/200;
                }
                Arrays.sort(times);
                System.out.print(times[5]+" ns");
            }
            System.out.println();
        }
        pyramid.delete();
        glDeleteTextures(depth);
        glfwDestroyWindow(window);
        glfwTerminate();
    }
}
