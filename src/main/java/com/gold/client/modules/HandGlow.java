package com.gold.client.modules;

import com.gold.client.GoldClientAddon;
import meteordevelopment.meteorclient.events.render.Render2DEvent;
import meteordevelopment.meteorclient.renderer.Renderer2D;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.world.item.ItemStack;

/**
 * Hand Glow: a soft, customisable glow halo around your first-person hand and the items in your main hand and
 * off hand (white by default, like the reference picture). Colours can be static, rainbow, gradient or pulsing.
 * <p>
 * The halo is drawn as a feathered ring in screen space around where each hand is, so use the offset / size
 * sliders to line it up with your hand (it depends on your FOV and Hand View settings).
 */
public class HandGlow extends Module {
    public enum ColorMode { Static, Rainbow, Gradient, Pulse }

    private final SettingGroup sgHands = settings.getDefaultGroup();
    private final SettingGroup sgLook = settings.createGroup("Look");
    private final SettingGroup sgColor = settings.createGroup("Colors");
    private final SettingGroup sgAnim = settings.createGroup("Animation");
    private final SettingGroup sgFit = settings.createGroup("Position");

    // ---- hands
    private final Setting<Boolean> mainHand = sgHands.add(new BoolSetting.Builder().name("main-hand")
        .description("Glow around your main hand / the item in it.").defaultValue(true).build());
    private final Setting<Boolean> offHand = sgHands.add(new BoolSetting.Builder().name("off-hand")
        .description("Glow around the item in your off hand.").defaultValue(true).build());
    private final Setting<Boolean> emptyHand = sgHands.add(new BoolSetting.Builder().name("empty-hand")
        .description("Also glow around your main hand when it is empty.").defaultValue(true).build());

    // ---- look
    private final Setting<Double> glowWidth = sgLook.add(new DoubleSetting.Builder().name("glow-width")
        .description("How far the glow reaches out (pixels).").defaultValue(44).min(2).sliderRange(5, 140).build());
    private final Setting<Integer> intensity = sgLook.add(new IntSetting.Builder().name("intensity")
        .description("Opacity of the brightest part of the glow.").defaultValue(190).range(0, 255).sliderRange(0, 255).build());
    private final Setting<Double> itemSize = sgLook.add(new DoubleSetting.Builder().name("item-size")
        .description("Size of the glow around a held item.").defaultValue(1.0).min(0.2).sliderRange(0.3, 3).build());
    private final Setting<Double> armSize = sgLook.add(new DoubleSetting.Builder().name("empty-hand-size")
        .description("Size of the glow around an empty hand.").defaultValue(1.0).min(0.2).sliderRange(0.3, 3)
        .visible(emptyHand::get).build());

    // ---- colors
    private final Setting<ColorMode> colorMode = sgColor.add(new EnumSetting.Builder<ColorMode>().name("color-mode")
        .defaultValue(ColorMode.Static).build());
    private final Setting<SettingColor> color1 = sgColor.add(new ColorSetting.Builder().name("color")
        .defaultValue(new SettingColor(255, 255, 255, 255)).build());
    private final Setting<SettingColor> color2 = sgColor.add(new ColorSetting.Builder().name("color-2")
        .description("Second colour for Gradient.").defaultValue(new SettingColor(255, 196, 40, 255))
        .visible(() -> colorMode.get() == ColorMode.Gradient).build());
    private final Setting<Boolean> offHandOwnColor = sgColor.add(new BoolSetting.Builder().name("off-hand-own-color")
        .description("Use a different colour for the off hand.").defaultValue(false).build());
    private final Setting<SettingColor> offHandColor = sgColor.add(new ColorSetting.Builder().name("off-hand-color")
        .defaultValue(new SettingColor(255, 196, 40, 255)).visible(offHandOwnColor::get).build());

    // ---- animation
    private final Setting<Double> colorSpeed = sgAnim.add(new DoubleSetting.Builder().name("color-speed")
        .description("Speed of Rainbow / Gradient / Pulse.").defaultValue(0.6).min(0).sliderRange(0, 4).build());
    private final Setting<Boolean> breathe = sgAnim.add(new BoolSetting.Builder().name("breathe")
        .description("The glow slowly grows and shrinks.").defaultValue(false).build());
    private final Setting<Double> breatheAmount = sgAnim.add(new DoubleSetting.Builder().name("breathe-amount")
        .defaultValue(0.12).min(0).sliderRange(0, 0.4).visible(breathe::get).build());
    private final Setting<Boolean> fade = sgAnim.add(new BoolSetting.Builder().name("fade")
        .description("Fade in / out smoothly when a hand gets or loses an item.").defaultValue(true).build());

    // ---- position
    private final Setting<Integer> mainX = sgFit.add(new IntSetting.Builder().name("main-hand-x")
        .description("Move the main hand glow sideways (pixels).").defaultValue(0).sliderRange(-400, 400).build());
    private final Setting<Integer> mainY = sgFit.add(new IntSetting.Builder().name("main-hand-y")
        .description("Move the main hand glow up / down (pixels).").defaultValue(0).sliderRange(-400, 400).build());
    private final Setting<Integer> offX = sgFit.add(new IntSetting.Builder().name("off-hand-x")
        .defaultValue(0).sliderRange(-400, 400).build());
    private final Setting<Integer> offY = sgFit.add(new IntSetting.Builder().name("off-hand-y")
        .defaultValue(0).sliderRange(-400, 400).build());

    // smoothed visibility of each hand (0..1)
    private double mainVis, offVis;

