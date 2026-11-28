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
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.core.Direction;

import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Dig ESP: finds places where a player has dug into the ground, by looking for things terrain generation
 * does not produce:
 *  - Tunnels: perfectly straight corridors walled in by solid blocks (strip mines, 1x2 / 2x2 / 3x3 highways...).
 *  - Shafts: straight vertical holes closed in on every side.
 *  - Foreign blocks: buried blocks that do not belong underground (cobblestone, planks, torches, chests, glass...),
 *    plus stone sitting in the deepslate layer and deepslate sitting in the stone layer.
 * Chunks that look like a natural structure (mineshaft, stronghold, dungeon, ancient city) are skipped.
 * It only sees what the server sends. Foreign blocks are only checked in the Overworld; tunnels and shafts also
 * work in the Nether.
 */
public class DigEsp extends Module {
    private static final byte TUNNEL = 0, SHAFT = 1, FOREIGN = 2;

    private static final int C_NATURAL = 0, C_FOREIGN = 1, C_MARKER = 2, C_STONE = 3, C_DEEPSLATE = 4;

    /** One highlighted box. Max coordinates are exclusive (world coordinates). */
    private record Finding(byte type, int x1, int y1, int z1, int x2, int y2, int z2) {}

    private static final class Result {
        final Finding[] findings;
        final int tunnels, shafts, foreign, minY, maxY;

        Result(Finding[] findings, int tunnels, int shafts, int foreign, int minY, int maxY) {
            this.findings = findings;
            this.tunnels = tunnels;
            this.shafts = shafts;
            this.foreign = foreign;
            this.minY = minY;
            this.maxY = maxY;
        }
    }

    private record Pending(ChunkAccess chunk, ResourceKey<Level> dim) {}

    /** Block -> class (C_*). Declared first because setting callbacks clear it. */
    private final IdentityHashMap<Block, Integer> cache = new IdentityHashMap<>();

    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgTunnels = settings.createGroup("Tunnels");
    private final SettingGroup sgBlocks = settings.createGroup("Foreign blocks");
    private final SettingGroup sgRender = settings.createGroup("Render");

    // general
    private final Setting<Integer> minDepth = sgGeneral.add(new IntSetting.Builder().name("min-depth")
        .description("Only look at things this many blocks below the surface (hides houses and surface builds).")
        .defaultValue(4).min(1).sliderRange(1, 30).build());
    private final Setting<Boolean> naturalFilter = sgGeneral.add(new BoolSetting.Builder().name("natural-structure-filter")
        .description("Skip chunks that look like a mineshaft, stronghold, dungeon or ancient city.").defaultValue(true).build());
    private final Setting<Integer> naturalThreshold = sgGeneral.add(new IntSetting.Builder().name("natural-threshold")
        .description("How many structure blocks (rails, cobwebs, mossy cobblestone, sculk...) make a chunk count as natural.")
        .defaultValue(4).min(1).sliderRange(1, 30).visible(naturalFilter::get).build());
    private final Setting<Integer> chunksPerTick = sgGeneral.add(new IntSetting.Builder().name("chunks-per-tick")
        .description("How many chunks to scan each tick. Lower if you get lag.").defaultValue(2).min(1).sliderRange(1, 8).build());
    private final Setting<Integer> rescanSeconds = sgGeneral.add(new IntSetting.Builder().name("rescan-seconds")
        .description("Rescan all loaded chunks every N seconds to catch new digging (0 = off).")
        .defaultValue(30).min(0).sliderRange(0, 120).build());
    private final Setting<Boolean> overworld = sgGeneral.add(new BoolSetting.Builder().name("overworld")
        .description("Scan the Overworld.").defaultValue(true).build());
    private final Setting<Boolean> nether = sgGeneral.add(new BoolSetting.Builder().name("nether")
        .description("Scan the Nether (tunnels and shafts only).").defaultValue(true).build());
    private final Setting<Boolean> chat = sgGeneral.add(new BoolSetting.Builder().name("chat-alert")
        .description("Tell you in chat when a new dig site is found.").defaultValue(true).build());

