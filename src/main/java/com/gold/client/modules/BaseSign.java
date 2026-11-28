package com.gold.client.modules;

import java.util.Set;

/**
 * Evidence of a PLAYER base that Deep Scan looks for.
 *
 * Strong signs almost never generate naturally, so one is enough to flag a chunk.
 * Weak signs also appear in natural structures, so a chunk needs several different weak signs.
 * Blocks that mark natural structures (mineshafts, strongholds, villages, ancient cities, nether
 * fortresses...) are not scored: they are used to throw out chunks that only have weak signs.
 *
 * Everything is matched by registry name. Edit the sets below to tune what counts.
 */
public enum BaseSign {
    SHULKERS("Shulkers and ender chests", "Shulker boxes and ender chests (End cities are the only natural ones).", true, 1),
    PLAYER_ONLY("Player-only blocks", "Beacons, hoppers, conduits, respawn anchors, lodestones, enchanting tables, observers, comparators.", true, 1),
    SIGNS("Signs", "Signs of any wood. They never generate in normal terrain.", true, 2),
    STORAGE("Storage containers", "Chests, trapped chests, barrels. Some are natural, so a chunk needs several.", false, 4),
    SPAWNERS("Spawners", "Mob spawners (dungeons, mineshafts and fortresses have them too).", false, 1),
    REDSTONE("Redstone machines", "Pistons, repeaters, droppers, dispensers, crafters, redstone lamps, slime and honey blocks, note blocks.", false, 3),
    ROTATED_DEEPSLATE("Rotated deepslate", "Deepslate lying on its side. Natural deepslate is always upright, so these were placed by a player.", false, 4),
    BUILDING("Player building blocks", "Concrete, glazed terracotta, stained glass, tinted glass, stripped logs.", false, 6),
    BEDS("Beds", "Beds (villages have them, but villages are filtered out).", false, 2),
    WORKSTATIONS("Workstations", "Crafting tables, anvils, smithing tables, grindstones, stonecutters, looms and so on.", false, 3);

    public static final int NONE = -1;
    public static final int MARKER = -2;
    /** Max number of blocks that count per sign in one chunk. */
    public static final int CAP = 40;

    public final String label;
    public final String description;
    public final boolean strong;
    public final int defaultMinCount;

    BaseSign(String label, String description, boolean strong, int defaultMinCount) {
        this.label = label;
        this.description = description;
        this.strong = strong;
        this.defaultMinCount = defaultMinCount;
    }

    public String id() {
        return name().toLowerCase().replace('_', '-');
    }

    public int weight() {
        return strong ? 6 : 2;
    }

    private static final Set<String> PLAYER_ONLY_SET = Set.of("beacon", "hopper", "conduit", "respawn_anchor",
        "lodestone", "enchanting_table", "observer", "comparator");
    private static final Set<String> REDSTONE_SET = Set.of("piston", "sticky_piston", "repeater", "dropper",
        "dispenser", "crafter", "redstone_lamp", "daylight_detector", "note_block", "slime_block", "honey_block");
    private static final Set<String> WORK_SET = Set.of("crafting_table", "anvil", "chipped_anvil", "damaged_anvil",
        "smithing_table", "grindstone", "stonecutter", "loom", "cartography_table", "fletching_table", "lectern");

    /** Blocks that say "natural structure here". Not scored. */
    private static final Set<String> NATURAL_MARKERS = Set.of("rail", "powered_rail", "detector_rail", "activator_rail",
        "cobweb", "end_portal_frame", "sculk_shrieker", "sculk_catalyst", "reinforced_deepslate", "bell", "hay_block",
        "trial_spawner", "vault", "mossy_cobblestone", "nether_bricks", "nether_brick_fence", "gilded_blackstone",
        "polished_blackstone_bricks");

    /**
     * Classify a block by registry path (for example "hopper"). Returns the ordinal of a sign,
     * MARKER for natural-structure blocks, or NONE.
     */
    public static int classify(String p) {
        if (p.endsWith("shulker_box") || p.equals("ender_chest")) return SHULKERS.ordinal();
        if (PLAYER_ONLY_SET.contains(p)) return PLAYER_ONLY.ordinal();
        if (p.endsWith("_sign")) return SIGNS.ordinal();
        if (p.equals("chest") || p.equals("trapped_chest") || p.equals("barrel")) return STORAGE.ordinal();
        if (p.equals("spawner")) return SPAWNERS.ordinal();
        if (REDSTONE_SET.contains(p)) return REDSTONE.ordinal();
        if (p.contains("concrete") || p.endsWith("glazed_terracotta") || p.endsWith("_stained_glass")
            || p.equals("tinted_glass")
            || (p.startsWith("stripped_") && (p.endsWith("_log") || p.endsWith("_wood")))) return BUILDING.ordinal();
        if (p.endsWith("_bed")) return BEDS.ordinal();
        if (WORK_SET.contains(p)) return WORKSTATIONS.ordinal();
        if (NATURAL_MARKERS.contains(p)) return MARKER;
        return NONE;
    }
}
