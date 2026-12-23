package org.embeddedt.embeddium.extras.bakedbe.renderer.blockentity.sign.ext;

import net.minecraft.util.FormattedCharSequence;

// Owned by one side of one sign. A new renderer (resource reload) has a new token.
// Neither the font nor the renderer is kept alive by a sign.
public final class SignWidths {
    private final FormattedCharSequence[] lines = new FormattedCharSequence[4];
    private final int[] widths = new int[4];
    private Object owner;
    private int next;

    public int find(Object token, FormattedCharSequence line) {
        if (owner != token) return -1;
        for (int i = 0; i < lines.length; i++) {
            if (lines[i] == line) return widths[i];
        }
        return -1;
    }

    public void remember(Object token, FormattedCharSequence line, int width) {
        if (owner != token) {
            java.util.Arrays.fill(lines, null);
            next = 0;
            owner = token;
        }
        lines[next] = line;
        widths[next] = width;
        next = (next + 1) & 3;
    }
}
