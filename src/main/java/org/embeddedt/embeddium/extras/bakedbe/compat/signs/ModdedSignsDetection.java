package org.embeddedt.embeddium.extras.bakedbe.compat.signs;

import java.util.Collection;
import java.util.Map;

import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.HangingSignRenderer;
import net.minecraft.client.renderer.blockentity.SignRenderer;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.resources.model.Material;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntityType;

import org.embeddedt.embeddium.extras.bakedbe.api.registry.RegistryApi;
import org.embeddedt.embeddium.extras.bakedbe.registry.Registry;
import org.embeddedt.embeddium.extras.bakedbe.resources.ResourceUtil;

public class ModdedSignsDetection {
    public static void init(Map<BlockEntityType<?>, BlockEntityRenderer<?>> renderers) {
        for(Map.Entry<BlockEntityType<?>, BlockEntityRenderer<?>> entry : renderers.entrySet()) {
            BlockEntityRenderer<?> beRenderer = entry.getValue();
            if(beRenderer.getClass() == SignRenderer.class) {
                BlockEntityType<?> beType = entry.getKey();
                if(isValid(beType, "sign")){
                    RegistryApi.registerBlockEntityType("sign", beType);
                }
            }
            else if(beRenderer.getClass() == HangingSignRenderer.class) {
                BlockEntityType<?> beType = entry.getKey();
                if(isValid(beType, "hanging_sign")){
                    RegistryApi.registerBlockEntityType("hanging_sign", beType);
                }
            }
        }
    }

    private static boolean isValid(BlockEntityType<?> beType, String group) {
        if(beType != BlockEntityType.SIGN && beType != BlockEntityType.HANGING_SIGN && !group.equals(Registry.getGroup(beType))) {
            ResourceLocation id = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(beType);
            if(id == null){
                return false;
            }

            String namespace = id.getNamespace();
            Collection<Material> sprites;
            if(group.equals("sign")){
                sprites = Sheets.SIGN_MATERIALS.values();
            }
            else if(group.equals("hanging_sign")){
                sprites = Sheets.SIGN_MATERIALS.values();
            }
            else{
                return false;
            }

            for(Material sprite : sprites){
                if(sprite.texture().getNamespace().equals(namespace) && ResourceUtil.getSprite(sprite.texture()) != ResourceUtil.getSprite(MissingTextureAtlasSprite.getLocation())){
                    return true;
                }
            }
        }
        return false;
    }
}
