package com.gold.client.modules;

import com.gold.client.GoldClientAddon;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.world.entity.player.Player;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Better Name Protect: replaces the username of EVERY player (not just you) with whatever you want, everywhere
 * text is drawn: name tags above heads, the tab list, chat, death messages, the scoreboard.
 * That way you can record videos without leaking anybody's name.
 *
 * The replacement happens in {@link com.gold.client.mixin.StringDecomposerMixin}, which calls {@link #apply(String)}
 * for every string that is about to be drawn. Text drawn by other mods' own font renderers (for example Meteor's
 * own Nametags module) does not go through that path and is not covered.
 */
public class BetterNameProtect extends Module {
    public enum Style {
        /** Everyone gets the template text, "{n}" becomes a number that stays the same for that player. */
        Template,
        /** Same length of stars: ******* */
        Stars,
        /** The same letters in a random (but fixed) order. */
        Scramble
    }

    private static volatile BetterNameProtect instance;
    /** How many strings went through the hook since the module was switched on (to detect a broken hook). */
    private static volatile int hookCalls;

    /** Declared before the settings: their change callbacks set it. */
    private volatile boolean rebuild = true;

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Style> style = sgGeneral.add(new EnumSetting.Builder<Style>().name("style")
        .description("How other players' names are replaced.").defaultValue(Style.Template)
        .onChanged(v -> rebuild = true).build());
    private final Setting<String> template = sgGeneral.add(new StringSetting.Builder().name("template")
        .description("Text that replaces a name. {n} becomes 1, 2, 3... (a fixed number per player).")
        .defaultValue("Player {n}").visible(() -> style.get() == Style.Template)
        .onChanged(v -> rebuild = true).build());
    private final Setting<List<String>> custom = sgGeneral.add(new StringListSetting.Builder().name("custom-names")
        .description("Your own replacements, one per line as RealName=Alias. These win over the style above "
            + "and also work for players that are not online right now.")
        .defaultValue(new ArrayList<>()).onChanged(v -> rebuild = true).build());
    private final Setting<Boolean> protectSelf = sgGeneral.add(new BoolSetting.Builder().name("protect-self")
        .description("Also replace your own name.").defaultValue(false).onChanged(v -> rebuild = true).build());
    private final Setting<String> selfName = sgGeneral.add(new StringSetting.Builder().name("own-name")
        .description("What your own name becomes.").defaultValue("Me").visible(protectSelf::get)
        .onChanged(v -> rebuild = true).build());

    private volatile Pattern pattern;
    private volatile Map<String, String> aliases = Map.of();
    private final Map<String, String> memo = new ConcurrentHashMap<>();
    private final Map<String, Integer> numbers = new HashMap<>();
    private Set<String> lastNames = new HashSet<>();
    private int ticks;
    private boolean warned;

    public BetterNameProtect() {
        super(GoldClientAddon.CATEGORY, "better-name-protect",
            "Replaces every player's username (name tags, tab list, chat...) with a name you choose, so videos do not leak anyone.");
    }

    // ---------------------------------------------------------------- lifecycle

    @Override
    public void onActivate() {
        instance = this;
        hookCalls = 0;
        ticks = 0;
        warned = false;
        numbers.clear();
        lastNames = new HashSet<>();
        rebuild = true;
        refresh();
    }

    @Override
    public void onDeactivate() {
        if (instance == this) instance = null;
        pattern = null;
        memo.clear();
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.level == null || mc.player == null) return;
        ticks++;
        refresh();

