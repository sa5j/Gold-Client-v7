package com.gold.client.modules;

import com.gold.client.GoldClientAddon;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.ChunkDataEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.render.RenderUtils;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Amethyst ESP: highlights every FULLY GROWN amethyst cluster (the big crystal, not the small/medium/large buds)
 * and boxes the whole geode around them. Harvested geodes (only buds or nothing left) are not shown.
 */
public class AmethystEsp extends Module {
    public enum Mode { Geodes, Clusters, Both }

    private static final class Geode {
        int count;
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;

        double centerX() { return (minX + maxX + 1) / 2.0; }
        double centerY() { return (minY + maxY + 1) / 2.0; }
        double centerZ() { return (minZ + maxZ + 1) / 2.0; }
    }

    private record Pending(ChunkAccess chunk, ResourceKey<Level> dim) {}

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgRender = settings.createGroup("Render");

    private final Setting<Mode> mode = sgGeneral.add(new EnumSetting.Builder<Mode>().name("mode")
        .description("Geodes = one box around each geode, Clusters = a box on every grown cluster, Both = both.")
        .defaultValue(Mode.Both).build());
    private final Setting<Integer> minClusters = sgGeneral.add(new IntSetting.Builder().name("min-clusters")
        .description("A geode only shows when it has at least this many fully grown clusters (hides stray ones).")
        .defaultValue(3).min(1).sliderRange(1, 30).build());
    private final Setting<Integer> geodeGap = sgGeneral.add(new IntSetting.Builder().name("geode-gap")
        .description("Clusters closer than this many blocks to each other count as the same geode.")
        .defaultValue(6).min(2).sliderRange(2, 12).build());
    private final Setting<Integer> chunksPerTick = sgGeneral.add(new IntSetting.Builder().name("chunks-per-tick")
        .description("How many chunks to scan each tick.").defaultValue(4).min(1).sliderRange(1, 16).build());
    private final Setting<Integer> rescanSeconds = sgGeneral.add(new IntSetting.Builder().name("rescan-seconds")
        .description("Rescan loaded chunks every N seconds, so harvested clusters disappear (0 = off).")
        .defaultValue(5).min(0).sliderRange(0, 60).build());
    private final Setting<Boolean> chat = sgGeneral.add(new BoolSetting.Builder().name("chat-alert")
        .description("Tell you in chat when a new geode is found.").defaultValue(true).build());

    private final Setting<Integer> renderRange = sgRender.add(new IntSetting.Builder().name("render-range")
        .description("Only draw things this many chunks away (0 = unlimited).").defaultValue(16).min(0).sliderRange(0, 64).build());
    private final Setting<ShapeMode> shapeMode = sgRender.add(new EnumSetting.Builder<ShapeMode>().name("shape-mode")
        .defaultValue(ShapeMode.Both).build());
    private final Setting<SettingColor> geodeColor = sgRender.add(new ColorSetting.Builder().name("geode-color")
        .defaultValue(new SettingColor(170, 80, 255, 255)).build());
    private final Setting<SettingColor> clusterColor = sgRender.add(new ColorSetting.Builder().name("cluster-color")
        .defaultValue(new SettingColor(235, 160, 255, 255)).build());
    private final Setting<Integer> fillOpacity = sgRender.add(new IntSetting.Builder().name("fill-opacity")
        .defaultValue(35).range(0, 255).sliderRange(0, 255).build());
    private final Setting<Boolean> tracers = sgRender.add(new BoolSetting.Builder().name("tracers")
        .description("Line from your crosshair to each geode.").defaultValue(false).build());

    private final Queue<Pending> queue = new ConcurrentLinkedQueue<>();
    // dimension -> chunk key -> packed block positions of grown clusters
    private final Map<ResourceKey<Level>, Map<Long, long[]>> found = new HashMap<>();
    private final Map<ResourceKey<Level>, List<Geode>> geodes = new HashMap<>();
    private final Set<Long> alerted = new HashSet<>();
    private boolean dirty;
    private int tickCounter, ticksSinceRebuild;

    public AmethystEsp() {
        super(GoldClientAddon.CATEGORY, "amethyst-esp", "Highlights fully grown amethyst clusters and the geodes they sit in.");
    }

    @Override
    public void onActivate() {
        found.clear();
        geodes.clear();
        alerted.clear();
        queue.clear();
        tickCounter = 0;
        enqueueLoaded();
    }

