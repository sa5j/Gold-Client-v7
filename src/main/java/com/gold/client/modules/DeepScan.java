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
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Deep Scan: finds player BASES only.
 *
 * A chunk is flagged when it has at least one strong sign (beacon, hopper, shulker, ender chest, signs...)
 * or several different weak signs (many chests, spawner, rotated deepslate, building blocks...), and it
 * does not look like a natural structure (mineshaft, stronghold, village, ancient city, fortress...).
 * Neighbouring flagged chunks are merged into one base box. It only sees what the server sends.
 */
public class DeepScan extends Module {
    public enum BoxStyle { Found, Column }

    /** One scanned chunk that was flagged as part of a base. */
    public static final class Result {
        public final int cx, cz, score, minY, maxY;
        public final int[] counts;

        Result(int cx, int cz, int score, int minY, int maxY, int[] counts) {
            this.cx = cx; this.cz = cz; this.score = score; this.minY = minY; this.maxY = maxY; this.counts = counts;
        }

        long key() { return ((long) cx & 0xFFFFFFFFL) | ((long) cz << 32); }
    }

    /** A group of neighbouring flagged chunks: one base. */
    public static final class Cluster {
        public int chunks, score, minCx = Integer.MAX_VALUE, maxCx = Integer.MIN_VALUE,
            minCz = Integer.MAX_VALUE, maxCz = Integer.MIN_VALUE, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        public final int[] counts = new int[BaseSign.values().length];
        final List<Long> keys = new ArrayList<>();

        public int centerX() { return (minCx + maxCx + 1) * 8; }
        public int centerZ() { return (minCz + maxCz + 1) * 8; }

        public String summary() {
            StringBuilder sb = new StringBuilder();
            for (BaseSign s : BaseSign.values()) {
                int n = counts[s.ordinal()];
                if (n <= 0) continue;
                if (sb.length() > 0) sb.append(", ");
                sb.append(n).append("x ").append(s.label.toLowerCase());
            }
            return sb.toString();
        }
    }

    private record Pending(ChunkAccess chunk, ResourceKey<Level> dim) {}

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgFilter = settings.createGroup("Filters");
    private final SettingGroup sgRender = settings.createGroup("Render");

    private final Setting<Integer> minWeakSigns;
    private final Setting<Boolean> naturalFilter;
    private final Setting<Integer> naturalThreshold;
    private final Setting<Integer> chunksPerTick;
    private final Setting<Integer> rescanSeconds;
    private final Setting<Boolean> overworld, nether, end, chat;

    private final Setting<Integer> minY, maxY, ignoreOrigin;

    private final Setting<Integer> mergeGap;
    private final Setting<Integer> maxShown;
    private final Setting<ShapeMode> shapeMode;
    private final Setting<BoxStyle> boxStyle;
    private final Setting<Integer> mediumScore, highScore, sideAlpha, renderRange;
    private final Setting<SettingColor> lowColor, mediumColor, highColor;
    private final Setting<Boolean> tracers;

    private final Map<BaseSign, Setting<Boolean>> signEnabled = new EnumMap<>(BaseSign.class);
    private final Map<BaseSign, Setting<Integer>> signMin = new EnumMap<>(BaseSign.class);

    private final Queue<Pending> queue = new ConcurrentLinkedQueue<>();
    private final Map<ResourceKey<Level>, Map<Long, Result>> results = new HashMap<>();
    private final Map<ResourceKey<Level>, List<Cluster>> clusters = new HashMap<>();
    private final Set<Long> alertedChunks = new HashSet<>();
    private final IdentityHashMap<Block, Integer> cache = new IdentityHashMap<>();

    private static final int ROTATED = BaseSign.ROTATED_DEEPSLATE.ordinal();

    private final boolean[] enabledMask = new boolean[BaseSign.values().length];
    private final int[] minCount = new int[BaseSign.values().length];
    private boolean useFilter;

    private int alertsThisTick, tickCounter, ticksSinceCluster;
    private boolean dirty, warnedOverflow;

