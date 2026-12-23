import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.embeddedt.embeddium.config.ShaderDefaults;
import org.embeddedt.embeddium.extras.EmbyTools;

public class VideoDefaultsCheck {
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("embium-settings");
        Path file = dir.resolve("oculus.properties");
        try {
            ShaderDefaults.initialize(dir);
            if (!Files.readString(file).equals("maxShadowRenderDistance=0\n")) throw new AssertionError();
            String saved = "shaderPack=test.zip\nmaxShadowRenderDistance=16\n";
            Files.writeString(file, saved);
            ShaderDefaults.initialize(dir);
            if (!Files.readString(file).equals(saved)) throw new AssertionError();
        } finally {
            Files.deleteIfExists(file);
            Files.delete(dir);
        }
        System.out.println("New and saved shadow settings passed");
        int checks = 0;
        for (int y = -21; y <= 21; y++) {
            for (int x = -49; x <= 49; x++) {
                for (int z = -49; z <= 49; z++) {
                    boolean expected = Math.hypot(x,z) < 48 && Math.abs(y) < 20;
                    if (EmbyTools.isEntityWithinDistance(new BlockPos(x,y,z), Vec3.ZERO,20,2304) != expected)
                        throw new AssertionError(x+","+y+","+z);
                    checks++;
                }
            }
        }
        System.out.println(checks+" block entity positions passed");
    }
}