    // tunnels
    private final Setting<Boolean> tunnels = sgTunnels.add(new BoolSetting.Builder().name("tunnels")
        .description("Find straight, walled-in corridors.").defaultValue(true).build());
    private final Setting<Integer> maxWidth = sgTunnels.add(new IntSetting.Builder().name("max-width")
        .description("Widest tunnel to look for.").defaultValue(3).min(1).sliderRange(1, 5).visible(tunnels::get).build());
    private final Setting<Integer> maxHeight = sgTunnels.add(new IntSetting.Builder().name("max-height")
        .description("Tallest tunnel to look for.").defaultValue(3).min(1).sliderRange(1, 5).visible(tunnels::get).build());
    private final Setting<Integer> minLength = sgTunnels.add(new IntSetting.Builder().name("min-length")
        .description("A corridor must be at least this long (per chunk) to count. Lower = more false positives from caves.")
        .defaultValue(8).min(3).sliderRange(3, 16).visible(tunnels::get).build());
    private final Setting<Boolean> shafts = sgTunnels.add(new BoolSetting.Builder().name("shafts")
        .description("Find straight vertical holes.").defaultValue(true).build());
    private final Setting<Integer> shaftWidth = sgTunnels.add(new IntSetting.Builder().name("shaft-width")
        .description("Widest shaft to look for.").defaultValue(2).min(1).sliderRange(1, 3).visible(shafts::get).build());
    private final Setting<Integer> minShaft = sgTunnels.add(new IntSetting.Builder().name("min-shaft-depth")
        .description("A shaft must be at least this deep to count.").defaultValue(5).min(3).sliderRange(3, 30).visible(shafts::get).build());

    // foreign blocks
    private final Setting<Boolean> foreignBlocks = sgBlocks.add(new BoolSetting.Builder().name("foreign-blocks")
        .description("Find buried blocks that terrain generation does not make (Overworld only).").defaultValue(true).build());
    private final Setting<Integer> minForeign = sgBlocks.add(new IntSetting.Builder().name("min-foreign-blocks")
        .description("A chunk is only flagged when it has at least this many foreign blocks (hides stray finds).")
        .defaultValue(3).min(1).sliderRange(1, 30).visible(foreignBlocks::get).build());
    private final Setting<Boolean> layerCheck = sgBlocks.add(new BoolSetting.Builder().name("layer-check")
        .description("Also flag stone / granite / diorite / andesite below y -9 and deepslate above y 1. "
            + "Turn off if old pre-1.18 chunks on your server make this noisy.").defaultValue(true).visible(foreignBlocks::get).build());
    private final Setting<Boolean> ignoreStoneBricks = sgBlocks.add(new BoolSetting.Builder().name("ignore-stone-bricks")
        .description("Treat stone bricks, mossy / cracked variants and iron bars as natural (strongholds are made of them).")
        .defaultValue(true).visible(foreignBlocks::get).onChanged(v -> cache.clear()).build());
    private final Setting<List<Block>> ignoredBlocks = sgBlocks.add(new BlockListSetting.Builder().name("ignored-blocks")
        .description("Blocks that are never counted as foreign. Add anything that keeps giving false alarms.")
        .visible(foreignBlocks::get).onChanged(v -> cache.clear()).build());

    // render
    private final Setting<Integer> renderRange = sgRender.add(new IntSetting.Builder().name("render-range")
        .description("Only draw things this many chunks away (0 = unlimited).").defaultValue(16).min(0).sliderRange(0, 64).build());
    private final Setting<Integer> maxBoxes = sgRender.add(new IntSetting.Builder().name("max-boxes")
        .description("Never draw more than this many boxes per frame.").defaultValue(1500).min(50).sliderRange(50, 5000).build());
    private final Setting<ShapeMode> shapeMode = sgRender.add(new EnumSetting.Builder<ShapeMode>().name("shape-mode")
        .defaultValue(ShapeMode.Both).build());
    private final Setting<SettingColor> tunnelColor = sgRender.add(new ColorSetting.Builder().name("tunnel-color")
        .defaultValue(new SettingColor(255, 170, 0, 255)).build());
    private final Setting<SettingColor> shaftColor = sgRender.add(new ColorSetting.Builder().name("shaft-color")
        .defaultValue(new SettingColor(255, 70, 70, 255)).build());
    private final Setting<SettingColor> foreignColor = sgRender.add(new ColorSetting.Builder().name("foreign-block-color")
        .defaultValue(new SettingColor(255, 60, 220, 255)).build());
    private final Setting<Integer> fillOpacity = sgRender.add(new IntSetting.Builder().name("fill-opacity")
        .defaultValue(35).range(0, 255).sliderRange(0, 255).build());
    private final Setting<Boolean> tracers = sgRender.add(new BoolSetting.Builder().name("tracers")
        .description("Line from your crosshair to each dig site.").defaultValue(false).build());

