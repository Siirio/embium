package me.jellysquid.mods.sodium.client.gl.device;

import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.Pointer;
import java.nio.IntBuffer;

/**
 * Provides a fixed-size queue for building a draw-command list usable with
 * {@link org.lwjgl.opengl.GL33C#glMultiDrawElementsBaseVertex(int, IntBuffer, int, PointerBuffer, IntBuffer)}.
 */
public final class MultiDrawBatch {
    public final long pElementPointer;
    public final long pElementCount;
    public final long pBaseVertex;
    /** The section each command draws, in its region: the GL call does not read it, GPU culling does. */
    public final long pSectionIndex;
    /** The box of that section's mesh (SectionBounds), for the same reader. */
    public final long pBounds;

    private final int capacity;

    public int size;

    public MultiDrawBatch(int capacity) {
        this.pElementPointer = MemoryUtil.nmemAlignedAlloc(32, (long) capacity * Pointer.POINTER_SIZE);
        MemoryUtil.memSet(this.pElementPointer, 0x0, (long) capacity * Pointer.POINTER_SIZE);

        this.pElementCount = MemoryUtil.nmemAlignedAlloc(32, (long) capacity * Integer.BYTES);
        this.pBaseVertex = MemoryUtil.nmemAlignedAlloc(32, (long) capacity * Integer.BYTES);
        this.pSectionIndex = MemoryUtil.nmemAlignedAlloc(32, (long) capacity * Integer.BYTES);
        this.pBounds = MemoryUtil.nmemAlignedAlloc(32, (long) capacity * Integer.BYTES);

        this.capacity = capacity;
    }

    public int size() {
        return this.size;
    }

    public int capacity() {
        return this.capacity;
    }

    public void clear() {
        this.size = 0;
    }

    public void copyFrom(MultiDrawBatch source) {
        if (source.size > this.capacity) {
            throw new IllegalArgumentException("source holds " + source.size + " commands, capacity is " + this.capacity);
        }

        MemoryUtil.memCopy(source.pElementPointer, this.pElementPointer, (long) source.size * Pointer.POINTER_SIZE);
        MemoryUtil.memCopy(source.pElementCount, this.pElementCount, (long) source.size * Integer.BYTES);
        MemoryUtil.memCopy(source.pBaseVertex, this.pBaseVertex, (long) source.size * Integer.BYTES);
        MemoryUtil.memCopy(source.pSectionIndex, this.pSectionIndex, (long) source.size * Integer.BYTES);
        MemoryUtil.memCopy(source.pBounds, this.pBounds, (long) source.size * Integer.BYTES);
        this.size = source.size;
    }

    public void delete() {
        MemoryUtil.nmemAlignedFree(this.pElementPointer);
        MemoryUtil.nmemAlignedFree(this.pElementCount);
        MemoryUtil.nmemAlignedFree(this.pBaseVertex);
        MemoryUtil.nmemAlignedFree(this.pSectionIndex);
        MemoryUtil.nmemAlignedFree(this.pBounds);
    }

    public boolean isEmpty() {
        return this.size <= 0;
    }

    public int getIndexBufferSize() {
        int elements = 0;

        for (var index = 0; index < this.size; index++) {
            elements = Math.max(elements, MemoryUtil.memGetInt(this.pElementCount + ((long) index * Integer.BYTES)));
        }

        return elements;
    }
}
