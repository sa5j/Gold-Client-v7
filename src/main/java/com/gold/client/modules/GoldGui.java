package com.gold.client.modules;

import com.gold.client.GoldClientAddon;
import com.gold.client.hud.GoldLogo;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.gui.GuiThemes;
import meteordevelopment.meteorclient.gui.WidgetScreen;
import meteordevelopment.meteorclient.gui.themes.meteor.MeteorGuiTheme;
import meteordevelopment.meteorclient.renderer.Renderer2D;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Gold GUI: styles Meteor's GUI (module screen, settings, HUD editor) as dark rounded panels with gold accents,
 * centered module names, a shimmering gold "Gold Client" at the bottom, falling gold squares, and pop in / pop out
 * animations for everything this module draws.
 */
public class GoldGui extends Module {
    private final SettingGroup sgColors = settings.createGroup("Colors");
    private final SettingGroup sgShape = settings.createGroup("Shape");
    private final SettingGroup sgTitle = settings.createGroup("Title");
    private final SettingGroup sgAnim = settings.createGroup("Animation");
    private final SettingGroup sgGradient = settings.createGroup("Gradient");
    private final SettingGroup sgSquares = settings.createGroup("Falling squares");

    public final Setting<Boolean> goldColors = sgColors.add(new BoolSetting.Builder()
        .name("gold-colors").description("Apply the dark gold colors to the Meteor GUI.")
        .defaultValue(true).onChanged(v -> apply()).build());

    private final Setting<SettingColor> accent = sgColors.add(new ColorSetting.Builder()
        .name("accent").description("Main gold color.")
        .defaultValue(new SettingColor(255, 196, 40)).onChanged(c -> apply()).build());

    private final Setting<SettingColor> text = sgColors.add(new ColorSetting.Builder()
        .name("text").description("Text color.")
        .defaultValue(new SettingColor(245, 236, 210)).onChanged(c -> apply()).build());

    private final Setting<SettingColor> panel = sgColors.add(new ColorSetting.Builder()
        .name("panel").description("Panel background (the alpha slider sets how see-through it is).")
        .defaultValue(new SettingColor(14, 13, 16, 225)).onChanged(c -> apply()).build());

    private final Setting<Integer> cornerRadius = sgShape.add(new IntSetting.Builder()
        .name("corner-radius").description("How round the panels, buttons and the title plate are.")
        .defaultValue(9).range(0, 20).sliderRange(0, 20).onChanged(v -> apply()).build());

    private final Setting<Boolean> centerModules = sgShape.add(new BoolSetting.Builder()
        .name("center-module-names").description("Center the module names like in the reference screenshot.")
        .defaultValue(true).onChanged(v -> apply()).build());

    private final Setting<Boolean> showTitle = sgTitle.add(new BoolSetting.Builder()
        .name("title").description("Show the title at the bottom while the GUI is open.").defaultValue(true).build());

    private final Setting<Double> titleScale = sgTitle.add(new DoubleSetting.Builder()
        .name("title-scale").description("Size of the GOLD CLiENT logo.").defaultValue(2.2).min(0.5).sliderRange(0.5, 5)
        .visible(showTitle::get).build());

    private final Setting<Integer> titleRaise = sgTitle.add(new IntSetting.Builder()
        .name("title-raise").description("How far the logo sits above the bottom edge of the screen (pixels).")
        .defaultValue(34).min(0).sliderRange(0, 150).visible(showTitle::get).build());

    private final Setting<Boolean> titlePlate = sgTitle.add(new BoolSetting.Builder()
        .name("title-plate").description("Dark rounded plate with a gold outline behind the title.")
        .defaultValue(true).visible(showTitle::get).build());

    private final Setting<Boolean> shimmer = sgTitle.add(new BoolSetting.Builder()
        .name("glint").description("A gold glint (with a sparkle) sweeps across the letters.")
        .defaultValue(true).visible(showTitle::get).build());

    private final Setting<Boolean> glow = sgTitle.add(new BoolSetting.Builder()
        .name("glow").description("Soft gold glow around the letters.")
        .defaultValue(true).visible(showTitle::get).build());

    private final Setting<Boolean> animations = sgAnim.add(new BoolSetting.Builder()
        .name("animations").description("Pop in when the GUI opens and pop out when it closes.").defaultValue(true).build());

    private final Setting<Integer> openMs = sgAnim.add(new IntSetting.Builder()
        .name("open-ms").description("Pop in time in milliseconds.").defaultValue(420).min(50).sliderRange(100, 1000)
        .visible(animations::get).build());