    private final Queue<Pending> queue = new ConcurrentLinkedQueue<>();
    private final Map<ResourceKey<Level>, Map<Long, Result>> results = new HashMap<>();
    private final Set<Long> alerted = new HashSet<>();
    private int tickCounter, alertsThisTick;

    public DigEsp() {
        super(GoldClientAddon.CATEGORY, "dig-esp",
            "Finds places where players dug into the ground: straight tunnels, shafts and blocks that do not generate naturally.");
    }

    // ---------------------------------------------------------------- lifecycle

    @Override
    public void onActivate() {
        results.clear();
        alerted.clear();
        queue.clear();
        cache.clear();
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

    private boolean dimensionAllowed(ResourceKey<Level> dim) {
        if (dim == Level.NETHER) return nether.get();
        if (dim == Level.OVERWORLD) return overworld.get();
        return false;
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
    }

    // ---------------------------------------------------------------- block classification

    private static final Set<String> NATURAL = Set.of(
        "dirt", "coarse_dirt", "rooted_dirt", "grass_block", "podzol", "mycelium", "gravel", "sand", "red_sand",
        "sandstone", "red_sandstone", "clay", "mud", "snow", "snow_block", "powder_snow", "ice", "packed_ice", "blue_ice",
        "tuff", "calcite", "smooth_basalt", "terracotta", "bedrock", "obsidian", "magma_block", "cobweb",
        "moss_block", "moss_carpet", "azalea", "flowering_azalea", "glow_lichen", "vine", "cave_vines", "cave_vines_plant",
        "hanging_roots", "spore_blossom", "big_dripleaf", "big_dripleaf_stem", "small_dripleaf", "pointed_dripstone",
        "dripstone_block", "amethyst_block", "budding_amethyst", "amethyst_cluster", "small_amethyst_bud",
        "medium_amethyst_bud", "large_amethyst_bud", "raw_iron_block", "raw_copper_block", "raw_gold_block",
        "suspicious_sand", "suspicious_gravel", "water", "lava", "bubble_column", "kelp", "kelp_plant", "seagrass",
        "tall_seagrass", "sea_pickle", "short_grass", "tall_grass", "fern", "large_fern", "dead_bush", "pumpkin", "melon",
        "brown_mushroom", "red_mushroom", "brown_mushroom_block", "red_mushroom_block", "mushroom_stem", "sugar_cane",
        "bamboo", "cactus", "snow_layer", "honeycomb_block");

    /** Blocks that say "natural structure here" (counted, never flagged). */
    private static boolean isStructureMarker(String p) {
        if (BaseSign.classify(p) == BaseSign.MARKER) return true;
        return p.startsWith("sculk") || p.contains("mossy") || p.contains("cracked") || p.equals("end_portal_frame")
            || p.equals("bone_block") || p.equals("reinforced_deepslate") || p.contains("tuff_brick");
    }

    private int classify(Block block) {
        Integer cached = cache.get(block);
        if (cached != null) return cached;
        String p = BuiltInRegistries.BLOCK.getKey(block).getPath();
        int c;
        if (ignoredBlocks.get().contains(block)) c = C_NATURAL;
        else if (p.equals("stone") || p.equals("granite") || p.equals("diorite") || p.equals("andesite")) c = C_STONE;
        else if (p.equals("deepslate")) c = C_DEEPSLATE;
        else if (isStructureMarker(p)) c = C_MARKER;
        else if (NATURAL.contains(p) || p.endsWith("_ore") || p.startsWith("infested_") || p.endsWith("_leaves")
            || p.endsWith("_log") || p.endsWith("_roots") || p.contains("coral")
            || (p.endsWith("_terracotta") && !p.contains("glazed"))) c = C_NATURAL;
        else if (ignoreStoneBricks.get() && (p.contains("stone_brick") || p.equals("iron_bars"))) c = C_NATURAL;
        else c = C_FOREIGN;
        cache.put(block, c);
        return c;
    }

    // ---------------------------------------------------------------- scanning

    private void scan(ChunkAccess chunk, ResourceKey<Level> dim) {
        var pos = chunk.getPos();
        int cx = pos.x();
        int cz = pos.z();
        long key = ((long) cx & 0xFFFFFFFFL) | ((long) cz << 32);
        Map<Long, Result> map = results.computeIfAbsent(dim, d -> new HashMap<>());

        boolean doForeign = foreignBlocks.get() && dim == Level.OVERWORLD;
        boolean doLayer = doForeign && layerCheck.get();
        boolean needClass = doForeign || naturalFilter.get();

        LevelChunkSection[] sections = chunk.getSections();
        int firstSectionY = -chunk.getSectionIndex(0);
        int minY = firstSectionY << 4;
        int height = sections.length << 4;
        byte[] cells = new byte[height << 8];

        int[] cand = new int[64];       // local cell index of foreign candidates
        int candCount = 0;
        int markers = 0;

        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection section = sections[i];
            if (section == null || section.hasOnlyAir()) continue;
            int baseYi = i << 4;
            for (int y = 0; y < 16; y++) {
                int yi = baseYi + y;
                int wy = minY + yi;
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        BlockState state = section.getBlockState(x, y, z);
                        int idx = (yi << 8) + (z << 4) + x;
                        if (state.isAir()) continue; // cells[] is already AIR
                        if (!state.getFluidState().isEmpty()) {
                            cells[idx] = DigScanner.FLUID;
                            continue;
                        }
                        cells[idx] = DigScanner.SOLID;
                        if (!needClass) continue;

                        Block block = state.getBlock();
                        int c = classify(block);
                        if (c == C_MARKER) { markers++; continue; }
                        if (!doForeign || c == C_NATURAL) continue;

                        boolean flag = false;
                        if (c == C_FOREIGN) flag = true;
                        else if (doLayer && c == C_STONE) flag = wy < -9;
                        else if (doLayer && c == C_DEEPSLATE) {
                            flag = wy > 1 || state.getValue(BlockStateProperties.AXIS) != Direction.Axis.Y;
                        }
                        if (!flag) continue;
                        if (candCount == cand.length) cand = Arrays.copyOf(cand, candCount * 2);
                        cand[candCount++] = idx;
                    }
                }
            }
        }

        if (naturalFilter.get() && markers >= naturalThreshold.get()) {
            map.remove(key);
            return;
        }

        // Height of the highest solid block in every column (fluids and air do not count).
        int[] surface = new int[256];
        Arrays.fill(surface, Integer.MIN_VALUE);
        int open = 256;
        for (int yi = height - 1; yi >= 0 && open > 0; yi--) {
            int base = yi << 8;
            for (int i = 0; i < 256; i++) {
                if (surface[i] == Integer.MIN_VALUE && cells[base + i] == DigScanner.SOLID) {
                    surface[i] = minY + yi;
                    open--;
                }
            }
        }

        int depth = minDepth.get();
        List<Finding> found = new ArrayList<>();
        int nTunnels = 0, nShafts = 0;

        if (tunnels.get() || shafts.get()) {
            DigScanner scanner = new DigScanner(cells, minY, height, surface, depth);
            for (DigScanner.Box b : scanner.find(tunnels.get(), shafts.get(), maxWidth.get(), maxHeight.get(),
                minLength.get(), shaftWidth.get(), minShaft.get(), 200)) {
                found.add(new Finding(b.shaft() ? SHAFT : TUNNEL, (cx << 4) + b.x1(), b.y1(), (cz << 4) + b.z1(),
                    (cx << 4) + b.x2() + 1, b.y2() + 1, (cz << 4) + b.z2() + 1));
                if (b.shaft()) nShafts++; else nTunnels++;
            }
        }

        int nForeign = 0;
        List<Finding> foreignList = new ArrayList<>();
        for (int i = 0; i < candCount; i++) {
            int idx = cand[i];
            int x = idx & 15, z = (idx >> 4) & 15, yi = idx >> 8;
            int wy = minY + yi;
            int s = surface[(z << 4) + x];
            if (s == Integer.MIN_VALUE || wy > s - depth) continue; // too close to the surface
            nForeign++;
            if (foreignList.size() < 300) {
                int wx = (cx << 4) + x, wz = (cz << 4) + z;
                foreignList.add(new Finding(FOREIGN, wx, wy, wz, wx + 1, wy + 1, wz + 1));
            }
        }
        if (nForeign >= minForeign.get()) found.addAll(foreignList);
        else nForeign = 0;

        if (found.isEmpty()) {
            map.remove(key);
            return;
        }

        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        for (Finding f : found) {
            lo = Math.min(lo, f.y1());
            hi = Math.max(hi, f.y2());
        }
        Result result = new Result(found.toArray(new Finding[0]), nTunnels, nShafts, nForeign, lo, hi);
        map.put(key, result);
        alertIfNew(cx, cz, key, result);
    }

    /** One chat alert per dig site: skipped when a chunk within 2 chunks was already announced. */
    private void alertIfNew(int cx, int cz, long key, Result r) {
        boolean near = false;
        for (int dx = -2; dx <= 2 && !near; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                long k = ((long) (cx + dx) & 0xFFFFFFFFL) | ((long) (cz + dz) << 32);
                if (alerted.contains(k)) { near = true; break; }
            }
        }
        alerted.add(key);
        if (near || !chat.get() || alertsThisTick >= 3) return;
        alertsThisTick++;

        StringBuilder sb = new StringBuilder();
        if (r.tunnels > 0) sb.append(r.tunnels).append(" tunnel").append(r.tunnels == 1 ? "" : "s");
        if (r.shafts > 0) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(r.shafts).append(" shaft").append(r.shafts == 1 ? "" : "s");
        }
        if (r.foreign > 0) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(r.foreign).append(" foreign block").append(r.foreign == 1 ? "" : "s");
        }
        info("Dig site at (highlight)%d, %d(default) - %s, y %d to %d",
            cx * 16 + 8, cz * 16 + 8, sb.toString(), r.minY, r.maxY);
    }

    // ---------------------------------------------------------------- rendering

    @EventHandler
    private void onRender3D(Render3DEvent event) {
        if (mc.level == null || mc.player == null) return;
        Map<Long, Result> map = results.get(mc.level.dimension());
        if (map == null || map.isEmpty()) return;

        int pcx = ((int) Math.floor(mc.player.getX())) >> 4;
        int pcz = ((int) Math.floor(mc.player.getZ())) >> 4;
        int range = renderRange.get();
        int left = maxBoxes.get();
        int alpha = fillOpacity.get();

        SettingColor tl = tunnelColor.get(), sl = shaftColor.get(), fl = foreignColor.get();
        SettingColor ts = new SettingColor(tl.r, tl.g, tl.b, alpha);
        SettingColor ss = new SettingColor(sl.r, sl.g, sl.b, alpha);
        SettingColor fs = new SettingColor(fl.r, fl.g, fl.b, alpha);

        for (Map.Entry<Long, Result> e : map.entrySet()) {
            if (left <= 0) break;
            int cx = (int) (long) e.getKey();
            int cz = (int) (e.getKey() >> 32);
            if (range > 0 && (Math.abs(cx - pcx) > range || Math.abs(cz - pcz) > range)) continue;
            Result r = e.getValue();

            for (Finding f : r.findings) {
                if (left-- <= 0) break;
                SettingColor line = f.type() == TUNNEL ? tl : f.type() == SHAFT ? sl : fl;
                SettingColor side = f.type() == TUNNEL ? ts : f.type() == SHAFT ? ss : fs;
                event.renderer.box(f.x1(), f.y1(), f.z1(), f.x2(), f.y2(), f.z2(), side, line, shapeMode.get(), 0);
            }

            if (tracers.get() && RenderUtils.center != null) {
                event.renderer.line(RenderUtils.center.x, RenderUtils.center.y, RenderUtils.center.z,
                    cx * 16 + 8, (r.minY + r.maxY) / 2.0, cz * 16 + 8, tl);
            }
        }
    }

    @Override
    public String getInfoString() {
        if (mc.level == null) return null;
        Map<Long, Result> map = results.get(mc.level.dimension());
        int n = map == null ? 0 : map.size();
        return queue.isEmpty() ? Integer.toString(n) : n + " (scanning " + queue.size() + ")";
    }
}
