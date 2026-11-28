package com.gold.client.modules;

import com.gold.client.GoldClientAddon;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;

/**
 * Block Outline: replaces the thin vanilla outline of the block you look at with a fully customisable one
 * (full wireframe, corner brackets, fill, glow, rainbow / gradient / pulse animation, grow-in animation,
 * and spinning rings on the face you are pointing at).
 */
public class BlockOutline extends Module {
    public enum Style { Full, Corners, Both }
    public enum ColorMode { Static, Rainbow, Gradient, Pulse }

    private final SettingGroup sgShape = settings.getDefaultGroup();
    private final SettingGroup sgColor = settings.createGroup("Colors");
    private final SettingGroup sgAnim = settings.createGroup("Animation");
    private final SettingGroup sgRing = settings.createGroup("Face Rings");

    // ---- shape
    private final Setting<Style> style = sgShape.add(new EnumSetting.Builder<Style>().name("style")
        .description("Full = whole wireframe, Corners = brackets in each corner, Both = both.").defaultValue(Style.Full).build());
    private final Setting<ShapeMode> shapeMode = sgShape.add(new EnumSetting.Builder<ShapeMode>().name("shape-mode")
        .description("Lines, Sides (fill) or Both.").defaultValue(ShapeMode.Both).build());
    private final Setting<Double> expand = sgShape.add(new DoubleSetting.Builder().name("expand")
        .description("Grow the outline outwards (blocks).").defaultValue(0.002).sliderRange(-0.1, 0.2).build());
    private final Setting<Integer> thickness = sgShape.add(new IntSetting.Builder().name("thickness")
        .description("Stacks several lines next to each other to look thicker.").defaultValue(1).min(1).sliderRange(1, 6).build());
    private final Setting<Double> thicknessGap = sgShape.add(new DoubleSetting.Builder().name("thickness-gap")
        .defaultValue(0.004).min(0.0005).sliderRange(0.001, 0.02).build());
    private final Setting<Double> cornerLength = sgShape.add(new DoubleSetting.Builder().name("corner-length")
        .description("Length of each bracket arm (blocks).").defaultValue(0.28).min(0.02).sliderRange(0.05, 0.5).build());
    private final Setting<Boolean> glow = sgShape.add(new BoolSetting.Builder().name("glow")
        .description("A second, faint, larger outline around the first.").defaultValue(true).build());
    private final Setting<Double> glowSize = sgShape.add(new DoubleSetting.Builder().name("glow-size")
        .defaultValue(0.03).min(0.005).sliderRange(0.01, 0.2).visible(glow::get).build());
    private final Setting<Boolean> hideVanilla = sgShape.add(new BoolSetting.Builder().name("hide-vanilla-outline")
        .description("Turns on Meteor's Block Selection module with invisible colours so the vanilla outline disappears.")
        .defaultValue(true).build());

    // ---- colors
    private final Setting<ColorMode> colorMode = sgColor.add(new EnumSetting.Builder<ColorMode>().name("color-mode")
        .defaultValue(ColorMode.Gradient).build());
    private final Setting<SettingColor> lineColor = sgColor.add(new ColorSetting.Builder().name("line-color")
        .defaultValue(new SettingColor(255, 200, 40, 255)).build());
    private final Setting<SettingColor> lineColor2 = sgColor.add(new ColorSetting.Builder().name("line-color-2")
        .description("Second colour for Gradient / Pulse.").defaultValue(new SettingColor(255, 110, 20, 255)).build());
    private final Setting<SettingColor> fillColor = sgColor.add(new ColorSetting.Builder().name("fill-color")
        .defaultValue(new SettingColor(255, 190, 40, 45)).build());
    private final Setting<Boolean> fillFollowsLine = sgColor.add(new BoolSetting.Builder().name("fill-follows-line")
        .description("Fill uses the animated line colour (with the fill alpha).").defaultValue(true).build());
    private final Setting<Integer> lineAlpha = sgColor.add(new IntSetting.Builder().name("line-opacity")
        .defaultValue(255).range(0, 255).sliderRange(0, 255).build());

    // ---- animation
    private final Setting<Double> colorSpeed = sgAnim.add(new DoubleSetting.Builder().name("color-speed")
        .description("Speed of Rainbow / Gradient / Pulse.").defaultValue(0.6).min(0).sliderRange(0, 4).build());
    private final Setting<Boolean> grow = sgAnim.add(new BoolSetting.Builder().name("grow-in")
        .description("The outline grows from the block centre when you look at a new block.").defaultValue(true).build());
    private final Setting<Integer> growMs = sgAnim.add(new IntSetting.Builder().name("grow-time-ms")
        .defaultValue(140).min(20).sliderRange(40, 600).visible(grow::get).build());
    private final Setting<Boolean> breathe = sgAnim.add(new BoolSetting.Builder().name("breathe")
        .description("The outline slowly breathes in and out.").defaultValue(false).build());
    private final Setting<Double> breatheAmount = sgAnim.add(new DoubleSetting.Builder().name("breathe-amount")
        .defaultValue(0.02).min(0).sliderRange(0, 0.08).visible(breathe::get).build());