    @Override
    public void onDeactivate() {
        queue.clear();
    }

    private void enqueueLoaded() {
        if (mc.level == null) return;
        ResourceKey<Level> dim = mc.level.dimension();
        for (ChunkAccess chunk : Utils.chunks()) queue.add(new Pending(chunk, dim));
    }

    @EventHandler
    private void onChunkData(ChunkDataEvent event) {
        if (mc.level == null) return;
        queue.add(new Pending(event.chunk(), mc.level.dimension()));
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.level == null || mc.player == null) return;
        ResourceKey<Level> current = mc.level.dimension();
        tickCounter++;

        int every = rescanSeconds.get() * 20;
        if (every > 0 && tickCounter % every == 0 && queue.isEmpty()) enqueueLoaded();

        for (int i = 0; i < chunksPerTick.get(); i++) {
            Pending pending = queue.poll();
            if (pending == null) break;
            if (pending.dim() != current) continue;
            scan(pending.chunk(), pending.dim());
        }

        if (dirty && ++ticksSinceRebuild >= 10) {
            ticksSinceRebuild = 0;
            dirty = false;
            rebuild(current);
        }
    }

    // ---------------------------------------------------------------- scanning

    private void scan(ChunkAccess chunk, ResourceKey<Level> dim) {
        var pos = chunk.getPos();
        int cx = pos.x();
        int cz = pos.z();
        long key = ((long) cx & 0xFFFFFFFFL) | ((long) cz << 32);
        Map<Long, long[]> map = found.computeIfAbsent(dim, d -> new HashMap<>());

        long[] buf = new long[32];
        int n = 0;

        LevelChunkSection[] sections = chunk.getSections();
        int firstSectionY = -chunk.getSectionIndex(0);
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection section = sections[i];
            if (section == null || section.hasOnlyAir()) continue;
            if (!section.maybeHas(state -> state.getBlock() == Blocks.AMETHYST_CLUSTER)) continue;
            int baseY = (firstSectionY + i) << 4;

            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        if (section.getBlockState(x, y, z).getBlock() != Blocks.AMETHYST_CLUSTER) continue;
                        if (n == buf.length) buf = Arrays.copyOf(buf, n * 2);
                        buf[n++] = BlockPos.asLong((cx << 4) + x, baseY + y, (cz << 4) + z);
                    }
                }
            }
        }

        if (n == 0) {
            if (map.remove(key) != null) dirty = true;
        } else {
            map.put(key, Arrays.copyOf(buf, n));
            dirty = true;
        }
    }

    // ---------------------------------------------------------------- grouping clusters into geodes

    private static long cellKey(int x, int y, int z) {
        return ((long) x & 0x1FFFFFL) | (((long) y & 0x1FFFFFL) << 21) | (((long) z & 0x1FFFFFL) << 42);
    }

    private static int find(int[] parent, int i) {
        while (parent[i] != i) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }

    private void rebuild(ResourceKey<Level> dim) {
        Map<Long, long[]> map = found.get(dim);
        List<Geode> out = new ArrayList<>();
        if (map == null || map.isEmpty()) {
            geodes.put(dim, out);
            return;
        }

        int total = 0;
        for (long[] a : map.values()) total += a.length;
        int[] xs = new int[total], ys = new int[total], zs = new int[total];
        int k = 0;
        for (long[] a : map.values()) {
            for (long p : a) {
                xs[k] = BlockPos.getX(p);
                ys[k] = BlockPos.getY(p);
                zs[k] = BlockPos.getZ(p);
                k++;
            }
        }

        int gap = geodeGap.get();
        long gapSq = (long) gap * gap;
        Map<Long, List<Integer>> grid = new HashMap<>();
        for (int i = 0; i < total; i++) {
            grid.computeIfAbsent(cellKey(Math.floorDiv(xs[i], gap), Math.floorDiv(ys[i], gap), Math.floorDiv(zs[i], gap)),
                c -> new ArrayList<>()).add(i);
        }

        int[] parent = new int[total];
        for (int i = 0; i < total; i++) parent[i] = i;

        for (int i = 0; i < total; i++) {
            int gx = Math.floorDiv(xs[i], gap), gy = Math.floorDiv(ys[i], gap), gz = Math.floorDiv(zs[i], gap);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        List<Integer> cell = grid.get(cellKey(gx + dx, gy + dy, gz + dz));
                        if (cell == null) continue;
                        for (int j : cell) {
                            if (j <= i) continue;
                            long ddx = xs[i] - xs[j], ddy = ys[i] - ys[j], ddz = zs[i] - zs[j];
                            if (ddx * ddx + ddy * ddy + ddz * ddz > gapSq) continue;
                            int ra = find(parent, i), rb = find(parent, j);
                            if (ra != rb) parent[ra] = rb;
                        }
                    }
                }
            }
        }

        Map<Integer, Geode> byRoot = new HashMap<>();
        for (int i = 0; i < total; i++) {
            Geode g = byRoot.computeIfAbsent(find(parent, i), r -> new Geode());
            g.count++;
            g.minX = Math.min(g.minX, xs[i]); g.maxX = Math.max(g.maxX, xs[i]);
            g.minY = Math.min(g.minY, ys[i]); g.maxY = Math.max(g.maxY, ys[i]);
            g.minZ = Math.min(g.minZ, zs[i]); g.maxZ = Math.max(g.maxZ, zs[i]);
        }

        for (Geode g : byRoot.values()) if (g.count >= minClusters.get()) out.add(g);
        out.sort((a, b) -> Integer.compare(b.count, a.count));
        geodes.put(dim, out);

        for (Geode g : out) {
            long ck = ((long) ((int) g.centerX() >> 4) & 0xFFFFFFFFL) | ((long) ((int) g.centerZ() >> 4) << 32);
            if (!alerted.add(ck) || !chat.get()) continue;
            info("Amethyst geode at (highlight)%d, %d(default) - %d grown clusters, y %d to %d",
                (int) g.centerX(), (int) g.centerZ(), g.count, g.minY, g.maxY);
        }
    }

    // ---------------------------------------------------------------- rendering

    @EventHandler
    private void onRender3D(Render3DEvent event) {
        if (mc.level == null || mc.player == null) return;
        ResourceKey<Level> dim = mc.level.dimension();
        Mode m = mode.get();
        int pcx = ((int) Math.floor(mc.player.getX())) >> 4;
        int pcz = ((int) Math.floor(mc.player.getZ())) >> 4;
        int range = renderRange.get();

        if (m != Mode.Clusters) {
            List<Geode> list = geodes.get(dim);
            if (list != null) {
                SettingColor line = geodeColor.get();
                SettingColor side = new SettingColor(line.r, line.g, line.b, fillOpacity.get());
                for (Geode g : list) {
                    if (range > 0 && (Math.abs(((int) g.centerX() >> 4) - pcx) > range
                        || Math.abs(((int) g.centerZ() >> 4) - pcz) > range)) continue;
                    event.renderer.box(g.minX - 1, g.minY - 1, g.minZ - 1, g.maxX + 2, g.maxY + 2, g.maxZ + 2,
                        side, line, shapeMode.get(), 0);
                    if (tracers.get() && RenderUtils.center != null) {
                        event.renderer.line(RenderUtils.center.x, RenderUtils.center.y, RenderUtils.center.z,
                            g.centerX(), g.centerY(), g.centerZ(), line);
                    }
                }
            }
        }

        if (m != Mode.Geodes) {
            Map<Long, long[]> map = found.get(dim);
            if (map != null) {
                SettingColor line = clusterColor.get();
                SettingColor side = new SettingColor(line.r, line.g, line.b, fillOpacity.get());
                for (Map.Entry<Long, long[]> e : map.entrySet()) {
                    int cx = (int) (long) e.getKey();
                    int cz = (int) (e.getKey() >> 32);
                    if (range > 0 && (Math.abs(cx - pcx) > range || Math.abs(cz - pcz) > range)) continue;
                    for (long p : e.getValue()) {
                        // Skip clusters that were harvested since the last scan.
                        if (mc.level.getBlockState(BlockPos.of(p)).getBlock() != Blocks.AMETHYST_CLUSTER) continue;
                        int x = BlockPos.getX(p), y = BlockPos.getY(p), z = BlockPos.getZ(p);
                        event.renderer.box(x, y, z, x + 1, y + 1, z + 1, side, line, shapeMode.get(), 0);
                    }
                }
            }
        }
    }

    @Override
    public String getInfoString() {
        if (mc.level == null) return null;
        List<Geode> list = geodes.get(mc.level.dimension());
        return list == null ? "0" : Integer.toString(list.size());
    }
}
