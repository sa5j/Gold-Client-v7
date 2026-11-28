package com.gold.client.modules;

import com.gold.client.GoldClientAddon;
import meteordevelopment.meteorclient.mixininterface.IOptionInstance;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.render.CameraTweaks;
import meteordevelopment.meteorclient.systems.modules.render.FreeLook;

/**
 * Better Freelook: Meteor's Freelook plus a camera that clips through blocks, a camera distance and a custom FOV,
 * all in one switch. It turns on Freelook and Camera Tweaks for you and puts everything back when you turn it off.
 */
public class BetterFreelook extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();

    private final Setting<FreeLook.Mode> mode = sg.add(new EnumSetting.Builder<FreeLook.Mode>()
        .name("mode").description("Camera = look around in first person. Player = third person, orbit your player.")
        .defaultValue(FreeLook.Mode.Player).onChanged(v -> apply()).build());

    private final Setting<Boolean> seeThrough = sg.add(new BoolSetting.Builder()
        .name("see-through-blocks").description("The third person camera passes through blocks instead of bumping into them.")
        .defaultValue(true).onChanged(v -> apply()).build());

    private final Setting<Double> distance = sg.add(new DoubleSetting.Builder()
        .name("camera-distance").description("How far behind you the third person camera sits.")
        .defaultValue(6).min(1).sliderRange(1, 30).onChanged(v -> apply()).build());

    private final Setting<Boolean> changeFov = sg.add(new BoolSetting.Builder()
        .name("change-fov").description("Use your own field of view while this is on.")
        .defaultValue(true).onChanged(v -> apply()).build());

    private final Setting<Integer> fov = sg.add(new IntSetting.Builder()
        .name("fov").description("Field of view.").defaultValue(100).min(30).sliderRange(30, 160)
        .visible(changeFov::get).onChanged(v -> apply()).build());

    private FreeLook.Mode savedMode;
    private boolean savedClip, enabledFreeLook, enabledTweaks;
    private double savedDistance;
    private int savedFov;

    public BetterFreelook() {
        super(GoldClientAddon.CATEGORY, "better-freelook",
            "Look around freely, through blocks, with your own FOV.");
    }

    @Override
    public void onActivate() {
        FreeLook fl = Modules.get().get(FreeLook.class);
        savedMode = fl.mode.get();
        fl.mode.set(mode.get());
        enabledFreeLook = !fl.isActive();
        if (enabledFreeLook) fl.enable();

        CameraTweaks ct = Modules.get().get(CameraTweaks.class);
        Setting<Boolean> clip = ct.settings.get("clip", Boolean.class);
        Setting<Double> dist = ct.settings.get("camera-distance", Double.class);
        if (clip != null) savedClip = clip.get();
        if (dist != null) savedDistance = dist.get();
        enabledTweaks = !ct.isActive();
        if (enabledTweaks) ct.enable();

        savedFov = mc.options.fov().get();
        apply();
    }

    @Override
    public void onDeactivate() {
        FreeLook fl = Modules.get().get(FreeLook.class);
        if (savedMode != null) fl.mode.set(savedMode);
        if (enabledFreeLook && fl.isActive()) fl.disable();

        CameraTweaks ct = Modules.get().get(CameraTweaks.class);
        Setting<Boolean> clip = ct.settings.get("clip", Boolean.class);
        Setting<Double> dist = ct.settings.get("camera-distance", Double.class);
        if (clip != null) clip.set(savedClip);
        if (dist != null) dist.set(savedDistance);
        if (enabledTweaks && ct.isActive()) ct.disable();

        setFov(savedFov);
        enabledFreeLook = false;
        enabledTweaks = false;
    }

    private void apply() {
        if (!isActive()) return;
        Modules.get().get(FreeLook.class).mode.set(mode.get());

        CameraTweaks ct = Modules.get().get(CameraTweaks.class);
        Setting<Boolean> clip = ct.settings.get("clip", Boolean.class);
        Setting<Double> dist = ct.settings.get("camera-distance", Double.class);
        if (clip != null) clip.set(seeThrough.get());
        if (dist != null) dist.set(distance.get());

        setFov(changeFov.get() ? fov.get() : savedFov);
    }

    private void setFov(int value) {
        if (mc.options == null) return;
        ((IOptionInstance) (Object) mc.options.fov()).meteor$set(value);
    }
}
