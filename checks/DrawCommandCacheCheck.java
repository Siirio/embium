import me.jellysquid.mods.sodium.client.SodiumClientMod;
import me.jellysquid.mods.sodium.client.gl.arena.GlBufferArena;
import me.jellysquid.mods.sodium.client.gl.arena.staging.StagingBuffer;
import me.jellysquid.mods.sodium.client.gl.buffer.GlMutableBuffer;
import me.jellysquid.mods.sodium.client.gl.device.CommandList;
import me.jellysquid.mods.sodium.client.gl.device.MultiDrawBatch;
import me.jellysquid.mods.sodium.client.gl.util.VertexRange;
import me.jellysquid.mods.sodium.client.render.chunk.DefaultChunkRenderer;
import me.jellysquid.mods.sodium.client.render.chunk.RenderSection;
import me.jellysquid.mods.sodium.client.render.chunk.compile.ChunkBuildOutput;
import me.jellysquid.mods.sodium.client.render.chunk.data.BuiltSectionMeshParts;
import me.jellysquid.mods.sodium.client.render.chunk.data.DrawCommandCache;
import me.jellysquid.mods.sodium.client.render.chunk.data.SectionRenderDataStorage;
import me.jellysquid.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import me.jellysquid.mods.sodium.client.render.chunk.region.RenderRegion;
import me.jellysquid.mods.sodium.client.render.chunk.region.RenderRegionManager;
import me.jellysquid.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import me.jellysquid.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import me.jellysquid.mods.sodium.client.render.chunk.vertex.format.ChunkMeshFormats;
import me.jellysquid.mods.sodium.client.render.viewport.CameraTransform;
import me.jellysquid.mods.sodium.client.util.NativeBuffer;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.Pointer;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Reused draw command lists ({@link DrawCommandCache}) against lists built from scratch. Meshes go through the real
 * {@link RenderRegionManager} upload into real buffer arenas (only the GL calls are stubbed), so arenas grow, move their
 * segments and are dropped as in the game.
 *
 * Needs the compile class path of the main source set plus build/classes/java/main:
 *   java -cp <classpath> checks/DrawCommandCacheCheck.java          equality check
 *   java -cp <classpath> checks/DrawCommandCacheCheck.java bench    timing
 */
public class DrawCommandCacheCheck {

    private static final int[][] BANDS = { { 0, Integer.MAX_VALUE }, { 0, 2 }, { 2, 4 }, { 4, 8 }, { 8, Integer.MAX_VALUE } };
    private static final TerrainRenderPass[] PASSES = DefaultTerrainRenderPassesHolder.passes();

    private static final MethodHandle PREPARE;
    private static final MethodHandle FILL;