    // ---- face rings
    private final Setting<Boolean> rings = sgRing.add(new BoolSetting.Builder().name("face-rings")
        .description("Two spinning rings on the face you are pointing at.").defaultValue(false).build());
    private final Setting<Double> ringSize = sgRing.add(new DoubleSetting.Builder().name("ring-size")
        .defaultValue(0.32).min(0.05).sliderRange(0.1, 0.5).visible(rings::get).build());
    private final Setting<Double> ringSpeed = sgRing.add(new DoubleSetting.Builder().name("ring-speed")
        .defaultValue(1.4).sliderRange(-6, 6).visible(rings::get).build());
    private final Setting<SettingColor> ringColor1 = sgRing.add(new ColorSetting.Builder().name("ring-color-1")
        .defaultValue(new SettingColor(255, 80, 140, 255)).visible(rings::get).build());
    private final Setting<SettingColor> ringColor2 = sgRing.add(new ColorSetting.Builder().name("ring-color-2")
        .defaultValue(new SettingColor(80, 230, 255, 255)).visible(rings::get).build());

    private BlockPos lastPos;
    private long changedAt;
    private final List<int[]> blockSelBackup = new ArrayList<>();
    private final List<SettingColor> blockSelColors = new ArrayList<>();
    private boolean enabledBlockSelection;

    public BlockOutline() {
        super(GoldClientAddon.CATEGORY, "block-outline", "Fully customisable animated outline for the block you look at.");
    }

    // ---------------------------------------------------------------- vanilla outline

    @Override
    public void onActivate() {
        lastPos = null;
        if (!hideVanilla.get()) return;
        Module bs = Modules.get().get("block-selection");
        if (bs == null) return;
        for (SettingGroup g : bs.settings) {
            for (Setting<?> s : g) {
                if (s.get() instanceof SettingColor c) {
                    blockSelColors.add(c);
                    blockSelBackup.add(new int[]{c.r, c.g, c.b, c.a});
                    c.a = 0;
                }
            }
        }
        if (!bs.isActive()) {
            bs.toggle();
            enabledBlockSelection = true;
        }
    }

    @Override
    public void onDeactivate() {
        for (int i = 0; i < blockSelColors.size(); i++) {
            SettingColor c = blockSelColors.get(i);
            int[] o = blockSelBackup.get(i);
            c.r = o[0]; c.g = o[1]; c.b = o[2]; c.a = o[3];
        }
        blockSelColors.clear();
        blockSelBackup.clear();
        if (enabledBlockSelection) {
            Module bs = Modules.get().get("block-selection");
            if (bs != null && bs.isActive()) bs.toggle();
            enabledBlockSelection = false;
        }
    }

    // ---------------------------------------------------------------- colour helpers

    private static float clamp01(double v) { return (float) Math.max(0, Math.min(1, v)); }

    private SettingColor animated(double time) {
        SettingColor a = lineColor.get(), b = lineColor2.get();
        double t = time * colorSpeed.get();
        switch (colorMode.get()) {
            case Rainbow -> {
                int rgb = java.awt.Color.HSBtoRGB((float) (t % 1.0), 0.85f, 1f);
                return new SettingColor((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, lineAlpha.get());
            }
            case Gradient -> {
                float f = clamp01(0.5 + 0.5 * Math.sin(t * Math.PI * 2));
                return new SettingColor((int) (a.r + (b.r - a.r) * f), (int) (a.g + (b.g - a.g) * f),
                    (int) (a.b + (b.b - a.b) * f), lineAlpha.get());
            }
            case Pulse -> {
                float f = clamp01(0.5 + 0.5 * Math.sin(t * Math.PI * 2));
                return new SettingColor(a.r, a.g, a.b, (int) (lineAlpha.get() * (0.25 + 0.75 * f)));
            }
            default -> {
                return new SettingColor(a.r, a.g, a.b, lineAlpha.get());
            }
        }
    }

    // ---------------------------------------------------------------- rendering

    @EventHandler
    private void onRender3D(Render3DEvent event) {
        if (mc.level == null || mc.player == null) return;
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            lastPos = null;
            return;
        }

        BlockPos pos = hit.getBlockPos();
        BlockState state = mc.level.getBlockState(pos);
        if (state.isAir()) return;

        long now = System.currentTimeMillis();
        if (!pos.equals(lastPos)) {
            lastPos = pos.immutable();
            changedAt = now;
        }
        double time = now / 1000.0;

        // scale factor for the grow-in animation (ease-out)
        double sc = 1;
        if (grow.get()) {
            double p = Math.min(1, (now - changedAt) / (double) growMs.get());
            sc = 1 - Math.pow(1 - p, 3);
        }
        double breatheOff = breathe.get() ? Math.sin(time * 2.2) * breatheAmount.get() : 0;

        SettingColor line = animated(time);
        SettingColor side = fillFollowsLine.get()
            ? new SettingColor(line.r, line.g, line.b, fillColor.get().a)
            : fillColor.get();

        VoxelShape shape = state.getShape(mc.level, pos);
        List<AABB> boxes = shape.isEmpty() ? List.of(new AABB(0, 0, 0, 1, 1, 1)) : shape.toAabbs();

        for (AABB bb : boxes) {
            double x1 = pos.getX() + bb.minX, y1 = pos.getY() + bb.minY, z1 = pos.getZ() + bb.minZ;
            double x2 = pos.getX() + bb.maxX, y2 = pos.getY() + bb.maxY, z2 = pos.getZ() + bb.maxZ;
            double cx = (x1 + x2) / 2, cy = (y1 + y2) / 2, cz = (z1 + z2) / 2;
            double hx = (x2 - x1) / 2 * sc, hy = (y2 - y1) / 2 * sc, hz = (z2 - z1) / 2 * sc;
            double e = expand.get() + breatheOff;

            if (glow.get()) {
                double g = e + glowSize.get();
                SettingColor gl = new SettingColor(line.r, line.g, line.b, Math.max(0, line.a / 5));
                event.renderer.box(cx - hx - g, cy - hy - g, cz - hz - g, cx + hx + g, cy + hy + g, cz + hz + g,
                    gl, gl, ShapeMode.Lines, 0);
            }

            for (int i = 0; i < thickness.get(); i++) {
                double o = e + i * thicknessGap.get();
                double ax = cx - hx - o, ay = cy - hy - o, az = cz - hz - o;
                double bx = cx + hx + o, by = cy + hy + o, bz = cz + hz + o;

                if (style.get() != Style.Corners) {
                    ShapeMode m = i == 0 ? shapeMode.get() : ShapeMode.Lines;
                    if (shapeMode.get() != ShapeMode.Sides || i == 0) {
                        event.renderer.box(ax, ay, az, bx, by, bz, side, line, m, 0);
                    }
                }
                if (style.get() != Style.Full) corners(event, ax, ay, az, bx, by, bz, line);
            }
        }

        if (rings.get()) renderRings(event, hit, time);
    }