    private final Setting<Integer> closeMs = sgAnim.add(new IntSetting.Builder()
        .name("close-ms").description("Pop out time in milliseconds.").defaultValue(260).min(50).sliderRange(100, 1000)
        .visible(animations::get).build());

    public final Setting<Boolean> gradient = sgGradient.add(new BoolSetting.Builder()
        .name("gradient").description("Black to gold gradient behind the GUI.").defaultValue(true).build());

    private final Setting<SettingColor> gradientTop = sgGradient.add(new ColorSetting.Builder()
        .name("gradient-top").defaultValue(new SettingColor(0, 0, 0, 190)).visible(gradient::get).build());

    private final Setting<SettingColor> gradientBottom = sgGradient.add(new ColorSetting.Builder()
        .name("gradient-bottom").defaultValue(new SettingColor(255, 190, 30, 70)).visible(gradient::get).build());

    private final Setting<Boolean> squares = sgSquares.add(new BoolSetting.Builder()
        .name("falling-squares").description("Little gold squares drifting down the screen.").defaultValue(true).build());

    private final Setting<Integer> squareCount = sgSquares.add(new IntSetting.Builder()
        .name("amount").defaultValue(60).min(5).sliderRange(5, 200).visible(squares::get).build());

    private final Setting<Double> squareSize = sgSquares.add(new DoubleSetting.Builder()
        .name("size").description("Square size in pixels.").defaultValue(7).min(2).sliderRange(2, 20).visible(squares::get).build());

    private final Setting<Double> squareSpeed = sgSquares.add(new DoubleSetting.Builder()
        .name("speed").description("How fast they fall (higher = faster).").defaultValue(1).min(0.1).sliderRange(0.1, 5).visible(squares::get).build());

    private final Setting<SettingColor> squareColor = sgSquares.add(new ColorSetting.Builder()
        .name("color").defaultValue(new SettingColor(255, 200, 50, 255)).visible(squares::get).build());

    private static final String[] THEME_COLORS = {
        "accent", "checkbox", "slider-left", "text", "title-text", "text-secondary-text", "module-background",
        "background", "hovered-background", "pressed-background", "outline", "hovered-outline", "pressed-outline"
    };

    private final Map<String, SettingColor> backup = new LinkedHashMap<>();
    private Integer savedRound;
    private String savedAlign;

    // Falling squares: x, y are 0..1 (fractions of the screen), speed in screens per second.
    private final List<double[]> fall = new ArrayList<>();   // {x, y, speed, phase, sizeFactor, alpha}
    private final Random random = new Random();

    // Open / close animation state.
    private boolean wasOpen;
    private long openedAt, closedAt;

    public GoldGui() {
        super(GoldClientAddon.CATEGORY, "gold-gui",
            "Rounded dark gold Meteor GUI with a shimmering Gold Client title, falling gold squares and pop animations.");
    }

    // ------------------------------------------------------------ theme

    @Override
    public void onActivate() {
        MeteorGuiTheme t = theme();
        backup.clear();
        savedRound = null;
        savedAlign = null;
        if (t != null) {
            for (String name : THEME_COLORS) {
                Setting<SettingColor> s = t.settings.get(name, SettingColor.class);
                if (s != null) backup.put(name, new SettingColor(s.get()));
            }
            Setting<Integer> round = t.settings.get("round-amount", Integer.class);
            if (round != null) savedRound = round.get();
            try {
                Setting<Object> align = t.settings.get("module-alignment", Object.class);
                if (align != null && align.get() != null) savedAlign = align.get().toString();
            } catch (Exception ignored) {
            }
        }
        wasOpen = false;
        closedAt = 0;
        apply();
    }

    @Override
    public void onDeactivate() {
        MeteorGuiTheme t = theme();
        if (t == null) return;
        for (var e : backup.entrySet()) put(t, e.getKey(), e.getValue());
        backup.clear();

        Setting<Integer> round = t.settings.get("round-amount", Integer.class);
        if (round != null && savedRound != null) round.set(savedRound);
        try {
            Setting<Object> align = t.settings.get("module-alignment", Object.class);
            if (align != null && savedAlign != null) align.parse(savedAlign);
        } catch (Exception ignored) {
        }
    }