    public HandGlow() {
        super(GoldClientAddon.CATEGORY, "hand-glow",
            "Customisable glow around your hand and the items in your main hand and off hand.");
    }

    @Override
    public void onActivate() {
        mainVis = 0;
        offVis = 0;
    }

    private static double clamp01(double v) {
        return Math.max(0, Math.min(1, v));
    }

    private SettingColor animated(SettingColor base, boolean allowMix, double time) {
        double t = time * colorSpeed.get();
        switch (colorMode.get()) {
            case Rainbow -> {
                int rgb = java.awt.Color.HSBtoRGB((float) (t % 1.0), 0.75f, 1f);
                return new SettingColor((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, 255);
            }
            case Gradient -> {
                if (!allowMix) return base;
                SettingColor b = color2.get();
                double f = clamp01(0.5 + 0.5 * Math.sin(t * Math.PI * 2));
                return new SettingColor((int) (base.r + (b.r - base.r) * f), (int) (base.g + (b.g - base.g) * f),
                    (int) (base.b + (b.b - base.b) * f), 255);
            }
            default -> {
                return base;
            }
        }
    }

    @EventHandler
    private void onRender2D(Render2DEvent event) {
        if (mc.player == null || mc.level == null) return;

        boolean visible = mc.gui.screen() == null && mc.options.getCameraType().isFirstPerson();
        ItemStack main = mc.player.getMainHandItem();
        ItemStack off = mc.player.getOffhandItem();

        boolean wantMain = visible && mainHand.get() && (!main.isEmpty() || emptyHand.get());
        boolean wantOff = visible && offHand.get() && !off.isEmpty();

        double dt = Math.min(event.frameTime, 0.1);
        double rate = fade.get() ? 7.0 : 1000.0;
        mainVis = approach(mainVis, wantMain ? 1 : 0, rate * dt);
        offVis = approach(offVis, wantOff ? 1 : 0, rate * dt);
        if (mainVis <= 0.005 && offVis <= 0.005) return;

        double w = mc.getWindow().getWidth();
        double h = mc.getWindow().getHeight();
        double time = System.nanoTime() / 1.0e9;
        double pulse = colorMode.get() == ColorMode.Pulse
            ? 0.35 + 0.65 * (0.5 + 0.5 * Math.sin(time * colorSpeed.get() * Math.PI * 2)) : 1.0;
        double grow = breathe.get() ? 1.0 + Math.sin(time * 2.2) * breatheAmount.get() : 1.0;
        double width = glowWidth.get() * (h / 1080.0) * 1.6 * grow;

        Renderer2D.COLOR.begin();

        if (mainVis > 0.005) {
            boolean item = !main.isEmpty();
            double a = h * (item ? 0.13 : 0.11) * (item ? itemSize.get() : armSize.get());
            double b = h * (item ? 0.13 : 0.20) * (item ? itemSize.get() : armSize.get());
            double cx = w * 0.80 + mainX.get() * (h / 1080.0), cy = h * (item ? 0.80 : 0.86) + mainY.get() * (h / 1080.0);
            halo(cx, cy, a, b, width, animated(color1.get(), true, time), (int) (intensity.get() * pulse * mainVis));
        }

        if (offVis > 0.005) {
            double a = h * 0.13 * itemSize.get(), b = h * 0.13 * itemSize.get();
            double cx = w * 0.20 + offX.get() * (h / 1080.0), cy = h * 0.80 + offY.get() * (h / 1080.0);
            SettingColor base = offHandOwnColor.get() ? offHandColor.get() : color1.get();
            halo(cx, cy, a, b, width, animated(base, !offHandOwnColor.get(), time), (int) (intensity.get() * pulse * offVis));
        }

        Renderer2D.COLOR.render();
    }

    private static double approach(double v, double target, double step) {
        return v < target ? Math.min(target, v + step) : Math.max(target, v - step);
    }

    /**
     * A feathered ring around an ellipse with half-axes a / b: fully transparent on the outside, brightest right
     * next to the ellipse and (if the ring does not reach the middle) clear inside, so it reads as a glow around
     * the hand instead of a blob on top of it.
     */
    private static void halo(double cx, double cy, double a, double b, double g, SettingColor c, int peak) {
        peak = Math.max(0, Math.min(255, peak));
        if (peak <= 0) return;
        double ao = a + g, bo = b + g;
        double step = Math.max(1.5, bo / 70);
        Color clear = new Color(c.r, c.g, c.b, 0);
        Color full = new Color(c.r, c.g, c.b, peak);

        for (double dy = -bo; dy < bo; dy += step) {
            double my = dy + step / 2;
            double ny = my / bo;
            double xo = ao * Math.sqrt(Math.max(0, 1 - ny * ny));
            if (xo < 0.5) continue;
            double y = cy + dy;

            double xi = 0;
            if (Math.abs(my) < b) xi = a * Math.sqrt(Math.max(0, 1 - (my / b) * (my / b)));

            if (xi > 0.5) {
                Renderer2D.COLOR.quad(cx - xo, y, xo - xi, step, clear, full, full, clear);   // left side, fades outwards
                Renderer2D.COLOR.quad(cx + xi, y, xo - xi, step, full, clear, clear, full);   // right side
            } else {
                // top / bottom cap: fades with the distance above / below the ellipse
                double f = clamp01(1 - (Math.abs(my) - b) / g);
                Renderer2D.COLOR.quad(cx - xo, y, xo * 2, step, new Color(c.r, c.g, c.b, (int) (peak * f * f)));
            }
        }
    }

    @Override
    public String getInfoString() {
        return colorMode.get().name();
    }
}
