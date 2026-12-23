import it.unimi.dsi.fastutil.longs.Long2ReferenceOpenHashMap;
import me.jellysquid.mods.sodium.client.render.chunk.RenderSection;
import me.jellysquid.mods.sodium.client.render.chunk.occlusion.GraphDirection;
import me.jellysquid.mods.sodium.client.render.chunk.occlusion.OcclusionCuller;
import me.jellysquid.mods.sodium.client.render.chunk.occlusion.SectionGrid;
import me.jellysquid.mods.sodium.client.render.viewport.Viewport;
import me.jellysquid.mods.sodium.client.render.viewport.frustum.SimpleFrustum;
import net.minecraft.SharedConstants;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.SectionPos;
import net.minecraft.server.Bootstrap;
import org.embeddedt.embeddium.extras.EmbyConfig;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector3d;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The section walk three ways, on the same loaded sections, camera and frustum: {@link OcclusionCuller} (objects),
 * {@link SectionGrid} with its Java {@code GridWalk}, and the Rust walk of Sleepium's library over the grid's own
 * buffers. All three must visit the same sections in the same order, with the same visible flags. Between walks
 * sections are removed, given other visibility and added again, as the game does.
 *
 * The Rust walk runs when the library and its Java side are found (it is skipped, with a line saying why, otherwise):
 *   -Dsleepium.dll=<sleepium_native.dll>       default ../SleepiumContinued/native/target/release/sleepium_native.dll
 *   -Dsleepium.classes=<Sleepium's classes>    default ../SleepiumContinued/build/classes/java/main
 *
 * Needs the compile class path of the main source set plus build/classes/java/main:
 *   java -cp <classpath> checks/SectionWalkCheck.java
 */
public class SectionWalkCheck {
    private static final int MIN_SECTION = -4;
    private static final int SECTIONS_Y = 24;
    /** loaded sections reach this far from the middle column, in x and z */
    private static final int RADIUS = 10;
    private static final double[] DENSITIES = { 0.15, 0.5, 1.0 };
    /** around the origin, far out where the cells wrap, and at both ends of the world */
    private static final int[][] CENTERS = { { 0, 0 }, { 37, -4 }, { 1_000_003, -1_999_001 }, { -1_875_000, 1_875_000 } };

    private static final int STAMP_NUMBER_AT;
    private static final int RUST_STAMP = 0x4000_0000;

