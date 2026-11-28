package com.gold.client.hud;

import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.gui.WidgetScreen;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.hud.Hud;
import meteordevelopment.meteorclient.systems.hud.HudElement;
import meteordevelopment.meteorclient.systems.hud.HudElementInfo;
import meteordevelopment.meteorclient.systems.hud.HudRenderer;

/**
 * The blocky yellow "GOLD CLiENT" logo (see {@link GoldLogo}) with a gold glint that sweeps across it and a
 * pop-in animation that plays when the element first shows up and every time a Meteor GUI / HUD editor screen opens.
 * Add it from the HUD editor and drag it where you want it.
 */
public class GoldTextHud extends HudElement {
    public static final HudElementInfo<GoldTextHud> INFO =
        new HudElementInfo<>(Hud.GROUP, "gold-addon-text", "Shows the blocky 'GOLD CLiENT' logo with a gold glint.", GoldTextHud::new);

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Double> scale = sgGeneral.add(new DoubleSetting.Builder()
        .name("scale").description("Size of the logo.").defaultValue(1.0).min(0.2).sliderRange(0.3, 4).build());

    private final Setting<Boolean> glint = sgGeneral.add(new BoolSetting.Builder()
        .name("glint").description("Gold glint sweeping across the letters.").defaultValue(true).build());

    private final Setting<Boolean> glow = sgGeneral.add(new BoolSetting.Builder()
        .name("glow").description("Soft gold glow behind the letters.").defaultValue(true).build());

    private final Setting<Boolean> popIn = sgGeneral.add(new BoolSetting.Builder()
        .name("pop-in").description("Letters pop up one after another when the HUD editor / GUI opens.").defaultValue(true).build());

    private long startedAt = -1;
    private boolean wasOpen;

    public GoldTextHud() {
        super(INFO);
    }

    @Override
    public void render(HudRenderer renderer) {
        long now = System.nanoTime();
        boolean open = MeteorClient.mc.gui.screen() instanceof WidgetScreen;
        if (startedAt < 0 || (open && !wasOpen)) startedAt = now;
        wasOpen = open;

        double height = 18 * scale.get();
        setSize(GoldLogo.width(height), height);

        double time = now / 1.0e9;
        double ms = (now - startedAt) / 1.0e6;
        GoldLogo.draw((qx, qy, qw, qh, c) -> renderer.quad(qx, qy, qw, qh, c),
            x, y, height, 1.0, time, glint.get(), glow.get(), popIn.get() ? ms : -1);
    }
}