    public DeepScan() {
        super(GoldClientAddon.CATEGORY, "deep-scan",
            "Finds player bases only: strong base blocks or several base signs in one chunk, with natural structures filtered out.");

        minWeakSigns = sgGeneral.add(new IntSetting.Builder().name("min-weak-signs")
            .description("A chunk without a strong sign needs this many different weak signs (chests, spawner, rotated deepslate...).")
            .defaultValue(2).min(1).sliderRange(1, 5).build());
        naturalFilter = sgGeneral.add(new BoolSetting.Builder().name("natural-structure-filter")
            .description("Ignore chunks that only have weak signs and look like a mineshaft, stronghold, village, ancient city or fortress.")
            .defaultValue(true).build());
        naturalThreshold = sgGeneral.add(new IntSetting.Builder().name("natural-threshold")
            .description("How many structure blocks (rails, cobwebs, hay, nether bricks...) make a chunk count as natural.")
            .defaultValue(4).min(1).sliderRange(1, 30).visible(naturalFilter::get).build());
        chunksPerTick = sgGeneral.add(new IntSetting.Builder().name("chunks-per-tick")
            .description("How many chunks to scan each tick. Lower if you get lag.").defaultValue(4).min(1).sliderRange(1, 16).build());
        rescanSeconds = sgGeneral.add(new IntSetting.Builder().name("rescan-seconds")
            .description("Rescan all loaded chunks every N seconds to catch changes (0 = off).")
            .defaultValue(20).min(0).sliderRange(0, 120).build());
        overworld = sgGeneral.add(new BoolSetting.Builder().name("overworld").description("Scan the Overworld.").defaultValue(true).build());
        nether = sgGeneral.add(new BoolSetting.Builder().name("nether").description("Scan the Nether.").defaultValue(true).build());
        end = sgGeneral.add(new BoolSetting.Builder().name("end").description("Scan the End (End cities cause false positives).").defaultValue(false).build());
        chat = sgGeneral.add(new BoolSetting.Builder().name("chat-alert").description("Tell you in chat when a new base is found.").defaultValue(true).build());

        minY = sgFilter.add(new IntSetting.Builder().name("min-y").description("Ignore blocks below this height.")
            .defaultValue(-64).range(-2048, 2048).sliderRange(-64, 320).build());
        maxY = sgFilter.add(new IntSetting.Builder().name("max-y").description("Ignore blocks above this height.")
            .defaultValue(320).range(-2048, 2048).sliderRange(-64, 320).build());
        ignoreOrigin = sgFilter.add(new IntSetting.Builder().name("ignore-near-origin")
            .description("Ignore chunks within this many blocks of 0,0 (busy spawn areas). 0 = off.")
            .defaultValue(0).min(0).sliderRange(0, 5000).build());

        mergeGap = sgRender.add(new IntSetting.Builder().name("merge-gap")
            .description("Flagged chunks this close to each other count as the same base.")
            .defaultValue(2).min(1).sliderRange(1, 6).build());
        maxShown = sgRender.add(new IntSetting.Builder().name("max-shown")
            .description("Only draw this many boxes (highest score first).").defaultValue(30).min(1).sliderRange(1, 200).build());
        shapeMode = sgRender.add(new EnumSetting.Builder<ShapeMode>().name("shape-mode").defaultValue(ShapeMode.Both).build());
        boxStyle = sgRender.add(new EnumSetting.Builder<BoxStyle>().name("box-style")
            .description("Found = box around the finds. Column = tall column around you.").defaultValue(BoxStyle.Found).build());
        mediumScore = sgRender.add(new IntSetting.Builder().name("medium-score").defaultValue(20).min(1).sliderRange(1, 200).build());
        highScore = sgRender.add(new IntSetting.Builder().name("high-score").defaultValue(40).min(1).sliderRange(1, 300).build());
        lowColor = sgRender.add(new ColorSetting.Builder().name("low-color").defaultValue(new SettingColor(255, 214, 64, 255)).build());
        mediumColor = sgRender.add(new ColorSetting.Builder().name("medium-color").defaultValue(new SettingColor(255, 140, 0, 255)).build());
        highColor = sgRender.add(new ColorSetting.Builder().name("high-color").defaultValue(new SettingColor(255, 40, 40, 255)).build());
        sideAlpha = sgRender.add(new IntSetting.Builder().name("fill-opacity").defaultValue(30).range(0, 255).sliderRange(0, 255).build());
        tracers = sgRender.add(new BoolSetting.Builder().name("tracers").description("Line from your crosshair to each base.").defaultValue(false).build());
        renderRange = sgRender.add(new IntSetting.Builder().name("render-range")
            .description("Only draw bases this many chunks away (0 = unlimited).").defaultValue(0).min(0).sliderRange(0, 256).build());

        for (BaseSign s : BaseSign.values()) {
            SettingGroup g = settings.createGroup(s.label + (s.strong ? " (strong)" : " (weak)"), false);
            signEnabled.put(s, g.add(new BoolSetting.Builder().name(s.id() + "-enabled").description(s.description)
                .defaultValue(true).build()));
            signMin.put(s, g.add(new IntSetting.Builder().name(s.id() + "-min-count")
                .description("Only count this sign when at least this many are in one chunk.")
                .defaultValue(s.defaultMinCount).min(1).sliderRange(1, 60).build()));
        }
    }

