package org.embeddedt.embeddium.config;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

public final class ShaderDefaults {
    private ShaderDefaults() {}

    // EmberLens saves its own default (32) during initialization if this file is absent.
    public static void initialize(Path configDir) throws IOException {
        try {
            Files.writeString(configDir.resolve("oculus.properties"), "maxShadowRenderDistance=0\n",
                    StandardOpenOption.CREATE_NEW);
        } catch (FileAlreadyExistsException ignored) {
            // Preserve the shader pack and all settings selected by the player.
        }
    }
}