    static {
        try {
            STAMP_NUMBER_AT = field(Class.forName("me.jellysquid.mods.sodium.client.render.chunk.occlusion.GridWalk"),
                    "STAMP_NUMBER_AT").getInt(null);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static int frame;
    private static int rustStamp = RUST_STAMP;
    private static int walks;
    private static int rustWalks;
    private static long visited;
    private static boolean bench;
    private static long nanosCuller, nanosGrid, nanosRust, benchVisits;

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

    public static void main(String[] args) throws Throwable {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();

        bench = args.length > 0 && args[0].equals("bench");
        Method rust = loadRust();
        boolean angleCulling = EmbyConfig.occlusionAngleCullingCache;

        try {
            long seed = 1;

            for (int[] center : CENTERS) {
                for (double density : DENSITIES) {
                    // a grid too narrow for the loaded sections grows while they are added
                    for (int gridDistance : new int[] { RADIUS, 1 }) {
                        run(new Random(seed++), center[0], center[1], density, gridDistance, rust);
                    }
                }
            }
        } finally {
            EmbyConfig.occlusionAngleCullingCache = angleCulling;
        }

        if (bench) {
            System.out.printf("walk time per visited section: OcclusionCuller %.1f ns, flat Java grid %.1f ns, Rust grid %.1f ns%n",
                    nanosCuller / (double) benchVisits, nanosGrid / (double) benchVisits, nanosRust / (double) benchVisits);
        }

        System.out.println("OK: " + walks + " walks of the loaded sections, " + visited + " visits in the same order by "
                + "OcclusionCuller and the grid" + (rust == null ? "" : ", " + rustWalks + " of them also by the Rust walk"));
    }

    // ---------------------------------------------------------------- world

    private static final class World {
        final Random random;
        final Long2ReferenceOpenHashMap<RenderSection> map = new Long2ReferenceOpenHashMap<>();
        final List<RenderSection> all = new ArrayList<>();
        final SectionGrid grid;
        final OcclusionCuller culler;
        final double density;
        final int centerX, centerZ;

        World(Random random, int centerX, int centerZ, double density, int gridDistance) throws Exception {
            this.random = random;
            this.density = density;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.grid = new SectionGrid(MIN_SECTION, SECTIONS_Y, gridDistance);
            this.culler = new OcclusionCuller(this.map, (ClientLevel) unsafe().allocateInstance(HeightOnlyLevel.class));

            for (int x = centerX - RADIUS; x <= centerX + RADIUS; x++) {
                for (int z = centerZ - RADIUS; z <= centerZ + RADIUS; z++) {
                    for (int y = MIN_SECTION; y < MIN_SECTION + SECTIONS_Y; y++) {
                        // holes: unloaded sections
                        if (random.nextInt(20) == 0) {
                            continue;
                        }

                        RenderSection section = new RenderSection(null, x, y, z);

                        setVisibility(section, random, density);
                        this.map.put(SectionPos.asLong(x, y, z), section);
                        this.all.add(section);
                    }
                }
            }

            for (RenderSection section : this.all) {
                this.connect(section);
                this.grid.add(section);
            }
        }

        /** What RenderSectionManager does when a section is loaded: both ways, to the neighbors present. */
        void connect(RenderSection section) {
            for (int d = 0; d < GraphDirection.COUNT; d++) {
                RenderSection neighbor = this.at(section.getChunkX() + GraphDirection.x(d),
                        section.getChunkY() + GraphDirection.y(d), section.getChunkZ() + GraphDirection.z(d));

                if (neighbor != null) {
                    section.setAdjacentNode(d, neighbor);
                    neighbor.setAdjacentNode(GraphDirection.opposite(d), section);
                }
            }
        }

        void disconnect(RenderSection section) {
            for (int d = 0; d < GraphDirection.COUNT; d++) {
                RenderSection neighbor = section.getAdjacent(d);

                if (neighbor != null) {
                    neighbor.setAdjacentNode(GraphDirection.opposite(d), null);
                    section.setAdjacentNode(d, null);
                }
            }
        }

        RenderSection at(int x, int y, int z) {
            return this.map.get(SectionPos.asLong(x, y, z));
        }

        /** A loaded section near the middle, for the camera to be in. */
        RenderSection cameraSection() {
            while (true) {
                RenderSection section = this.at(this.centerX + this.random.nextInt(7) - 3,
                        MIN_SECTION + this.random.nextInt(SECTIONS_Y), this.centerZ + this.random.nextInt(7) - 3);

                if (section != null) {
                    return section;
                }
            }
        }
    }

    private static void run(Random random, int centerX, int centerZ, double density, int gridDistance, Method rust)
            throws Exception {
        World world = new World(random, centerX, centerZ, density, gridDistance);
        String what = "center " + centerX + "," + centerZ + ", density " + density + ", grid distance " + gridDistance;

        walk(world, what + ", all loaded", rust);

        // some sections unload
        List<RenderSection> removed = new ArrayList<>();

        for (RenderSection section : new ArrayList<>(world.all)) {
            if (random.nextInt(12) == 0) {
                world.grid.remove(section);
                world.disconnect(section);
                world.map.remove(SectionPos.asLong(section.getChunkX(), section.getChunkY(), section.getChunkZ()));
                world.all.remove(section);
                removed.add(section);
            }
        }

        walk(world, what + ", " + removed.size() + " removed", rust);

        // some sections are rebuilt: other visibility data
        for (RenderSection section : world.all) {
            if (random.nextInt(12) == 0) {
                setVisibility(section, random, density);
                world.grid.update(section);
            }
        }

        walk(world, what + ", some changed", rust);

        // and some load again
        for (RenderSection section : removed) {
            if (random.nextInt(3) != 0) {
                world.map.put(SectionPos.asLong(section.getChunkX(), section.getChunkY(), section.getChunkZ()), section);
                world.all.add(section);
                setVisibility(section, random, density);
                world.connect(section);
                world.grid.add(section);
            }
        }

        walk(world, what + ", some loaded again", rust);
    }

    /** Several cameras on the world as it stands now. */
    private static void walk(World world, String state, Method rust) throws Exception {
        Random random = world.random;

        for (int i = 0; i < 4; i++) {
            RenderSection in = world.cameraSection();
            Vector3d camera = new Vector3d(in.getOriginX() + random.nextDouble() * 16, in.getOriginY() + random.nextDouble() * 16,
                    in.getOriginZ() + random.nextDouble() * 16);
            Matrix4f matrix = new Matrix4f()
                    .perspective((float) Math.toRadians(30 + random.nextInt(130)), 0.8f + random.nextFloat(), 0.05f,
                            16.0f * (RADIUS + 2))
                    .rotateX((random.nextFloat() - 0.5f) * 2.6f)
                    .rotateY(random.nextFloat() * (float) (2 * Math.PI));
            Viewport viewport = new Viewport(new SimpleFrustum(new FrustumIntersection(matrix), matrix), camera);
            float distance = 16.0f * (3 + random.nextInt(RADIUS)) + random.nextFloat() * 16.0f;
            boolean occlusion = random.nextInt(4) != 0;

            EmbyConfig.occlusionAngleCullingCache = random.nextBoolean();

            String label = state + ", camera " + camera + ", distance " + distance + ", occlusion " + occlusion
                    + ", angle culling " + EmbyConfig.occlusionAngleCullingCache;
            List<Visit> expected = new ArrayList<>();
            List<Visit> actual = new ArrayList<>();

            world.culler.findVisible((section, visible) -> expected.add(new Visit(section, visible)), viewport, distance,
                    occlusion, ++frame);
            check(world.grid.findVisible((section, visible) -> actual.add(new Visit(section, visible)), viewport, distance,
                    occlusion, ++frame), label + ": the grid gave up on a camera inside a loaded section");
            same(label + ", grid", expected, actual);

            if (rust != null) {
                rust(world.grid, rust, actual.size(), label);
                rustWalks++;
            }

            if (bench && expected.size() > 200) {
                timeWalks(world, viewport, distance, occlusion, rust, expected.size());
            }

            walks++;
            visited += expected.size();
        }
    }

    /** The three walks on the same camera, warmed up, then timed; the results are only counted. */
    private static void timeWalks(World world, Viewport viewport, float distance, boolean occlusion, Method rust,
            int size) throws Exception {
        int[] count = new int[1];
        int repeats = 40;
        ByteBuffer frameBuffer = (ByteBuffer) field(SectionGrid.class, "frame").get(world.grid);
        ByteBuffer cells = (ByteBuffer) field(SectionGrid.class, "cells").get(world.grid);
        ByteBuffer queue = (ByteBuffer) field(SectionGrid.class, "queue").get(world.grid);
        ByteBuffer other = ByteBuffer.allocateDirect(queue.capacity()).order(ByteOrder.nativeOrder());

        for (int round = 0; round < 2; round++) {
            long t = System.nanoTime();
            for (int i = 0; i < repeats; i++) {
                world.culler.findVisible((section, visible) -> count[0]++, viewport, distance, occlusion, ++frame);
            }
            long culler = System.nanoTime() - t;

            t = System.nanoTime();
            for (int i = 0; i < repeats; i++) {
                world.grid.findVisible((section, visible) -> count[0]++, viewport, distance, occlusion, ++frame);
            }
            long grid = System.nanoTime() - t;

            long rustNanos = 0;
            if (rust != null) {
                // the walk's own state is read, so one Java walk first sets what the Rust walk expects
                world.grid.findVisible((section, visible) -> count[0]++, viewport, distance, occlusion, ++frame);
                t = System.nanoTime();
                for (int i = 0; i < repeats; i++) {
                    frameBuffer.putInt(STAMP_NUMBER_AT, ++rustStamp);
                    try {
                        count[0] += (int) rust.invoke(null, frameBuffer, cells, other);
                    } catch (InvocationTargetException e) {
                        throw new AssertionError("the Rust walk threw", e.getCause());
                    }
                }
                rustNanos = System.nanoTime() - t;
            }

            if (round == 1) {
                nanosCuller += culler;
                nanosGrid += grid;
                nanosRust += rustNanos;
                benchVisits += (long) repeats * size;
            }
        }
    }

    private static void same(String label, List<Visit> expected, List<Visit> actual) {
        for (int i = 0; i < Math.min(expected.size(), actual.size()); i++) {
            Visit e = expected.get(i);
            Visit a = actual.get(i);

            check(e.section() == a.section() && e.visible() == a.visible(), label + ": visit " + i + " is "
                    + describe(a) + ", expected " + describe(e));
        }

        check(expected.size() == actual.size(), label + ": " + actual.size() + " visits, expected " + expected.size());
    }

    private static String describe(Visit visit) {
        RenderSection s = visit.section();

        return s.getChunkX() + "," + s.getChunkY() + "," + s.getChunkZ() + (visit.visible() ? " visible" : " not visible");
    }

    // ---------------------------------------------------------------- Rust

    /**
     * Walks the grid again, in Rust, over the buffers the Java walk just used (a stamp no Java walk reaches, so every
     * cell counts as not yet seen), and compares the queue with the Java walk's, entry by entry.
     */
    private static void rust(SectionGrid grid, Method rust, int count, String label) throws Exception {
        ByteBuffer frame = (ByteBuffer) field(SectionGrid.class, "frame").get(grid);
        ByteBuffer cells = (ByteBuffer) field(SectionGrid.class, "cells").get(grid);
        ByteBuffer queue = (ByteBuffer) field(SectionGrid.class, "queue").get(grid);
        ByteBuffer other = ByteBuffer.allocateDirect(queue.capacity()).order(ByteOrder.nativeOrder());

        frame.putInt(STAMP_NUMBER_AT, ++rustStamp);

        int length;

        try {
            length = (int) rust.invoke(null, frame, cells, other);
        } catch (InvocationTargetException e) {
            throw new AssertionError(label + ": the Rust walk threw", e.getCause());
        }

        check(length == count, label + ": the Rust walk queued " + length + ", the Java walk " + count);

        for (int i = 0; i < count; i++) {
            check(other.getInt(i * Integer.BYTES) == queue.getInt(i * Integer.BYTES), label + ": Rust queue entry " + i
                    + " is 0x" + Integer.toHexString(other.getInt(i * Integer.BYTES)) + ", Java 0x"
                    + Integer.toHexString(queue.getInt(i * Integer.BYTES)));
        }
    }

    /** The walk entry of the library, or null (with the reason printed) when it cannot be loaded. */
    private static Method loadRust() {
        Path library = Path.of(System.getProperty("sleepium.dll", "../SleepiumContinued/native/target/release/sleepium_native.dll"))
                .toAbsolutePath().normalize();
        Path classes = Path.of(System.getProperty("sleepium.classes", "../SleepiumContinued/build/classes/java/main"))
                .toAbsolutePath().normalize();

        if (!Files.isRegularFile(library) || !Files.isDirectory(classes)) {
            System.out.println("Rust walk skipped: no " + (Files.isRegularFile(library) ? "class folder " + classes : "library " + library));
            return null;
        }

        try {
            // the loader stays open: the natives bind to it
            URLClassLoader loader = new URLClassLoader(new URL[] { classes.toUri().toURL() }, SectionWalkCheck.class.getClassLoader());
            Class<?> nativeLoader = Class.forName("dev.lull.nat.NativeLoader", true, loader);
            Class<?> natives = Class.forName("dev.lull.nat.Natives", true, loader);

            nativeLoader.getMethod("link", Path.class).invoke(null, library);

            Method selfTest = natives.getDeclaredMethod("selfTest", ByteBuffer.class);
            selfTest.setAccessible(true);

            ByteBuffer words = ByteBuffer.allocateDirect(256 * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN);

            for (int i = 0; i < 256; i++) {
                words.putInt(i * Integer.BYTES, i);
            }

            long expected = nativeLoader.getField("SELF_TEST_ANSWER").getLong(null);
            long answer = (long) selfTest.invoke(null, words);

            if (answer != expected) {
                System.out.println("Rust walk skipped: the library answers 0x" + Long.toHexString(answer) + " to the self-test, "
                        + "the classes expect 0x" + Long.toHexString(expected) + " (not built from the same sources)");
                return null;
            }

            Method walk = natives.getDeclaredMethod("sectionWalk", ByteBuffer.class, ByteBuffer.class, ByteBuffer.class);
            walk.setAccessible(true);

            return walk;
        } catch (ReflectiveOperationException | LinkageError | IOException e) {
            System.out.println("Rust walk skipped: " + e);
            return null;
        }
    }

    // ---------------------------------------------------------------- helpers

    /** The 64 bits of a section's visibility: which face leaves into which, each open with this chance. */
    private static void setVisibility(RenderSection section, Random random, double density) {
        long visibility = 0;

        for (int bit = 0; bit < 64; bit++) {
            if (random.nextDouble() < density) {
                visibility |= 1L << bit;
            }
        }

        try {
            field(RenderSection.class, "visibilityData").setLong(section, visibility);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);

        field.setAccessible(true);

        return field;
    }

    private static sun.misc.Unsafe unsafe() throws Exception {
        return (sun.misc.Unsafe) field(Class.forName("sun.misc.Unsafe"), "theUnsafe").get(null);
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }
}
