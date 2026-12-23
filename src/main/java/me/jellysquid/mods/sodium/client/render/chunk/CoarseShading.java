package me.jellysquid.mods.sodium.client.render.chunk;

import me.jellysquid.mods.sodium.client.SodiumClientMod;
import org.embeddedt.embeddium.render.ShaderModBridge;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL21C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL42C;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

import static org.lwjgl.opengl.NVShadingRateImage.*;

/** Optional peripheral 2x2 shading for terrain without a shader pack. */
public final class CoarseShading {
    /** full rate inside the ellipse of this size relative to the screen's half axes; about half of the screen */
    private static final float FULL_RATE_RADIUS = 0.75F;

    private static int texture, width, height;
    private static final int[] viewport = new int[4];

    private CoarseShading() {}

    public static boolean supported() {
        return GL.getCapabilities().GL_NV_shading_rate_image;
    }

    private static final int[] PALETTE = {
            GL_SHADING_RATE_1_INVOCATION_PER_PIXEL_NV, GL_SHADING_RATE_1_INVOCATION_PER_2X2_PIXELS_NV };

    /** True when the caller must restore the shading rate with end(). */
    public static boolean begin() {
        if (!SodiumClientMod.options().performance.coarsePeripheralShading || !supported()) return false;

        // Shader packs can reconstruct positions from per-pixel depth in every terrain layer.
        if (ShaderModBridge.areShadersEnabled() || ShaderModBridge.isRenderingShadowPass()) return false;

        // only the view itself: a shadow map or another off-screen pass has its own size, and its "periphery" is the world
        GL11C.glGetIntegerv(GL11C.GL_VIEWPORT, viewport);
        var target = Minecraft.getInstance().getMainRenderTarget();
        if (viewport[2] != target.width || viewport[3] != target.height) return false;

        if (width != target.width || height != target.height) create(target.width, target.height);

        glShadingRateImagePaletteNV(0, 0, PALETTE);
        glBindShadingRateImageNV(texture);
        GL11C.glEnable(GL_SHADING_RATE_IMAGE_NV);
        return true;
    }

    public static void end() {
        GL11C.glDisable(GL_SHADING_RATE_IMAGE_NV);
        glBindShadingRateImageNV(0);
    }

    /** one texel per block of pixels the driver names, 0 = full rate, 1 = coarse */
    private static void create(int targetWidth, int targetHeight) {
        if (texture != 0) GL11C.glDeleteTextures(texture);

        int texelWidth = GL11C.glGetInteger(GL_SHADING_RATE_IMAGE_TEXEL_WIDTH_NV);
        int texelHeight = GL11C.glGetInteger(GL_SHADING_RATE_IMAGE_TEXEL_HEIGHT_NV);
        int columns = (targetWidth + texelWidth - 1) / texelWidth;
        int rows = (targetHeight + texelHeight - 1) / texelHeight;

        int previousTexture = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
        int previousUnpack = GL11C.glGetInteger(GL21C.GL_PIXEL_UNPACK_BUFFER_BINDING);
        int rowLength = GL11C.glGetInteger(GL11C.GL_UNPACK_ROW_LENGTH);
        int skipRows = GL11C.glGetInteger(GL11C.GL_UNPACK_SKIP_ROWS);
        int skipPixels = GL11C.glGetInteger(GL11C.GL_UNPACK_SKIP_PIXELS);
        int alignment = GL11C.glGetInteger(GL11C.GL_UNPACK_ALIGNMENT);
        GL15C.glBindBuffer(GL21C.GL_PIXEL_UNPACK_BUFFER, 0);
        GL11C.glPixelStorei(GL11C.GL_UNPACK_ROW_LENGTH, 0);
        GL11C.glPixelStorei(GL11C.GL_UNPACK_SKIP_ROWS, 0);
        GL11C.glPixelStorei(GL11C.GL_UNPACK_SKIP_PIXELS, 0);
        GL11C.glPixelStorei(GL11C.GL_UNPACK_ALIGNMENT, 1);

        texture = GL11C.glGenTextures();
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, texture);
        GL42C.glTexStorage2D(GL11C.GL_TEXTURE_2D, 1, GL30C.GL_R8UI, columns, rows);

        ByteBuffer rates = MemoryUtil.memAlloc(columns * rows);
        try {
            for (int y = 0; y < rows; y++) {
                float dy = (y + 0.5F) * texelHeight / targetHeight * 2 - 1;
                for (int x = 0; x < columns; x++) {
                    float dx = (x + 0.5F) * texelWidth / targetWidth * 2 - 1;
                    rates.put((byte) (dx * dx + dy * dy > FULL_RATE_RADIUS * FULL_RATE_RADIUS ? 1 : 0));
                }
            }
            GL11C.glTexSubImage2D(GL11C.GL_TEXTURE_2D, 0, 0, 0, columns, rows, GL30C.GL_RED_INTEGER, GL11C.GL_UNSIGNED_BYTE, rates.flip());
        } finally {
            MemoryUtil.memFree(rates);
            GL11C.glPixelStorei(GL11C.GL_UNPACK_ROW_LENGTH, rowLength);
            GL11C.glPixelStorei(GL11C.GL_UNPACK_SKIP_ROWS, skipRows);
            GL11C.glPixelStorei(GL11C.GL_UNPACK_SKIP_PIXELS, skipPixels);
            GL11C.glPixelStorei(GL11C.GL_UNPACK_ALIGNMENT, alignment);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, previousTexture);
            GL15C.glBindBuffer(GL21C.GL_PIXEL_UNPACK_BUFFER, previousUnpack);
        }

        width = targetWidth;
        height = targetHeight;
    }
}
