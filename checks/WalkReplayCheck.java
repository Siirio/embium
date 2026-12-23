import it.unimi.dsi.fastutil.longs.Long2ReferenceOpenHashMap;
import me.jellysquid.mods.sodium.client.render.chunk.RenderSection;
import me.jellysquid.mods.sodium.client.render.chunk.occlusion.GraphDirection;
import me.jellysquid.mods.sodium.client.render.chunk.occlusion.OcclusionCuller;
import me.jellysquid.mods.sodium.client.render.chunk.occlusion.WalkReplay;
import me.jellysquid.mods.sodium.client.render.viewport.Viewport;
import me.jellysquid.mods.sodium.client.render.viewport.frustum.SimpleFrustum;
import net.minecraft.SharedConstants;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.SectionPos;
import net.minecraft.server.Bootstrap;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector3d;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * {@link WalkReplay} against {@link OcclusionCuller} on the same sections and views: the visitor must be handed the same
 * sections in the same order with the same flags, the walk must be skipped when nothing changed and run when the camera,
 * frustum, distance, culling setting or graph did. A frustum without planes is walked every time and leaves the record.
 *
 * Needs the compile class path of the main source set plus build/classes/java/main:
 *   java -cp <classpath> checks/WalkReplayCheck.java
 */
public class WalkReplayCheck {
    private static final int MIN_SECTION = -4;
    private static final int SECTIONS_Y = 24;
    private static final int RADIUS = 8;

    private static int frame;
    private static int walked;

    private record Visit(RenderSection section, boolean visible) {}

    /** A level that only knows the height of the world, which is all {@link OcclusionCuller} asks of it. */
    private static final class HeightOnlyLevel extends ClientLevel {
        private HeightOnlyLevel() {
            super(null, null, null, null, 0, 0, null, null, false, 0L);
        }

        @Override
        public int getMinSection() {
            return MIN_SECTION;
        }

        @Override
        public int getMaxSection() {
            return MIN_SECTION + SECTIONS_Y;
        }
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();

        Field theUnsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
        theUnsafe.setAccessible(true);
        ClientLevel level = (ClientLevel) ((sun.misc.Unsafe) theUnsafe.get(null)).allocateInstance(HeightOnlyLevel.class);

        Random random = new Random(1);
        Long2ReferenceOpenHashMap<RenderSection> map = new Long2ReferenceOpenHashMap<>();

        for (int x = -RADIUS; x <= RADIUS; x++) {
            for (int z = -RADIUS; z <= RADIUS; z++) {
                for (int y = MIN_SECTION; y < MIN_SECTION + SECTIONS_Y; y++) {
                    add(map, new RenderSection(null, x, y, z));
                }
            }
        }

        OcclusionCuller culler = new OcclusionCuller(map, level);
        WalkReplay replay = new WalkReplay();
        WalkReplay.Walk walk = (visitor, viewport, distance, occlusion, number) -> {
            walked++;
            culler.findVisible(visitor, viewport, distance, occlusion, number);
        };

        int views = 0;

