package org.embeddedt.embeddium.extras.leaves;

import me.jellysquid.mods.sodium.client.world.WorldSlice;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.BlockElementFace;
import net.minecraft.client.renderer.block.model.BlockFaceUV;
import net.minecraft.client.renderer.block.model.FaceBakery;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BlockModelRotation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3f;

/**
 * -Dembeddium.farLeaves=N: sections more than N chunks from the camera draw leaves as plain solid cubes, without the
 * resource pack's model and without the faces between them, so a distant forest is drawn once instead of layer behind layer. 0 (default) off.
 */
public final class FarLeaves {
    private FarLeaves() {}

    public static final int DISTANCE = Integer.getInteger("embeddium.farLeaves", 0);

    /**
     * -Dembeddium.hideBuriedLeaves=true: a leaf block with leaves or solid blocks on all six sides is not drawn. Packs
     * with bushy leaves put dozens of faces in every block, none of which can be culled face by face.
     */
    public static final boolean HIDE_BURIED = Boolean.getBoolean("embeddium.hideBuriedLeaves");

    public static boolean buried(BlockGetter view, BlockPos pos, BlockPos.MutableBlockPos neighbor) {
        for (Direction side : SIDES) {
            neighbor.setWithOffset(pos, side);
            BlockState state = view.getBlockState(neighbor);

            if (!(state.getBlock() instanceof LeavesBlock) && !state.isSolidRender(view, neighbor)) {
                return false;
            }
        }

        return true;
    }

    private static final Direction[] SIDES = Direction.values();

    /** the plain cube drawn in place of a resource pack's leaf model, one quad per direction, tinted like leaves */
    public static BakedQuad[] cube(TextureAtlasSprite sprite) {
        BakedQuad[] quads = new BakedQuad[SIDES.length];
        FaceBakery bakery = new FaceBakery();

        for (Direction side : SIDES) {
            var face = new BlockElementFace(side, 0, "", new BlockFaceUV(new float[] { 0, 0, 16, 16 }, 0));
            quads[side.ordinal()] = bakery.bakeQuad(new Vector3f(0, 0, 0), new Vector3f(16, 16, 16), face, sprite, side,
                    BlockModelRotation.X0_Y0, null, true, new ResourceLocation("embeddium", "far_leaves"));
        }

        return quads;
    }

    public static boolean applies(BlockGetter view) {
        return view instanceof WorldSlice slice && slice.farLeaves;
    }
}