    private void apply() {
        if (!isActive() || !goldColors.get()) return;
        MeteorGuiTheme t = theme();
        if (t == null) return;

        SettingColor a = accent.get(), tx = text.get(), p = panel.get();
        put(t, "accent", a);
        put(t, "checkbox", a);
        put(t, "slider-left", scale(a, 0.65, 255));
        put(t, "text", tx);
        put(t, "title-text", mix(tx, a, 0.45));
        put(t, "text-secondary-text", scale(tx, 0.6, 255));
        put(t, "module-background", new SettingColor(Math.min(255, p.r + 14), Math.min(255, p.g + 13), Math.min(255, p.b + 15), 255));
        put(t, "background", p);
        put(t, "hovered-background", lift(p, 10));
        put(t, "pressed-background", lift(p, 20));
        put(t, "outline", scale(a, 0.22, 255));
        put(t, "hovered-outline", scale(a, 0.55, 255));
        put(t, "pressed-outline", scale(a, 0.8, 255));

        Setting<Integer> round = t.settings.get("round-amount", Integer.class);
        if (round != null) round.set(cornerRadius.get());

        if (centerModules.get()) {
            try {
                Setting<Object> align = t.settings.get("module-alignment", Object.class);
                if (align != null) align.parse("center");
            } catch (Exception ignored) {
            }
        }
    }

    private static void put(MeteorGuiTheme t, String name, SettingColor c) {
        Setting<SettingColor> s = t.settings.get(name, SettingColor.class);
        if (s != null) s.set(new SettingColor(c));
    }

    private static SettingColor scale(SettingColor c, double f, int alpha) {
        return new SettingColor((int) (c.r * f), (int) (c.g * f), (int) (c.b * f), alpha);
    }

    private static SettingColor lift(SettingColor c, int amount) {
        return new SettingColor(Math.min(255, c.r + amount), Math.min(255, c.g + amount), Math.min(255, c.b + amount), c.a);
    }

    private static SettingColor mix(SettingColor a, SettingColor b, double f) {
        return new SettingColor((int) (a.r + (b.r - a.r) * f), (int) (a.g + (b.g - a.g) * f),
            (int) (a.b + (b.b - a.b) * f), 255);
    }

    private MeteorGuiTheme theme() {
        return GuiThemes.get() instanceof MeteorGuiTheme t ? t : null;
    }

    // ------------------------------------------------------------ easing

    private static double easeOutCubic(double t) {
        double u = 1 - t;
        return 1 - u * u * u;
    }

    private static double easeInCubic(double t) {
        return t * t * t;
    }

    /** Overshoots past 1 and settles back: the "pop". */
    private static double easeOutBack(double t) {
        double c1 = 1.70158, c3 = c1 + 1, u = t - 1;
        return 1 + c3 * u * u * u + c1 * u * u;
    }

    // ------------------------------------------------------------ drawing helpers

    /** Rounded rectangle made of 1px strips, so it only needs plain quads. */
    private static void roundedRect(double x, double y, double w, double h, double r, Color c) {
        r = Math.min(r, Math.min(w, h) / 2);
        int rows = (int) Math.ceil(r);
        for (int i = 0; i < rows; i++) {
            double dy = r - (i + 0.5);
            double inset = r - Math.sqrt(Math.max(0, r * r - dy * dy));
            Renderer2D.COLOR.quad(x + inset, y + i, w - 2 * inset, 1, c);
            Renderer2D.COLOR.quad(x + inset, y + h - i - 1, w - 2 * inset, 1, c);
        }
        if (h - 2 * rows > 0) Renderer2D.COLOR.quad(x, y + rows, w, h - 2 * rows, c);
    }

    private static Color withAlpha(Color c, double alphaFactor) {
        return new Color(c.r, c.g, c.b, (int) Math.max(0, Math.min(255, c.a * alphaFactor)));
    }

    private static int lerp(int a, int b, double f) {
        return (int) (a + (b - a) * Math.max(0, Math.min(1, f)));
    }

    // ------------------------------------------------------------ effects behind / after the GUI