    // ---------------------------------------------------------------- lifecycle

    @Override
    public void onActivate() {
        results.clear();
        clusters.clear();
        alertedChunks.clear();
        queue.clear();
        warnedOverflow = false;
        tickCounter = 0;
        refreshSettings();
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

        if (!dimensionAllowed(current)) {
            queue.clear();
            return;
        }

        refreshSettings();
        alertsThisTick = 0;
        tickCounter++;

        int every = rescanSeconds.get() * 20;
        if (every > 0 && tickCounter % every == 0 && queue.isEmpty()) enqueueLoaded();

        for (int i = 0; i < chunksPerTick.get(); i++) {
            Pending pending = queue.poll();
            if (pending == null) break;
            if (pending.dim() != current) continue;
            scan(pending.chunk(), pending.dim());
        }

        // Rebuild the merged bases at most twice a second.
        if (dirty && ++ticksSinceCluster >= 10) {
            ticksSinceCluster = 0;
            dirty = false;
            rebuildClusters(current);
        }
    }

    private boolean dimensionAllowed(ResourceKey<Level> dim) {
        if (dim == Level.NETHER) return nether.get();
        if (dim == Level.END) return end.get();
        return overworld.get();
    }

    private void refreshSettings() {
        for (BaseSign s : BaseSign.values()) {
            int i = s.ordinal();
            enabledMask[i] = signEnabled.get(s).get();
            minCount[i] = signMin.get(s).get();
        }
        useFilter = naturalFilter.get();
    }

    // ---------------------------------------------------------------- scanning

    /** Sign ordinal, BaseSign.MARKER or BaseSign.NONE for this block state. */
    private int code(BlockState state) {
        Block block = state.getBlock();
        if (block == Blocks.DEEPSLATE) {
            return state.getValue(BlockStateProperties.AXIS) != Direction.Axis.Y ? ROTATED : BaseSign.NONE;
        }
        Integer c = cache.get(block);
        if (c == null) {
            c = BaseSign.classify(BuiltInRegistries.BLOCK.getKey(block).getPath());
            cache.put(block, c);
        }
        if (c == BaseSign.MARKER && !useFilter) return BaseSign.NONE;
        return c;
    }