        for (int i = 0; i < 200; i++) {
            Vector3d camera = new Vector3d(random.nextDouble() * 40 - 20, random.nextDouble() * 200 - 40,
                    random.nextDouble() * 40 - 20);
            float yaw = random.nextFloat() * 6.28f;
            boolean occlusion = random.nextBoolean();
            float distance = 16 * (2 + random.nextInt(8));

            Viewport viewport = viewport(camera, yaw);
            expect(true, compare(culler, replay, walk, map, viewport, distance, occlusion), "new view");
            expect(false, compare(culler, replay, walk, map, viewport(camera, yaw), distance, occlusion), "same view");
            expect(true, compare(culler, replay, walk, map, viewport(camera, yaw + 0.001f), distance, occlusion), "turned");
            expect(true, compare(culler, replay, walk, map, viewport(new Vector3d(camera).add(1e-9, 0, 0), yaw + 0.001f),
                    distance, occlusion), "moved");
            expect(true, compare(culler, replay, walk, map, viewport, distance + 16, occlusion), "distance");
            expect(true, compare(culler, replay, walk, map, viewport, distance + 16, !occlusion), "culling setting");

            // a shader mod's shadow frustum between two frames of the player's view
            Viewport unknown = new Viewport((minX, minY, minZ, maxX, maxY, maxZ) -> true, camera);
            expect(true, compare(culler, replay, walk, map, unknown, distance, false), "no planes");
            expect(false, compare(culler, replay, walk, map, viewport, distance + 16, !occlusion), "after no planes");

            // the graph changes: a section goes, or one comes back
            int x = random.nextInt(9) - 4, z = random.nextInt(9) - 4, y = MIN_SECTION + random.nextInt(SECTIONS_Y);
            RenderSection section = map.get(SectionPos.asLong(x, y, z));

            if (section == null) {
                add(map, new RenderSection(null, x, y, z));
            } else {
                remove(map, section);
            }

            replay.invalidate();
            expect(true, compare(culler, replay, walk, map, viewport, distance + 16, !occlusion), "graph changed");
            views += 9;
        }

        System.out.println("OK: " + views + " views handed the same visits as OcclusionCuller, walked only on a change");
    }

    private static Viewport viewport(Vector3d camera, float yaw) {
        Matrix4f matrix = new Matrix4f().perspective(1.2f, 1.7f, 0.05f, 512f).rotateX(0.3f).rotateY(yaw);

        return new Viewport(new SimpleFrustum(new FrustumIntersection(matrix), matrix), camera);
    }

    /** True when the replay ran the walk. */
    private static boolean compare(OcclusionCuller culler, WalkReplay replay, WalkReplay.Walk walk,
                                   Long2ReferenceOpenHashMap<RenderSection> map, Viewport viewport, float distance,
                                   boolean occlusion) {
        List<Visit> expected = new ArrayList<>();
        culler.findVisible((section, visible) -> expected.add(new Visit(section, visible)), viewport, distance,
                occlusion, ++frame);

        List<Visit> actual = new ArrayList<>();
        int before = walked;
        replay.findVisible(walk, (section, visible) -> actual.add(new Visit(section, visible)), viewport, distance,
                occlusion, ++frame);

        if (!expected.equals(actual)) {
            throw new AssertionError("visits differ: " + expected.size() + " walked, " + actual.size() + " handed");
        }

        for (Visit visit : actual) {
            if (visit.section().getLastVisibleFrame() != frame) {
                throw new AssertionError("frame not set on " + visit.section());
            }
        }

        return walked != before;
    }

    private static void expect(boolean walks, boolean walkedNow, String what) {
        if (walks != walkedNow) {
            throw new AssertionError(what + ": " + (walks ? "expected a walk" : "expected a replay"));
        }
    }

    private static void add(Long2ReferenceOpenHashMap<RenderSection> map, RenderSection section) {
        map.put(SectionPos.asLong(section.getChunkX(), section.getChunkY(), section.getChunkZ()), section);

        for (int d = 0; d < GraphDirection.COUNT; d++) {
            RenderSection neighbor = map.get(SectionPos.asLong(section.getChunkX() + GraphDirection.x(d),
                    section.getChunkY() + GraphDirection.y(d), section.getChunkZ() + GraphDirection.z(d)));

            if (neighbor != null) {
                section.setAdjacentNode(d, neighbor);
                neighbor.setAdjacentNode(GraphDirection.opposite(d), section);
            }
        }
    }

    private static void remove(Long2ReferenceOpenHashMap<RenderSection> map, RenderSection section) {
        map.remove(SectionPos.asLong(section.getChunkX(), section.getChunkY(), section.getChunkZ()));

        for (int d = 0; d < GraphDirection.COUNT; d++) {
            RenderSection neighbor = section.getAdjacent(d);

            if (neighbor != null) {
                neighbor.setAdjacentNode(GraphDirection.opposite(d), null);
                section.setAdjacentNode(d, null);
            }
        }
    }
}