    @EventHandler
    private void onRender2D(Render2DEvent event) {
        boolean open = mc.gui.screen() instanceof WidgetScreen;
        long now = System.nanoTime();
        if (open && !wasOpen) openedAt = now;
        if (!open && wasOpen) closedAt = now;
        wasOpen = open;

        boolean anim = animations.get();
        double vis;   // 0..1, how visible everything is
        double pop;   // scale of the title plate, overshoots on the way in
        if (open) {
            double t = anim ? Math.min(1.0, (now - openedAt) / 1.0e6 / openMs.get()) : 1.0;
            vis = easeOutCubic(t);
            pop = anim ? easeOutBack(t) : 1.0;
        } else {
            if (!anim || closedAt == 0) return;
            double t = (now - closedAt) / 1.0e6 / closeMs.get();
            if (t >= 1.0) return;
            t = Math.max(0, t);
            vis = 1.0 - easeInCubic(t);
            pop = vis;
        }
        if (vis <= 0.001) return;

        double w = mc.getWindow().getWidth();
        double h = mc.getWindow().getHeight();
        double guiScale = mc.getWindow().getGuiScale();
        double dt = Math.min(event.frameTime, 0.1);
        double time = now / 1.0e9;
        double radius = cornerRadius.get() * guiScale;

        boolean drawGradient = gradient.get();
        boolean drawSquares = squares.get();
        if (drawSquares) fillSquares();

        // ---- title layout (measured before drawing) ----
        boolean drawTitle = showTitle.get();
        double logoH = 9 * titleScale.get() * guiScale * Math.max(0, pop);
        double logoW = GoldLogo.width(logoH);
        double padX = 26 * guiScale * Math.max(0, pop), padY = 10 * guiScale * Math.max(0, pop);
        double plateW = logoW + padX * 2, plateH = logoH + padY * 2;
        double margin = (22 + titleRaise.get()) * guiScale;
        double slide = (1.0 - vis) * 60 * guiScale;   // slides up from the bottom edge
        double plateX = (w - plateW) / 2;
        double plateY = h - margin - plateH + slide;

        // ---- shapes ----
        if (drawGradient || drawSquares || (drawTitle && titlePlate.get())) {
            Renderer2D.COLOR.begin();

            if (drawGradient) {
                Color top = withAlpha(gradientTop.get(), vis), bottom = withAlpha(gradientBottom.get(), vis);
                Renderer2D.COLOR.quad(0, 0, w, h, top, top, bottom, bottom);
            }

            if (drawSquares) {
                SettingColor c = squareColor.get();
                double size = squareSize.get() * guiScale;
                double speedMul = squareSpeed.get();
                for (double[] s : fall) {
                    s[1] += s[2] * speedMul * dt;
                    if (s[1] > 1.05) {            // fell off the bottom: respawn at the top
                        s[0] = random.nextDouble();
                        s[1] = -0.05;
                    }
                    double sway = Math.sin(time * 0.6 + s[3]) * 14 * guiScale;
                    double sz = size * s[4];
                    Color sq = new Color(c.r, c.g, c.b, (int) (c.a * s[5] * vis));
                    Renderer2D.COLOR.quad(s[0] * w + sway, s[1] * h, sz, sz, sq);
                }
            }

            if (drawTitle && titlePlate.get() && plateW > 4 && plateH > 4) {
                SettingColor a = accent.get();
                double edge = Math.max(1, 2 * guiScale);
                roundedRect(plateX, plateY, plateW, plateH, radius, new Color(a.r, a.g, a.b, (int) (110 * vis)));
                SettingColor p = panel.get();
                roundedRect(plateX + edge, plateY + edge, plateW - 2 * edge, plateH - 2 * edge,
                    Math.max(0, radius - edge), new Color(p.r, p.g, p.b, (int) (Math.max(p.a, 200) * vis)));
            }

            Renderer2D.COLOR.render();
        }

        // ---- GOLD CLiENT logo (blocky yellow letters + gold glint) ----
        if (drawTitle && logoH > 1) {
            Renderer2D.COLOR.begin();
            GoldLogo.draw((qx, qy, qw, qh, c) -> Renderer2D.COLOR.quad(qx, qy, qw, qh, c),
                plateX + padX, plateY + padY, logoH, vis, time, shimmer.get(), glow.get(), -1);
            Renderer2D.COLOR.render();
        }
    }

    private void fillSquares() {
        int n = squareCount.get();
        while (fall.size() > n) fall.remove(fall.size() - 1);
        while (fall.size() < n) {
            fall.add(new double[]{
                random.nextDouble(),                 // x
                random.nextDouble() * 1.1 - 0.05,    // y
                0.03 + random.nextDouble() * 0.05,   // speed (screens per second)
                random.nextDouble() * Math.PI * 2,   // sway phase
                0.5 + random.nextDouble() * 0.9,     // size factor
                0.35 + random.nextDouble() * 0.65    // opacity factor
            });
        }
    }
}
