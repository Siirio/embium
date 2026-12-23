package me.jellysquid.mods.sodium.client.render.chunk.compile;

import java.util.Arrays;
import net.minecraft.client.renderer.chunk.VisibilitySet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** Worker-local flood fill. Only components reaching the section boundary connect faces. */
public final class SectionVisibility {
    private static final Direction[] SIDES = Direction.values();
    private static final int ALL = 63;
    private static final byte[] FACES = new byte[4096];
    private static final int[] BORDER = new int[4096 - 14 * 14 * 14];

    static {
        int count = 0;
        for (int i = 0; i < 4096; i++) {
            int mask = edge(i & 15, Direction.WEST, Direction.EAST)
                    | edge(i >> 4 & 15, Direction.NORTH, Direction.SOUTH)
                    | edge(i >> 8, Direction.DOWN, Direction.UP);
            FACES[i] = (byte) mask;
            if (mask != 0) BORDER[count++] = i;
        }
    }

    private static int edge(int coord, Direction low, Direction high) {
        return coord == 0 ? 1 << low.ordinal() : coord == 15 ? 1 << high.ordinal() : 0;
    }

    private final boolean[] closed = new boolean[4096];
    private final int[] queue = new int[4096];
    private int opaque;
    private int tail;

    public void reset() {
        Arrays.fill(closed, false);
        opaque = 0;
    }

    // The mesher visits each cell exactly once.
    public void setOpaque(BlockPos pos) {
        closed[(pos.getX() & 15) | (pos.getZ() & 15) << 4 | (pos.getY() & 15) << 8] = true;
        opaque++;
    }

    public VisibilitySet resolve() {
        VisibilitySet result = new VisibilitySet();
        if (opaque < 256) {
            result.setAll(true);
            return result;
        }
        if (opaque == 4096) return result;
        for (int start : BORDER) {
            if (closed[start]) continue;
            int mask = flood(start);
            if (mask == ALL) {
                result.setAll(true);
                return result;
            }
            for (int a = mask; a != 0; a &= a - 1) {
                for (int b = a; b != 0; b &= b - 1) {
                    result.set(SIDES[Integer.numberOfTrailingZeros(a)], SIDES[Integer.numberOfTrailingZeros(b)], true);
                }
            }
        }
        return result;
    }

    private int flood(int start) {
        tail = 0;
        push(start);
        int mask = 0;
        for (int head = 0; head < tail; head++) {
            int i = queue[head];
            mask |= FACES[i];
            if (mask == ALL) break;
            if ((i & 15) != 0) push(i - 1);
            if ((i & 15) != 15) push(i + 1);
            if ((i & 240) != 0) push(i - 16);
            if ((i & 240) != 240) push(i + 16);
            if (i >= 256) push(i - 256);
            if (i < 3840) push(i + 256);
        }
        return mask;
    }

    private void push(int i) {
        if (!closed[i]) {
            closed[i] = true;
            queue[tail++] = i;
        }
    }
}
