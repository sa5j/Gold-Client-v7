package com.gold.client.modules;

import com.gold.client.GoldClientAddon;
import meteordevelopment.meteorclient.events.entity.player.StartBreakingBlockEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.render.Freecam;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;

/**
 * Better Freecam: Meteor's Freecam, but your real body is the one that has to reach.
 *
 * While the camera is flying around, blocks your player cannot reach are never broken (the click is cancelled),
 * and blocks your player can reach are broken as normal. You can also keep digging straight down under your feet.
 */
public class BetterFreecam extends Module {
    private final SettingGroup sg = settings.getDefaultGroup();

    private final Setting<Boolean> blockFar = sg.add(new BoolSetting.Builder()
        .name("block-out-of-reach")
        .description("Do not break blocks that your real player cannot reach. Blocks within reach still break.")
        .defaultValue(true).build());

    private final Setting<Double> reachMargin = sg.add(new DoubleSetting.Builder()
        .name("reach-margin")
        .description("Extra blocks of tolerance on top of your real reach. 0 = exactly your reach.")
        .defaultValue(0).min(0).sliderRange(0, 2).visible(blockFar::get).build());

    private final Setting<Boolean> digDown = sg.add(new BoolSetting.Builder()
        .name("dig-down").description("Mine the block under your feet while in freecam.").defaultValue(true).build());

    private final Setting<Boolean> onlyWhileClicking = sg.add(new BoolSetting.Builder()
        .name("only-while-clicking").description("Only dig while you hold left click. Off = dig continuously.")
        .defaultValue(true).visible(digDown::get).build());

    private final Setting<Boolean> swing = sg.add(new BoolSetting.Builder()
        .name("swing").description("Swing your arm when digging down.").defaultValue(true).visible(digDown::get).build());

    private final Setting<Integer> stopAtY = sg.add(new IntSetting.Builder()
        .name("stop-at-y").description("Stop digging down when you reach this height (protects you from the void and lava lakes).")
        .defaultValue(-58).range(-64, 320).sliderRange(-64, 100).visible(digDown::get).build());

    private boolean enabledFreecam;

    public BetterFreecam() {
        super(GoldClientAddon.CATEGORY, "better-freecam",
            "Freecam where only blocks your real player can reach get broken.");
    }

    @Override
    public void onActivate() {
        Freecam fc = Modules.get().get(Freecam.class);
        enabledFreecam = !fc.isActive();
        if (enabledFreecam) fc.enable();
    }

    @Override
    public void onDeactivate() {
        Freecam fc = Modules.get().get(Freecam.class);
        if (enabledFreecam && fc.isActive()) fc.disable();
        enabledFreecam = false;
    }

    /** True when the block is within what the real player can reach from the real eye position. */
    private boolean inReach(BlockPos pos) {
        if (mc.player == null) return false;
        double range = mc.player.blockInteractionRange() + reachMargin.get();
        return new AABB(pos).distanceToSqr(mc.player.getEyePosition()) <= range * range;
    }

    @EventHandler
    private void onStartBreaking(StartBreakingBlockEvent event) {
        if (!blockFar.get() || mc.player == null) return;
        if (!Modules.get().get(Freecam.class).isActive()) return;
        if (!inReach(event.blockPos)) event.cancel();
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        // Freecam switches itself off on damage or death: follow it.
        if (!Modules.get().get(Freecam.class).isActive()) {
            toggle();
            return;
        }

        if (!digDown.get() || mc.player == null || mc.level == null) return;
        if (onlyWhileClicking.get() && !mc.options.keyAttack.isDown()) return;
        if (mc.player.getY() <= stopAtY.get()) return;

        BlockPos below = mc.player.blockPosition().below();
        if (mc.level.getBlockState(below).isAir()) return;
        if (!inReach(below)) return;
        BlockUtils.breakBlock(below, swing.get());
    }
}