    private void scan(ChunkAccess chunk, ResourceKey<Level> dim) {
        var pos = chunk.getPos();
        int cx = pos.x();
        int cz = pos.z();
        long key = ((long) cx & 0xFFFFFFFFL) | ((long) cz << 32);
        Map<Long, Result> map = results.computeIfAbsent(dim, d -> new HashMap<>());

        int origin = ignoreOrigin.get();
        if (origin > 0) {
            long dx = cx * 16L + 8, dz = cz * 16L + 8;
            if (dx * dx + dz * dz < (long) origin * origin) {
                if (map.remove(key) != null) dirty = true;
                return;
            }
        }

        int n = BaseSign.values().length;
        int[] counts = new int[n];
        int[] lowY = new int[n];
        int[] highY = new int[n];
        Arrays.fill(lowY, Integer.MAX_VALUE);
        Arrays.fill(highY, Integer.MIN_VALUE);
        int markers = 0;
        int yMin = minY.get(), yMax = maxY.get();

        LevelChunkSection[] sections = chunk.getSections();
        int firstSectionY = -chunk.getSectionIndex(0);
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection section = sections[i];
            if (section == null || section.hasOnlyAir()) continue;
            int baseY = (firstSectionY + i) << 4;
            if (baseY + 15 < yMin || baseY > yMax) continue;
            if (!section.maybeHas(state -> code(state) != BaseSign.NONE)) continue;

            for (int y = 0; y < 16; y++) {
                int wy = baseY + y;
                if (wy < yMin || wy > yMax) continue;
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        int c = code(section.getBlockState(x, y, z));
                        if (c == BaseSign.NONE) continue;
                        if (c == BaseSign.MARKER) { markers++; continue; }
                        if (!enabledMask[c]) continue;
                        counts[c]++;
                        if (wy < lowY[c]) lowY[c] = wy;
                        if (wy > highY[c]) highY[c] = wy;
                    }
                }
            }
        }

        int score = 0, strongHits = 0, weakHits = 0;
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        for (BaseSign s : BaseSign.values()) {
            int i = s.ordinal();
            if (!enabledMask[i] || counts[i] < minCount[i]) { counts[i] = 0; continue; }
            score += Math.min(counts[i], BaseSign.CAP) * s.weight();
            if (s.strong) strongHits++; else weakHits++;
            if (lowY[i] < lo) lo = lowY[i];
            if (highY[i] > hi) hi = highY[i];
        }

        boolean flagged = strongHits >= 1 || weakHits >= minWeakSigns.get();
        // Only weak signs and it looks like a natural structure: not a base.
        if (flagged && strongHits == 0 && useFilter && markers >= naturalThreshold.get()) flagged = false;

        if (flagged && lo != Integer.MAX_VALUE) {
            map.put(key, new Result(cx, cz, score, lo, hi, counts));
            dirty = true;
        } else if (map.remove(key) != null) {
            dirty = true;
        }
    }

    // ---------------------------------------------------------------- merging into bases

    private void rebuildClusters(ResourceKey<Level> dim) {
        Map<Long, Result> map = results.get(dim);
        List<Cluster> out = new ArrayList<>();
        if (map == null || map.isEmpty()) {
            clusters.put(dim, out);
            return;
        }

        int gap = mergeGap.get();
        Set<Long> seen = new HashSet<>();
        for (Result start : map.values()) {
            if (!seen.add(start.key())) continue;
            Cluster cl = new Cluster();
            Deque<Result> stack = new ArrayDeque<>();
            stack.push(start);
            while (!stack.isEmpty()) {
                Result r = stack.pop();
                cl.chunks++;
                cl.score += r.score;
                cl.minCx = Math.min(cl.minCx, r.cx); cl.maxCx = Math.max(cl.maxCx, r.cx);
                cl.minCz = Math.min(cl.minCz, r.cz); cl.maxCz = Math.max(cl.maxCz, r.cz);
                cl.minY = Math.min(cl.minY, r.minY); cl.maxY = Math.max(cl.maxY, r.maxY);
                for (int i = 0; i < r.counts.length; i++) cl.counts[i] += r.counts[i];
                cl.keys.add(r.key());
                for (int dx = -gap; dx <= gap; dx++) {
                    for (int dz = -gap; dz <= gap; dz++) {
                        if (dx == 0 && dz == 0) continue;
                        long k = ((long) (r.cx + dx) & 0xFFFFFFFFL) | ((long) (r.cz + dz) << 32);
                        Result nb = map.get(k);
                        if (nb != null && seen.add(k)) stack.push(nb);
                    }
                }
            }
            out.add(cl);
        }
        out.sort((a, b) -> Integer.compare(b.score, a.score));
        clusters.put(dim, out);

        // One chat alert per base: only when none of its chunks was announced before.
        for (Cluster cl : out) {
            boolean known = false;
            for (long k : cl.keys) if (alertedChunks.contains(k)) { known = true; break; }
            alertedChunks.addAll(cl.keys);
            if (known || !chat.get() || alertsThisTick >= 3) continue;
            alertsThisTick++;
            info("Base found at (highlight)%d, %d(default) - score %d (%d chunk%s): %s",
                cl.centerX(), cl.centerZ(), cl.score, cl.chunks, cl.chunks == 1 ? "" : "s", cl.summary());
        }

        if (out.size() > maxShown.get() && !warnedOverflow) {
            warnedOverflow = true;
            warning("%d bases found - only the top %d are drawn.", out.size(), maxShown.get());
        }
    }

    // ---------------------------------------------------------------- rendering

    @EventHandler
    private void onRender3D(Render3DEvent event) {
        if (mc.level == null || mc.player == null) return;
        List<Cluster> list = clusters.get(mc.level.dimension());
        if (list == null || list.isEmpty()) return;

        int pcx = ((int) Math.floor(mc.player.getX())) >> 4;
        int pcz = ((int) Math.floor(mc.player.getZ())) >> 4;
        int range = renderRange.get();
        double py = mc.player.getY();
        int shown = 0;

        for (Cluster cl : list) {
            if (shown >= maxShown.get()) break;
            if (range > 0 && (Math.abs(cl.centerX() / 16 - pcx) > range || Math.abs(cl.centerZ() / 16 - pcz) > range)) continue;
            shown++;

            SettingColor line = cl.score >= highScore.get() ? highColor.get()
                : cl.score >= mediumScore.get() ? mediumColor.get() : lowColor.get();
            SettingColor side = new SettingColor(line.r, line.g, line.b, sideAlpha.get());

            double x1 = cl.minCx * 16, z1 = cl.minCz * 16;
            double x2 = (cl.maxCx + 1) * 16, z2 = (cl.maxCz + 1) * 16;
            double y1 = boxStyle.get() == BoxStyle.Found ? cl.minY : py - 64;
            double y2 = boxStyle.get() == BoxStyle.Found ? cl.maxY + 1 : py + 64;
            event.renderer.box(x1, y1, z1, x2, y2, z2, side, line, shapeMode.get(), 0);

            if (tracers.get() && RenderUtils.center != null) {
                event.renderer.line(RenderUtils.center.x, RenderUtils.center.y, RenderUtils.center.z,
                    (x1 + x2) / 2, (y1 + y2) / 2, (z1 + z2) / 2, line);
            }
        }
    }

    // ---------------------------------------------------------------- used by the .deepscan command

    public List<Cluster> top(int n) {
        if (mc.level == null) return List.of();
        List<Cluster> list = clusters.get(mc.level.dimension());
        if (list == null) return List.of();
        return list.subList(0, Math.min(n, list.size()));
    }

    public void clearResults() {
        results.clear();
        clusters.clear();
        alertedChunks.clear();
        warnedOverflow = false;
    }

    public Path export() throws IOException {
        Path dir = FabricLoader.getInstance().getGameDir().resolve("gold-client");
        Files.createDirectories(dir);
        Path file = dir.resolve("deep-scan.txt");
        List<String> lines = new ArrayList<>();
        lines.add("dimension | x | z | score | chunks | what was found");
        for (var e : clusters.entrySet()) {
            String dim = e.getKey() == Level.NETHER ? "nether" : e.getKey() == Level.END ? "end" : "overworld";
            for (Cluster cl : e.getValue()) {
                lines.add(dim + " | " + cl.centerX() + " | " + cl.centerZ() + " | " + cl.score + " | "
                    + cl.chunks + " | " + cl.summary());
            }
        }
        Files.write(file, lines);
        return file;
    }

    @Override
    public String getInfoString() {
        if (mc.level == null) return null;
        List<Cluster> list = clusters.get(mc.level.dimension());
        int n = list == null ? 0 : list.size();
        return queue.isEmpty() ? Integer.toString(n) : n + " (scanning " + queue.size() + ")";
    }
}