    static {
        try {
            var lookup = MethodHandles.privateLookupIn(DefaultChunkRenderer.class, MethodHandles.lookup());
            PREPARE = lookup.findStatic(DefaultChunkRenderer.class, "prepareCommands", MethodType.methodType(
                    DrawCommandCache.Commands.class, MultiDrawBatch.class, RenderRegion.class, SectionRenderDataStorage.class,
                    ChunkRenderList.class, CameraTransform.class, TerrainRenderPass.class, boolean.class, boolean.class));
            FILL = lookup.findStatic(DefaultChunkRenderer.class, "fillCommandBuffer", MethodType.methodType(
                    void.class, MultiDrawBatch.class, RenderRegion.class, SectionRenderDataStorage.class,
                    ChunkRenderList.class, CameraTransform.class, TerrainRenderPass.class, boolean.class));
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    /** the passes need the game's registries */
    private static final class DefaultTerrainRenderPassesHolder {
        static TerrainRenderPass[] passes() {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();

            return new TerrainRenderPass[] { DefaultTerrainRenderPasses.SOLID, DefaultTerrainRenderPasses.CUTOUT,
                    DefaultTerrainRenderPasses.TRANSLUCENT };
        }
    }

    public static void main(String[] args) throws Throwable {
        GlBufferArena.poolBuffers = false;

        if (args.length > 0 && args[0].equals("bench")) {
            bench();
        } else {
            checkFaceKey();
            checkReuse();
        }
    }

    // ---------------------------------------------------------------- world

    private static final class World {
        final Random random;
        final CommandList commands = commandList();
        final StagingBuffer staging = stub(StagingBuffer.class);
        final RenderRegionManager manager;
        final int regionX, regionY, regionZ;

        RenderRegion region;
        final RenderSection[] sections = new RenderSection[RenderRegion.REGION_SIZE];

        World(Random random) throws Exception {
            this.random = random;
            this.manager = (RenderRegionManager) unsafe().allocateInstance(RenderRegionManager.class);
            field(RenderRegionManager.class, "vertexType").set(this.manager, ChunkMeshFormats.COMPACT);
            this.regionX = random.nextInt(9) - 4;
            this.regionY = random.nextInt(5) - 2;
            this.regionZ = random.nextInt(9) - 4;
            this.createRegion();
        }

        void createRegion() {
            this.region = new RenderRegion(this.regionX, this.regionY, this.regionZ, this.staging);
            Arrays.fill(this.sections, null);
        }

        RenderSection section(int index) {
            if (this.sections[index] == null) {
                // the inverse of LocalSectionIndex, taken from the section itself
                for (int x = 0; x < 8; x++) {
                    for (int y = 0; y < 4; y++) {
                        for (int z = 0; z < 8; z++) {
                            var section = new RenderSection(this.region, this.region.getChunkX() + x,
                                    this.region.getChunkY() + y, this.region.getChunkZ() + z);

                            if (section.getSectionIndex() == index) {
                                this.region.addSection(section);
                                return this.sections[index] = section;
                            }
                        }
                    }
                }
                throw new AssertionError("no section " + index);
            }

            return this.sections[index];
        }

        /** a finished rebuild of several sections: new meshes, or no mesh for a pass */
        void remesh(int count, int maxQuads) {
            var results = new ArrayList<ChunkBuildOutput>();
            var taken = new boolean[RenderRegion.REGION_SIZE];

            for (int i = 0; i < count; i++) {
                int index = this.random.nextInt(RenderRegion.REGION_SIZE);

                if (taken[index]) {
                    continue;
                }
                taken[index] = true;

                var meshes = new HashMap<TerrainRenderPass, BuiltSectionMeshParts>();

                for (var pass : PASSES) {
                    if (this.random.nextInt(4) != 0) {
                        meshes.put(pass, this.mesh(pass, maxQuads));
                    }
                }

                results.add(new ChunkBuildOutput(this.section(index), null, meshes, 0));
            }

            this.upload(results);
        }

        BuiltSectionMeshParts mesh(TerrainRenderPass pass, int maxQuads) {
            var order = new ArrayList<Integer>(List.of(0, 1, 2, 3, 4, 5, 6));
            Collections.shuffle(order, this.random);

            var ranges = new VertexRange[7];
            int vertices = 0;

            for (int facing : order) {
                if (this.random.nextInt(3) != 0) {
                    int count = 4 * (1 + this.random.nextInt(maxQuads));
                    ranges[facing] = new VertexRange(vertices, count);
                    vertices += count;
                }
            }

            if (vertices == 0) {
                ranges[6] = new VertexRange(0, 4);
                vertices = 4;
            }

            var data = new NativeBuffer(vertices * ChunkMeshFormats.COMPACT.getVertexFormat().getStride());
            var indices = pass == DefaultTerrainRenderPasses.TRANSLUCENT ? new NativeBuffer(vertices / 4 * 6 * 4) : null;

            return new BuiltSectionMeshParts(data, indices, null, ranges);
        }

        /** a finished translucency sort: new index data only */
        boolean resort() {
            var storage = this.region.getStorage(DefaultTerrainRenderPasses.TRANSLUCENT);

            if (storage == null) {
                return false;
            }

            var results = new ArrayList<ChunkBuildOutput>();

            for (int index = 0; index < RenderRegion.REGION_SIZE; index++) {
                int elements = 0;

                for (int facing = 0; facing < 7; facing++) {
                    elements += me.jellysquid.mods.sodium.client.render.chunk.data.SectionRenderDataUnsafe
                            .getElementCount(storage.getDataPointer(index), facing);
                }

                if (elements > 0 && this.random.nextInt(3) == 0) {
                    var mesh = new BuiltSectionMeshParts(null, new NativeBuffer(elements * 4), null, null);
                    var result = new ChunkBuildOutput(this.section(index), null,
                            Map.of(DefaultTerrainRenderPasses.TRANSLUCENT, mesh), 0);
                    result.setIndexOnlyUpload(true);
                    results.add(result);
                }
            }

            this.upload(results);
            return !results.isEmpty();
        }

        private void upload(List<ChunkBuildOutput> results) {
            this.manager.uploadMeshes(this.commands, results);
            results.forEach(ChunkBuildOutput::delete);
        }

        void removeSection() {
            var present = new ArrayList<Integer>();

            for (int i = 0; i < RenderRegion.REGION_SIZE; i++) {
                if (this.sections[i] != null) {
                    present.add(i);
                }
            }

            if (!present.isEmpty()) {
                int index = present.get(this.random.nextInt(present.size()));
                this.region.removeSection(this.sections[index]);
                this.sections[index] = null;
            }
        }

        /** what a traversal leaves in the region's render list: some sections, in some order */
        void see(int[] indices) throws Exception {
            var list = this.region.getRenderList();
            list.reset(1);

            for (int index : indices) {
                var section = this.section(index);
                FLAGS.setInt(section, 1);
                list.add(section);
            }
        }

        int[] someSections(int chance) {
            var indices = new ArrayList<Integer>();

            for (int i = 0; i < RenderRegion.REGION_SIZE; i++) {
                if (this.random.nextInt(100) < chance) {
                    indices.add(i);
                }
            }

            if (this.random.nextBoolean()) {
                Collections.shuffle(indices, this.random);
            }

            return indices.stream().mapToInt(Integer::intValue).toArray();
        }
    }

    // ---------------------------------------------------------------- equality

    private static void checkFaceKey() throws Throwable {
        var lookup = MethodHandles.privateLookupIn(DefaultChunkRenderer.class, MethodHandles.lookup());
        var key = lookup.findStatic(DefaultChunkRenderer.class, "getRegionFaceKey",
                MethodType.methodType(long.class, CameraTransform.class, RenderRegion.class));
        long positions = 0;

        for (int axis = 0; axis < 3; axis++) {
            for (int regionPosition = -2; regionPosition <= 1; regionPosition++) {
                var region = new RenderRegion(axis == 0 ? regionPosition : 0, axis == 1 ? regionPosition : 0,
                        axis == 2 ? regionPosition : 0, null);
                var masks = new HashMap<Long, List<Integer>>();
                var keys = new HashMap<List<Integer>, Long>();

                for (int offset = -100; offset <= 250; offset++, positions++) {
                    int x = region.getOriginX() + (axis == 0 ? offset : 5);
                    int y = region.getOriginY() + (axis == 1 ? offset : 5);
                    int z = region.getOriginZ() + (axis == 2 ? offset : 5);

                    var mask = new ArrayList<Integer>();

                    for (int i = 0; i < 8 * 4 * 8; i++) {
                        mask.add(DefaultChunkRenderer.getVisibleFaces(x, y, z, region.getChunkX() + (i & 7),
                                region.getChunkY() + (i >> 3 & 3), region.getChunkZ() + (i >> 5)));
                    }

                    long faces = (long) key.invokeExact(new CameraTransform(x, y, z), region);
                    var sameKey = masks.put(faces, mask);
                    var sameMask = keys.put(mask, faces);

                    check(sameKey == null || sameKey.equals(mask), "one face key, two face masks: axis " + axis + " offset " + offset);
                    check(sameMask == null || sameMask == faces, "one face mask, two face keys: axis " + axis + " offset " + offset);
                }
            }
        }

        System.out.println("OK: face key names the face masks of all sections exactly, " + positions + " camera positions");
    }

    private static final String[] CHANGES = { "nothing", "camera step", "camera jump", "remesh", "arena growth", "resort",
            "section removed", "visible sections", "face culling option", "sorting option", "region freed", "arenas freed" };

    private static void checkReuse() throws Throwable {
        long compared = 0, reused = 0;
        var changes = new int[CHANGES.length];
        int moves = 0, resorts = 0;

        for (int seed = 0; seed < 40; seed++) {
            var random = new Random(seed);
            var world = new World(random);
            var scratch = new MultiDrawBatch(7 * RenderRegion.REGION_SIZE + 1);
            var fresh = new MultiDrawBatch(7 * RenderRegion.REGION_SIZE + 1);
            boolean faceCulling = true;
            boolean sorting = true;
            double x = world.region.getOriginX() + 40, y = world.region.getOriginY() + 20, z = world.region.getOriginZ() + 40;

            world.remesh(120, 20);
            var cameraSees = world.someSections(60);
            var shadowSees = world.someSections(80);

            for (int step = 0; step < 250; step++) {
                int change = random.nextInt(CHANGES.length);

                // the rarer ones empty the region, so that they do not happen every few steps
                if (change >= 10 && random.nextInt(4) != 0) {
                    change = 0;
                }
                changes[change]++;

                switch (change) {
                    case 1 -> {
                        x += random.nextInt(3) - 1;
                        y += random.nextInt(3) - 1;
                        z += random.nextInt(3) - 1;
                    }
                    case 2 -> {
                        x = world.region.getOriginX() + random.nextDouble() * 400 - 140;
                        y = world.region.getOriginY() + random.nextDouble() * 250 - 90;
                        z = world.region.getOriginZ() + random.nextDouble() * 400 - 140;
                    }
                    case 3 -> world.remesh(1 + random.nextInt(8), 20);
                    case 4 -> {
                        var before = buffer(world.region);
                        world.remesh(60, 600);
                        moves += before != null && before != buffer(world.region) ? 1 : 0;
                    }
                    case 5 -> resorts += world.resort() ? 1 : 0;
                    case 6 -> world.removeSection();
                    case 7 -> {
                        cameraSees = world.someSections(random.nextInt(101));
                        shadowSees = world.someSections(random.nextInt(101));
                    }
                    case 8 -> faceCulling = !faceCulling;
                    case 9 -> sorting = !sorting;
                    case 10 -> {
                        world.region.delete(world.commands);
                        world.createRegion();
                        world.remesh(80, 20);
                    }
                    case 11 -> {
                        for (int i = 0; i < RenderRegion.REGION_SIZE; i++) {
                            if (world.sections[i] != null) {
                                world.region.removeSection(world.sections[i]);
                                world.sections[i] = null;
                            }
                        }
                        world.region.update(world.commands);
                        world.remesh(40, 20);
                    }
                    default -> {
                    }
                }

                SodiumClientMod.options().performance.useTranslucentFaceSorting = sorting;
                var camera = new CameraTransform(x, y, z);

                // one frame: the shadow pass, then the camera's pass, whole or in distance bands
                boolean banded = random.nextBoolean();

                for (var view : new int[][] { { 1, 0 }, { 0, 0 }, { 0, 1 }, { 0, 2 }, { 0, 3 }, { 0, 4 } }) {
                    boolean shadow = view[0] == 1;

                    if (!shadow && (view[1] == 0) == banded) {
                        continue;
                    }

                    world.see(shadow ? shadowSees : cameraSees);
                    range(BANDS[view[1]]);

                    for (var pass : PASSES) {
                        var storage = world.region.getStorage(pass);

                        if (storage == null) {
                            continue;
                        }

                        boolean culling = faceCulling && !shadow;
                        var list = world.region.getRenderList();

                        scratch.size = -1;
                        var commands = (DrawCommandCache.Commands) PREPARE.invokeExact(scratch, world.region, storage, list,
                                camera, pass, culling, shadow);
                        reused += scratch.size == -1 ? 1 : 0;

                        FILL.invokeExact(fresh, world.region, storage, list, camera, pass, culling);
                        same(fresh, commands, "seed " + seed + " step " + step + " (" + CHANGES[change] + ") shadow "
                                + shadow + " band " + view[1] + " pass " + Arrays.asList(PASSES).indexOf(pass));
                        compared++;
                    }
                }
            }

            world.region.delete(world.commands);
            scratch.delete();
            fresh.delete();
        }

        for (int i = 0; i < CHANGES.length; i++) {
            check(changes[i] > 20, "too few steps of " + CHANGES[i]);
        }
        check(moves > 20 && resorts > 100, "arenas moved " + moves + " times, " + resorts + " resorts");
        check(reused > compared / 4 && reused < compared, "reused " + reused + " of " + compared);

        System.out.println("OK: " + compared + " command lists equal to freshly built ones, " + reused + " of them reused; "
                + moves + " vertex arena moves, " + resorts + " resorts");
    }

    private static Object buffer(RenderRegion region) {
        return region.getResources() == null ? null : region.getResources().getVertexBuffer();
    }

    private static void same(MultiDrawBatch expected, DrawCommandCache.Commands actual, String where) {
        var batch = actual.batch();
        check(expected.size == batch.size, where + ": " + expected.size + " commands expected, " + batch.size);

        for (long i = 0; i < expected.size; i++) {
            check(MemoryUtil.memGetInt(expected.pElementCount + i * 4) == MemoryUtil.memGetInt(batch.pElementCount + i * 4),
                    where + ": element count of command " + i);
            check(MemoryUtil.memGetInt(expected.pBaseVertex + i * 4) == MemoryUtil.memGetInt(batch.pBaseVertex + i * 4),
                    where + ": base vertex of command " + i);
            check(MemoryUtil.memGetAddress(expected.pElementPointer + i * Pointer.POINTER_SIZE)
                    == MemoryUtil.memGetAddress(batch.pElementPointer + i * Pointer.POINTER_SIZE),
                    where + ": index pointer of command " + i);
        }

        check(expected.getIndexBufferSize() == actual.largestElementCount(), where + ": largest element count");
    }

    // ---------------------------------------------------------------- timing

    private static void bench() throws Throwable {
        SodiumClientMod.options().performance.useTranslucentFaceSorting = true;

        var worlds = new World[150];
        var scratch = new MultiDrawBatch(7 * RenderRegion.REGION_SIZE + 1);

        for (int i = 0; i < worlds.length; i++) {
            worlds[i] = new World(new Random(i));
            worlds[i].remesh(200, 20);
            worlds[i].see(worlds[i].someSections(50));
        }

        range(BANDS[0]);
        var camera = new CameraTransform(8, 92, 8);
        var names = new String[] { "built every frame (before)", "reused", "built and stored (every input changed)" };
        var times = new double[3][15];
        long sink = 0;

        for (int round = -60; round < times[0].length; round++) {
            for (int mode = 0; mode < 3; mode++) {
                long calls = 0;
                long start = System.nanoTime();

                for (int repeat = 0; repeat < 20; repeat++) {
                    // a camera that alternates far to the two sides changes every region's face key
                    var viewpoint = mode == 2 ? new CameraTransform(repeat % 2 == 0 ? 5000 : -5000, 92, 8) : camera;

                    for (var world : worlds) {
                        var list = world.region.getRenderList();

                        for (int p = 0; p < 2; p++) { // the two unsorted passes
                            var storage = world.region.getStorage(PASSES[p]);

                            if (mode == 0) {
                                FILL.invokeExact(scratch, world.region, storage, list, viewpoint, PASSES[p], true);
                                sink += scratch.getIndexBufferSize();
                            } else {
                                var commands = (DrawCommandCache.Commands) PREPARE.invokeExact(scratch, world.region,
                                        storage, list, viewpoint, PASSES[p], true, false);
                                sink += commands.largestElementCount();
                            }
                            calls++;
                        }
                    }
                }

                if (round >= 0) {
                    times[mode][round] = (System.nanoTime() - start) / (double) calls;
                }
            }
        }

        for (int mode = 0; mode < 3; mode++) {
            Arrays.sort(times[mode]);
            System.out.printf("%-40s %7.0f ns per region and pass [%.0f..%.0f]%n", names[mode],
                    times[mode][times[mode].length / 2], times[mode][0], times[mode][times[mode].length - 1]);
        }
        System.out.println("(" + sink + ")");
    }

    // ---------------------------------------------------------------- stubs

    private static final Field FLAGS = field(RenderSection.class, "flags");

    private static void range(int[] band) throws Exception {
        field(DefaultChunkRenderer.class, "minSectionDistance").setInt(null, band[0]);
        field(DefaultChunkRenderer.class, "maxSectionDistance").setInt(null, band[1]);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static Field field(Class<?> owner, String name) {
        try {
            var field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException(e);
        }
    }

    private static sun.misc.Unsafe unsafe() throws Exception {
        return (sun.misc.Unsafe) field(Class.forName("sun.misc.Unsafe"), "theUnsafe").get(null);
    }

    /** an interface whose methods all do nothing */
    private static <T> T stub(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, (proxy, method, args) -> null));
    }

    /** buffers that only know their size */
    private static CommandList commandList() {
        return (CommandList) Proxy.newProxyInstance(CommandList.class.getClassLoader(), new Class<?>[] { CommandList.class },
                (proxy, method, args) -> {
                    if (method.getName().equals("createMutableBuffer")) {
                        return unsafe().allocateInstance(GlMutableBuffer.class);
                    }
                    if (method.getName().equals("allocateStorage")) {
                        ((GlMutableBuffer) args[0]).setSize((long) args[1]);
                    }
                    return null;
                });
    }
}