        // The mixin target may differ between Minecraft versions. Tell the user instead of failing silently.
        if (!warned && ticks == 200 && hookCalls == 0) {
            warned = true;
            warning("The text hook is not active (no text went through it), so names are NOT hidden. "
                + "The Minecraft version may have changed the method it hooks.");
        }
    }

    // ---------------------------------------------------------------- name collection

    private Map<String, String> customMap() {
        Map<String, String> out = new HashMap<>();
        for (String line : custom.get()) {
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            String real = line.substring(0, eq).trim();
            String alias = line.substring(eq + 1).trim();
            if (real.length() < 3 || alias.isEmpty()) continue;
            out.put(real.toLowerCase(Locale.ROOT), alias);
        }
        return out;
    }

    private void refresh() {
        if (mc.level == null || mc.player == null) return;

        String self = mc.player.getName().getString();
        Set<String> names = new HashSet<>();
        if (mc.getConnection() != null) {
            for (PlayerInfo info : mc.getConnection().getOnlinePlayers()) {
                String n = info.getProfile().name();
                if (n != null) names.add(n);
            }
        }
        for (Player p : mc.level.players()) names.add(p.getName().getString());
        if (!protectSelf.get()) names.remove(self);

        if (!rebuild && names.equals(lastNames)) return;
        rebuild = false;
        lastNames = names;
        build(names, self);
    }

    private void build(Set<String> names, String self) {
        Map<String, String> custom = customMap();
        Map<String, String> map = new HashMap<>();

        // Online names first, in a stable order so {n} stays the same for a player.
        List<String> sorted = new ArrayList<>(names);
        Collections.sort(sorted, String.CASE_INSENSITIVE_ORDER);
        for (String real : sorted) {
            if (real.length() < 3) continue;
            String lower = real.toLowerCase(Locale.ROOT);
            String alias = custom.get(lower);
            if (alias == null) alias = real.equalsIgnoreCase(self) ? selfName.get() : generate(real);
            map.put(lower, alias);
        }
        for (Map.Entry<String, String> e : custom.entrySet()) map.putIfAbsent(e.getKey(), e.getValue());

        aliases = map;
        memo.clear();

        if (map.isEmpty()) {
            pattern = null;
            return;
        }
        List<String> keys = new ArrayList<>(map.keySet());
        keys.sort((a, b) -> b.length() - a.length()); // longest first, so "Steve_2" wins over "Steve"
        StringBuilder sb = new StringBuilder("(?<![A-Za-z0-9_])(?:");
        for (int i = 0; i < keys.size(); i++) {
            if (i > 0) sb.append('|');
            sb.append(Pattern.quote(keys.get(i)));
        }
        sb.append(")(?![A-Za-z0-9_])");
        pattern = Pattern.compile(sb.toString(), Pattern.CASE_INSENSITIVE);
    }

    private String generate(String real) {
        switch (style.get()) {
            case Stars:
                return "*".repeat(real.length());
            case Scramble: {
                List<Character> chars = new ArrayList<>();
                for (char c : real.toCharArray()) chars.add(c);
                Collections.shuffle(chars, new Random(real.toLowerCase(Locale.ROOT).hashCode() * 31L + 7));
                StringBuilder sb = new StringBuilder();
                for (char c : chars) sb.append(c);
                return sb.toString();
            }
            default: {
                String key = real.toLowerCase(Locale.ROOT);
                int n = numbers.computeIfAbsent(key, k -> numbers.size() + 1);
                return template.get().replace("{n}", Integer.toString(n));
            }
        }
    }

    // ---------------------------------------------------------------- the hook

    /** Called by the mixin for every string that is about to be drawn or measured. Must be fast. */
    public static String apply(String text) {
        BetterNameProtect m = instance;
        if (m == null || text == null || text.length() < 3 || !m.isActive()) return text;
        hookCalls++;
        return m.replace(text);
    }

    private String replace(String text) {
        Pattern p = pattern;
        if (p == null) return text;

        String known = memo.get(text);
        if (known != null) return known;

        Matcher matcher = p.matcher(text);
        String result = text;
        if (matcher.find()) {
            Map<String, String> map = aliases;
            StringBuilder sb = new StringBuilder();
            do {
                String alias = map.get(matcher.group().toLowerCase(Locale.ROOT));
                matcher.appendReplacement(sb, Matcher.quoteReplacement(alias != null ? alias : matcher.group()));
            } while (matcher.find());
            matcher.appendTail(sb);
            result = sb.toString();
        }

        if (memo.size() > 4096) memo.clear();
        memo.put(text, result);
        return result;
    }

    @Override
    public String getInfoString() {
        return Integer.toString(aliases.size());
    }
}