    private void corners(Render3DEvent event, double x1, double y1, double z1, double x2, double y2, double z2, SettingColor c) {
        double lx = Math.min(cornerLength.get(), (x2 - x1) / 2), ly = Math.min(cornerLength.get(), (y2 - y1) / 2),
            lz = Math.min(cornerLength.get(), (z2 - z1) / 2);
        for (int ix = 0; ix < 2; ix++) {
            for (int iy = 0; iy < 2; iy++) {
                for (int iz = 0; iz < 2; iz++) {
                    double px = ix == 0 ? x1 : x2, py = iy == 0 ? y1 : y2, pz = iz == 0 ? z1 : z2;
                    double dx = ix == 0 ? lx : -lx, dy = iy == 0 ? ly : -ly, dz = iz == 0 ? lz : -lz;
                    event.renderer.line(px, py, pz, px + dx, py, pz, c);
                    event.renderer.line(px, py, pz, px, py + dy, pz, c);
                    event.renderer.line(px, py, pz, px, py, pz + dz, c);
                }
            }
        }
    }

    private void renderRings(Render3DEvent event, BlockHitResult hit, double time) {
        Direction dir = hit.getDirection();
        double px = hit.getLocation().x, py = hit.getLocation().y, pz = hit.getLocation().z;
        double off = 0.004;
        px += dir.getStepX() * off; py += dir.getStepY() * off; pz += dir.getStepZ() * off;

        // two orthogonal axes spanning the face plane
        double ux, uy, uz, vx, vy, vz;
        switch (dir.getAxis()) {
            case X -> { ux = 0; uy = 1; uz = 0; vx = 0; vy = 0; vz = 1; }
            case Y -> { ux = 1; uy = 0; uz = 0; vx = 0; vy = 0; vz = 1; }
            default -> { ux = 1; uy = 0; uz = 0; vx = 0; vy = 1; vz = 0; }
        }

        double spin = time * ringSpeed.get();
        drawArcRing(event, px, py, pz, ux, uy, uz, vx, vy, vz, ringSize.get(), spin, ringColor1.get());
        drawArcRing(event, px, py, pz, ux, uy, uz, vx, vy, vz, ringSize.get() * 0.65, -spin * 1.3, ringColor2.get());
    }

    /** Four rotating arcs forming a broken ring. */
    private void drawArcRing(Render3DEvent event, double px, double py, double pz,
                             double ux, double uy, double uz, double vx, double vy, double vz,
                             double r, double spin, SettingColor c) {
        int segs = 40;
        for (int i = 0; i < segs; i++) {
            if (i % 10 >= 7) continue; // gaps
            double a0 = spin + i * Math.PI * 2 / segs, a1 = spin + (i + 1) * Math.PI * 2 / segs;
            double c0 = Math.cos(a0) * r, s0 = Math.sin(a0) * r, c1 = Math.cos(a1) * r, s1 = Math.sin(a1) * r;
            event.renderer.line(
                px + ux * c0 + vx * s0, py + uy * c0 + vy * s0, pz + uz * c0 + vz * s0,
                px + ux * c1 + vx * s1, py + uy * c1 + vy * s1, pz + uz * c1 + vz * s1, c);
        }
    }

    @Override
    public String getInfoString() {
        return style.get().name();
    }
}
