package com.gold.client.modules;

import com.gold.client.GoldClientAddon;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.utils.render.RenderUtils;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Custom Sky: an animated sky drawn on top of the vanilla one (twinkling stars, a galaxy band, drifting nebula /
 * clouds, aurora curtains, shooting stars). Themes fill in all colours and amounts, every value can still be edited
 * afterwards. If Meteor's Ambience module is present, its sky colour is driven too so the background changes colour.
 */
public class CustomSky extends Module {
    public enum Theme { Gold, Galaxy, NormalSky, NightSky, Custom }

    private static final class Shooter {
        double x, y, z, vx, vy, vz, life;
    }

    private final SettingGroup sgSky = settings.getDefaultGroup();
    private final SettingGroup sgStars = settings.createGroup("Stars");
    private final SettingGroup sgBand = settings.createGroup("Galaxy Band");
    private final SettingGroup sgNebula = settings.createGroup("Nebula / Clouds");
    private final SettingGroup sgAurora = settings.createGroup("Aurora");
    private final SettingGroup sgShoot = settings.createGroup("Shooting Stars");

    // ---- general
    private final Setting<Theme> theme = sgSky.add(new EnumSetting.Builder<Theme>().name("theme")
        .description("Loads a preset into all settings below. Change any setting afterwards to customise it.")
        .defaultValue(Theme.Gold).onChanged(this::applyTheme).build());
    private final Setting<Integer> radius = sgSky.add(new IntSetting.Builder().name("radius")
        .description("Distance of the sky from you in blocks. Keep it below your render distance.")
        .defaultValue(96).min(32).sliderRange(48, 256).build());
    private final Setting<Double> minElevation = sgSky.add(new DoubleSetting.Builder().name("min-elevation")
        .description("Hide everything below this angle above the horizon (degrees). Stops the sky drawing over far terrain.")
        .defaultValue(4).sliderRange(-10, 45).build());
    private final Setting<Boolean> needSky = sgSky.add(new BoolSetting.Builder().name("only-with-sky-view")
        .description("Do not draw while you are underground / under a roof.").defaultValue(true).build());
    private final Setting<Double> speed = sgSky.add(new DoubleSetting.Builder().name("global-speed")
        .description("Multiplier for every animation.").defaultValue(1).min(0).sliderRange(0, 5).build());
    private final Setting<Integer> seed = sgSky.add(new IntSetting.Builder().name("seed")
        .description("Changes the random layout of stars and nebula.").defaultValue(67).sliderRange(0, 1000)
        .onChanged(v -> dirty = true).build());

    private final Setting<Boolean> ambience = sgSky.add(new BoolSetting.Builder().name("background-color")
        .description("Also colours the vanilla sky background (uses Meteor's Ambience module).").defaultValue(true).build());
    private final Setting<SettingColor> skyColor1 = sgSky.add(new ColorSetting.Builder().name("background-color-1")
        .defaultValue(new SettingColor(70, 45, 5, 255)).build());
    private final Setting<SettingColor> skyColor2 = sgSky.add(new ColorSetting.Builder().name("background-color-2")
        .description("The background slowly fades between colour 1 and 2.").defaultValue(new SettingColor(120, 75, 10, 255)).build());
    private final Setting<Double> cycleSpeed = sgSky.add(new DoubleSetting.Builder().name("background-cycle-speed")
        .description("0 = static colour 1.").defaultValue(0.15).min(0).sliderRange(0, 2).build());

    // ---- stars
    private final Setting<Boolean> stars = sgStars.add(new BoolSetting.Builder().name("stars").defaultValue(true).build());
    private final Setting<Integer> starCount = sgStars.add(new IntSetting.Builder().name("star-count")
        .defaultValue(900).min(0).sliderRange(0, 2500).onChanged(v -> dirty = true).build());
    private final Setting<Double> starSize = sgStars.add(new DoubleSetting.Builder().name("star-size")
        .defaultValue(0.55).min(0.05).sliderRange(0.1, 3).build());
    private final Setting<SettingColor> starColor1 = sgStars.add(new ColorSetting.Builder().name("star-color-1")
        .defaultValue(new SettingColor(255, 235, 170, 255)).build());
    private final Setting<SettingColor> starColor2 = sgStars.add(new ColorSetting.Builder().name("star-color-2")
        .description("Each star gets a random mix between colour 1 and 2.").defaultValue(new SettingColor(255, 180, 40, 255)).build());
    private final Setting<Integer> starOpacity = sgStars.add(new IntSetting.Builder().name("star-opacity")
        .defaultValue(230).range(0, 255).sliderRange(0, 255).build());
    private final Setting<Double> twinkleSpeed = sgStars.add(new DoubleSetting.Builder().name("twinkle-speed")
        .defaultValue(1.6).min(0).sliderRange(0, 8).build());
    private final Setting<Double> twinkleDepth = sgStars.add(new DoubleSetting.Builder().name("twinkle-depth")
        .description("0 = steady, 1 = stars fully fade in and out.").defaultValue(0.6).range(0, 1).sliderRange(0, 1).build());
    private final Setting<Double> rotation = sgStars.add(new DoubleSetting.Builder().name("rotation-speed")
        .description("Degrees per second the whole star sphere turns.").defaultValue(0.8).sliderRange(-10, 10).build());

    // ---- galaxy band
    private final Setting<Boolean> band = sgBand.add(new BoolSetting.Builder().name("galaxy-band")
        .description("A dense band of stars like the Milky Way.").defaultValue(false)
        .onChanged(v -> dirty = true).build());
    private final Setting<Integer> bandStars = sgBand.add(new IntSetting.Builder().name("band-stars")
        .defaultValue(900).min(0).sliderRange(0, 2500).onChanged(v -> dirty = true).build());
    private final Setting<Double> bandWidth = sgBand.add(new DoubleSetting.Builder().name("band-width")
        .defaultValue(0.22).min(0.02).sliderRange(0.05, 0.8).onChanged(v -> dirty = true).build());
    private final Setting<Double> bandTilt = sgBand.add(new DoubleSetting.Builder().name("band-tilt")
        .description("Tilt of the band in degrees.").defaultValue(35).sliderRange(0, 90).onChanged(v -> dirty = true).build());

    // ---- nebula
    private final Setting<Boolean> nebula = sgNebula.add(new BoolSetting.Builder().name("nebula").defaultValue(true).build());
    private final Setting<Integer> nebulaClouds = sgNebula.add(new IntSetting.Builder().name("cloud-count")
        .defaultValue(7).min(0).sliderRange(0, 25).onChanged(v -> dirty = true).build());
    private final Setting<Integer> nebulaDensity = sgNebula.add(new IntSetting.Builder().name("particles-per-cloud")
        .defaultValue(70).min(5).sliderRange(10, 200).onChanged(v -> dirty = true).build());
    private final Setting<Double> nebulaSize = sgNebula.add(new DoubleSetting.Builder().name("particle-size")
        .defaultValue(4.5).min(0.5).sliderRange(1, 12).build());
    private final Setting<Double> nebulaSpread = sgNebula.add(new DoubleSetting.Builder().name("cloud-spread")
        .defaultValue(0.28).min(0.03).sliderRange(0.05, 0.8).onChanged(v -> dirty = true).build());
    private final Setting<Double> nebulaFlatten = sgNebula.add(new DoubleSetting.Builder().name("flatten")
        .description("1 = round puffs, lower = flat clouds.").defaultValue(1).range(0.1, 1).sliderRange(0.1, 1).build());
    private final Setting<SettingColor> nebulaColor1 = sgNebula.add(new ColorSetting.Builder().name("nebula-color-1")
        .defaultValue(new SettingColor(255, 190, 40, 255)).build());
    private final Setting<SettingColor> nebulaColor2 = sgNebula.add(new ColorSetting.Builder().name("nebula-color-2")
        .defaultValue(new SettingColor(255, 110, 20, 255)).build());
    private final Setting<Integer> nebulaOpacity = sgNebula.add(new IntSetting.Builder().name("nebula-opacity")
        .defaultValue(28).range(0, 255).sliderRange(0, 120).build());
    private final Setting<Double> nebulaDrift = sgNebula.add(new DoubleSetting.Builder().name("drift-speed")
        .defaultValue(0.35).min(0).sliderRange(0, 3).build());

    // ---- aurora
    private final Setting<Boolean> aurora = sgAurora.add(new BoolSetting.Builder().name("aurora").defaultValue(false).build());
    private final Setting<SettingColor> auroraColor1 = sgAurora.add(new ColorSetting.Builder().name("aurora-color-bottom")
        .defaultValue(new SettingColor(60, 255, 120, 255)).build());
    private final Setting<SettingColor> auroraColor2 = sgAurora.add(new ColorSetting.Builder().name("aurora-color-top")
        .defaultValue(new SettingColor(40, 200, 200, 255)).build());
    private final Setting<Integer> auroraWidth = sgAurora.add(new IntSetting.Builder().name("aurora-arc")
        .description("How wide the aurora spreads across the sky (degrees).").defaultValue(200).min(30).sliderRange(60, 360).build());
    private final Setting<Double> auroraHeight = sgAurora.add(new DoubleSetting.Builder().name("aurora-height")
        .description("Height of the curtains in degrees.").defaultValue(32).sliderRange(5, 70).build());
    private final Setting<Double> auroraBase = sgAurora.add(new DoubleSetting.Builder().name("aurora-base-elevation")
        .defaultValue(14).sliderRange(0, 50).build());
    private final Setting<Integer> auroraOpacity = sgAurora.add(new IntSetting.Builder().name("aurora-opacity")
        .defaultValue(150).range(0, 255).sliderRange(0, 255).build());
    private final Setting<Double> auroraSpeed = sgAurora.add(new DoubleSetting.Builder().name("aurora-speed")
        .defaultValue(0.6).min(0).sliderRange(0, 4).build());

    // ---- shooting stars
    private final Setting<Boolean> shooting = sgShoot.add(new BoolSetting.Builder().name("shooting-stars").defaultValue(true).build());
    private final Setting<Double> shootRate = sgShoot.add(new DoubleSetting.Builder().name("per-minute")
        .defaultValue(6).min(0).sliderRange(0, 60).build());
    private final Setting<SettingColor> shootColor = sgShoot.add(new ColorSetting.Builder().name("shooting-star-color")
        .defaultValue(new SettingColor(255, 230, 150, 255)).build());

    // ---- generated data
    private boolean dirty = true;
    private float[] sx, sy, sz, sTint, sPhase, sBright;
    private float[] nx, ny, nz, nTint, nPhase, nAlpha;
    private final List<Shooter> shooters = new ArrayList<>();
    private final Random live = new Random();
    private long lastNano;
    private double time;

    // ---- Ambience link
    private final List<SettingColor> ambienceColors = new ArrayList<>();
    private final List<int[]> ambienceBackup = new ArrayList<>();
    private final List<Setting<Boolean>> ambienceToggles = new ArrayList<>();
    private final List<Boolean> ambienceToggleBackup = new ArrayList<>();

    public CustomSky() {
        super(GoldClientAddon.CATEGORY, "custom-sky", "Animated custom sky with themes: Gold, Galaxy, Normal Sky, Night Sky, Custom.");
    }

    // ---------------------------------------------------------------- themes

    private static void col(Setting<SettingColor> s, int r, int g, int b) {
        SettingColor c = s.get();
        c.r = r; c.g = g; c.b = b;
    }

    private void applyTheme(Theme t) {
        switch (t) {
            case Gold -> {
                ambience.set(true);
                col(skyColor1, 70, 45, 5); col(skyColor2, 120, 75, 10); cycleSpeed.set(0.15);
                stars.set(true); starCount.set(900); starSize.set(0.55);
                col(starColor1, 255, 235, 170); col(starColor2, 255, 180, 40);
                starOpacity.set(230); twinkleSpeed.set(1.6); twinkleDepth.set(0.6); rotation.set(0.8);
                band.set(true); bandStars.set(700); bandWidth.set(0.2); bandTilt.set(35.0);
                nebula.set(true); nebulaClouds.set(7); nebulaDensity.set(70); nebulaSize.set(4.5); nebulaSpread.set(0.28);
                nebulaFlatten.set(1.0); col(nebulaColor1, 255, 190, 40); col(nebulaColor2, 255, 110, 20);
                nebulaOpacity.set(28); nebulaDrift.set(0.35);
                aurora.set(false);
                shooting.set(true); shootRate.set(6.0); col(shootColor, 255, 230, 150);
            }
            case Galaxy -> {
                ambience.set(true);
                col(skyColor1, 8, 4, 30); col(skyColor2, 25, 8, 60); cycleSpeed.set(0.1);
                stars.set(true); starCount.set(1200); starSize.set(0.5);
                col(starColor1, 255, 255, 255); col(starColor2, 150, 170, 255);
                starOpacity.set(230); twinkleSpeed.set(2.0); twinkleDepth.set(0.7); rotation.set(0.6);
                band.set(true); bandStars.set(1400); bandWidth.set(0.18); bandTilt.set(40.0);
                nebula.set(true); nebulaClouds.set(9); nebulaDensity.set(80); nebulaSize.set(5.0); nebulaSpread.set(0.3);
                nebulaFlatten.set(1.0); col(nebulaColor1, 150, 60, 255); col(nebulaColor2, 255, 60, 170);
                nebulaOpacity.set(30); nebulaDrift.set(0.3);
                aurora.set(false);
                shooting.set(true); shootRate.set(8.0); col(shootColor, 200, 180, 255);
            }
            case NormalSky -> {
                ambience.set(true);
                col(skyColor1, 110, 170, 255); col(skyColor2, 150, 200, 255); cycleSpeed.set(0.05);
                stars.set(false);
                band.set(false);
                nebula.set(true); nebulaClouds.set(10); nebulaDensity.set(45); nebulaSize.set(7.0); nebulaSpread.set(0.22);
                nebulaFlatten.set(0.3); col(nebulaColor1, 255, 255, 255); col(nebulaColor2, 225, 235, 250);
                nebulaOpacity.set(40); nebulaDrift.set(0.6);
                aurora.set(false);
                shooting.set(false);
            }
            case NightSky -> {
                ambience.set(true);
                col(skyColor1, 2, 4, 16); col(skyColor2, 6, 10, 30); cycleSpeed.set(0.08);
                stars.set(true); starCount.set(1500); starSize.set(0.4);
                col(starColor1, 255, 255, 255); col(starColor2, 190, 210, 255);
                starOpacity.set(235); twinkleSpeed.set(1.8); twinkleDepth.set(0.5); rotation.set(0.5);
                band.set(false);
                nebula.set(false);
                aurora.set(true); col(auroraColor1, 60, 255, 120); col(auroraColor2, 40, 200, 200);
                auroraWidth.set(200); auroraHeight.set(32.0); auroraBase.set(14.0); auroraOpacity.set(150); auroraSpeed.set(0.6);
                shooting.set(true); shootRate.set(5.0); col(shootColor, 255, 255, 255);
            }
            case Custom -> { }
        }
        dirty = true;
    }

    // ---------------------------------------------------------------- lifecycle

    @Override
    public void onActivate() {
        dirty = true;
        lastNano = 0;
        shooters.clear();
        linkAmbience();
    }

    @Override
    public void onDeactivate() {
        unlinkAmbience();
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (!ambience.get() || ambienceColors.isEmpty()) return;
        double t = cycleSpeed.get() <= 0 ? 0 : 0.5 + 0.5 * Math.sin(time * cycleSpeed.get());
        SettingColor a = skyColor1.get(), b = skyColor2.get();
        for (SettingColor c : ambienceColors) {
            c.r = (int) (a.r + (b.r - a.r) * t);
            c.g = (int) (a.g + (b.g - a.g) * t);
            c.b = (int) (a.b + (b.b - a.b) * t);
            c.a = 255;
        }
    }

    @SuppressWarnings("unchecked")
    private void linkAmbience() {
        ambienceColors.clear(); ambienceBackup.clear(); ambienceToggles.clear(); ambienceToggleBackup.clear();
        Module amb = Modules.get().get("ambience");
        if (amb == null) return;
        for (SettingGroup g : amb.settings) {
            for (Setting<?> s : g) {
                String n = s.name.toLowerCase();
                if (!n.contains("sky")) continue;
                Object v = s.get();
                if (v instanceof SettingColor c) {
                    ambienceColors.add(c);
                    ambienceBackup.add(new int[]{c.r, c.g, c.b, c.a});
                } else if (v instanceof Boolean bo) {
                    ambienceToggles.add((Setting<Boolean>) s);
                    ambienceToggleBackup.add(bo);
                    ((Setting<Boolean>) s).set(true);
                }
            }
        }
        if (ambience.get() && !amb.isActive()) amb.toggle();
    }

    private void unlinkAmbience() {
        for (int i = 0; i < ambienceColors.size(); i++) {
            SettingColor c = ambienceColors.get(i);
            int[] o = ambienceBackup.get(i);
            c.r = o[0]; c.g = o[1]; c.b = o[2]; c.a = o[3];
        }
        for (int i = 0; i < ambienceToggles.size(); i++) ambienceToggles.get(i).set(ambienceToggleBackup.get(i));
        ambienceColors.clear(); ambienceBackup.clear(); ambienceToggles.clear(); ambienceToggleBackup.clear();
    }

    // ---------------------------------------------------------------- generation

    private static void randomDir(Random r, float[] out) {
        double y = r.nextDouble() * 2 - 1;
        double a = r.nextDouble() * Math.PI * 2;
        double rr = Math.sqrt(1 - y * y);
        out[0] = (float) (Math.cos(a) * rr);
        out[1] = (float) y;
        out[2] = (float) (Math.sin(a) * rr);
    }

    private void generate() {
        dirty = false;
        Random r = new Random(seed.get());
        float[] d = new float[3];

        int total = starCount.get() + (band.get() ? bandStars.get() : 0);
        sx = new float[total]; sy = new float[total]; sz = new float[total];
        sTint = new float[total]; sPhase = new float[total]; sBright = new float[total];

        double tilt = Math.toRadians(bandTilt.get());
        for (int i = 0; i < total; i++) {
            if (i < starCount.get()) {
                randomDir(r, d);
            } else {
                // point on a great circle, thickened by a gaussian offset
                double th = r.nextDouble() * Math.PI * 2;
                double off = r.nextGaussian() * bandWidth.get() * 0.5;
                double bx = Math.cos(th), by = 0, bz = Math.sin(th);
                double ny = Math.sin(tilt), nz = Math.cos(tilt);
                // rotate circle around X axis by tilt, then push along its normal
                double cy = by * Math.cos(tilt) - bz * Math.sin(tilt);
                double cz = by * Math.sin(tilt) + bz * Math.cos(tilt);
                double px = bx + 0 * off, py = cy + ny * off, pz = cz + nz * off;
                double len = Math.sqrt(px * px + py * py + pz * pz);
                d[0] = (float) (px / len); d[1] = (float) (py / len); d[2] = (float) (pz / len);
            }
            sx[i] = d[0]; sy[i] = d[1]; sz[i] = d[2];
            sTint[i] = r.nextFloat();
            sPhase[i] = r.nextFloat() * 6.2831f;
            float b = r.nextFloat();
            sBright[i] = 0.35f + 0.65f * b * b;
        }

        int clouds = nebula.get() ? nebulaClouds.get() : 0;
        int per = nebulaDensity.get();
        int n = clouds * per;
        nx = new float[n]; ny = new float[n]; nz = new float[n];
        nTint = new float[n]; nPhase = new float[n]; nAlpha = new float[n];
        int k = 0;
        for (int c = 0; c < clouds; c++) {
            randomDir(r, d);
            // keep cloud centres mostly in the upper sky
            if (d[1] < 0.1f) d[1] = 0.1f + Math.abs(d[1]);
            float cl = (float) Math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]);
            float cx = d[0] / cl, cy = d[1] / cl, cz = d[2] / cl;
            float baseTint = r.nextFloat();
            for (int i = 0; i < per; i++, k++) {
                float px = cx + (float) r.nextGaussian() * nebulaSpread.get().floatValue();
                float py = cy + (float) r.nextGaussian() * nebulaSpread.get().floatValue() * 0.6f;
                float pz = cz + (float) r.nextGaussian() * nebulaSpread.get().floatValue();
                float len = (float) Math.sqrt(px * px + py * py + pz * pz);
                nx[k] = px / len; ny[k] = py / len; nz[k] = pz / len;
                nTint[k] = Math.max(0, Math.min(1, baseTint + (r.nextFloat() - 0.5f) * 0.4f));
                nPhase[k] = r.nextFloat() * 6.2831f;
                nAlpha[k] = 0.4f + 0.6f * r.nextFloat();
            }
        }
    }

    // ---------------------------------------------------------------- rendering helpers

    private static SettingColor mix(SettingColor a, SettingColor b, float t, int alpha) {
        return new SettingColor(
            (int) (a.r + (b.r - a.r) * t), (int) (a.g + (b.g - a.g) * t), (int) (a.b + (b.b - a.b) * t),
            Math.max(0, Math.min(255, alpha)));
    }

    @EventHandler
    private void onRender3D(Render3DEvent event) {
        if (mc.level == null || mc.player == null || RenderUtils.center == null) return;

        long now = System.nanoTime();
        double dt = lastNano == 0 ? 0 : Math.min(0.1, (now - lastNano) / 1e9);
        lastNano = now;
        time += dt * speed.get();
        if (dirty || sx == null) generate();

        double cx = RenderUtils.center.x, cy = RenderUtils.center.y, cz = RenderUtils.center.z;
        if (needSky.get() && !mc.level.canSeeSky(BlockPos.containing(cx, cy, cz))) return;

        double R = radius.get();
        double minSin = Math.sin(Math.toRadians(minElevation.get()));
        double ang = Math.toRadians(rotation.get()) * time;
        double ca = Math.cos(ang), sa = Math.sin(ang);
        double tl = Math.toRadians(22), ct = Math.cos(tl), st = Math.sin(tl);
        double scale = R / 96.0;

        // ---- nebula / clouds (drawn first so stars sit on top)
        if (nebula.get() && nx != null) {
            double half = nebulaSize.get() * scale;
            double halfY = half * nebulaFlatten.get();
            double drift = nebulaDrift.get() * time;
            for (int i = 0; i < nx.length; i++) {
                double dx = nx[i] + 0.04 * Math.sin(drift + nPhase[i]);
                double dy = ny[i] + 0.02 * Math.cos(drift * 0.8 + nPhase[i]);
                double dz = nz[i] + 0.04 * Math.cos(drift + nPhase[i] * 1.3);
                double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
                dx /= len; dy /= len; dz /= len;
                double rx = dx * ca + dz * sa, rz = -dx * sa + dz * ca;
                double ry = dy * ct - rz * st; rz = dy * st + rz * ct;
                if (ry < minSin) continue;
                double pulse = 0.75 + 0.25 * Math.sin(time * 0.6 + nPhase[i]);
                int a = (int) (nebulaOpacity.get() * nAlpha[i] * pulse);
                if (a <= 0) continue;
                SettingColor c = mix(nebulaColor1.get(), nebulaColor2.get(), nTint[i], a);
                double x = cx + rx * R, y = cy + ry * R, z = cz + rz * R;
                event.renderer.box(x - half, y - halfY, z - half, x + half, y + halfY, z + half, c, c, ShapeMode.Sides, 0);
            }
        }

        // ---- stars
        if (stars.get() && sx != null) {
            double half = starSize.get() * 0.5 * scale;
            double tw = twinkleSpeed.get() * time, depth = twinkleDepth.get();
            for (int i = 0; i < sx.length; i++) {
                double dx = sx[i], dy = sy[i], dz = sz[i];
                double rx = dx * ca + dz * sa, rz = -dx * sa + dz * ca;
                double ry = dy * ct - rz * st; rz = dy * st + rz * ct;
                if (ry < minSin) continue;
                double f = 1 - depth + depth * (0.5 + 0.5 * Math.sin(tw + sPhase[i] * 3));
                int a = (int) (starOpacity.get() * sBright[i] * f);
                if (a <= 2) continue;
                SettingColor c = mix(starColor1.get(), starColor2.get(), sTint[i], a);
                double h = half * (0.6 + 0.8 * sBright[i]);
                double x = cx + rx * R, y = cy + ry * R, z = cz + rz * R;
                event.renderer.box(x - h, y - h, z - h, x + h, y + h, z + h, c, c, ShapeMode.Sides, 0);
            }
        }

        // ---- aurora curtains (fixed to the world, not rotating)
        if (aurora.get()) renderAurora(event, cx, cy, cz, R);

        // ---- shooting stars
        if (shooting.get()) renderShooters(event, cx, cy, cz, R, dt, minSin);
    }

    private void renderAurora(Render3DEvent event, double cx, double cy, double cz, double R) {
        int cols = 90, segs = 6;
        double arc = Math.toRadians(auroraWidth.get());
        double t = time * auroraSpeed.get();
        double base = Math.toRadians(auroraBase.get());
        double height = Math.toRadians(auroraHeight.get());
        SettingColor c1 = auroraColor1.get(), c2 = auroraColor2.get();

        for (int i = 0; i < cols; i++) {
            double u = i / (double) (cols - 1);
            double az = (u - 0.5) * arc; // centred on north (-Z)
            double e0 = base + Math.toRadians(5) * Math.sin(az * 3 + t) + Math.toRadians(3) * Math.sin(az * 7 - t * 1.4);
            double h = height * (0.55 + 0.45 * Math.sin(az * 5 + t * 1.7 + 1.3));
            double ray = 0.45 + 0.55 * Math.sin(az * 23 + t * 2.2) * Math.sin(az * 11 - t);
            ray = Math.max(0.1, Math.abs(ray));
            double edge = Math.min(1, Math.min(u, 1 - u) * 6);
            for (int s = 0; s < segs; s++) {
                double ea = e0 + h * s / segs, eb = e0 + h * (s + 1) / segs;
                double fall = 1 - s / (double) segs;
                int a = (int) (auroraOpacity.get() * ray * edge * Math.pow(fall, 0.9));
                if (a <= 2) continue;
                SettingColor c = mix(c1, c2, s / (float) segs, a);
                event.renderer.line(
                    cx + Math.sin(az) * Math.cos(ea) * R, cy + Math.sin(ea) * R, cz - Math.cos(az) * Math.cos(ea) * R,
                    cx + Math.sin(az) * Math.cos(eb) * R, cy + Math.sin(eb) * R, cz - Math.cos(az) * Math.cos(eb) * R, c);
            }
        }
    }

    private void renderShooters(Render3DEvent event, double cx, double cy, double cz, double R, double dt, double minSin) {
        if (dt > 0 && live.nextDouble() < shootRate.get() / 60.0 * dt * speed.get()) {
            Shooter s = new Shooter();
            double az = live.nextDouble() * Math.PI * 2;
            double el = Math.toRadians(25 + live.nextDouble() * 50);
            s.x = Math.sin(az) * Math.cos(el); s.y = Math.sin(el); s.z = Math.cos(az) * Math.cos(el);
            double va = az + Math.PI / 2 + (live.nextDouble() - 0.5);
            s.vx = Math.sin(va) * 0.9; s.vy = -0.35 - live.nextDouble() * 0.3; s.vz = Math.cos(va) * 0.9;
            s.life = 1;
            shooters.add(s);
        }

        for (int i = shooters.size() - 1; i >= 0; i--) {
            Shooter s = shooters.get(i);
            s.life -= dt * 1.1 * speed.get();
            if (s.life <= 0) { shooters.remove(i); continue; }
            s.x += s.vx * dt; s.y += s.vy * dt; s.z += s.vz * dt;
            for (int k = 0; k < 8; k++) {
                double f0 = k * 0.025, f1 = (k + 1) * 0.025;
                double ax = s.x - s.vx * f0 * 2, ay = s.y - s.vy * f0 * 2, az = s.z - s.vz * f0 * 2;
                double bx = s.x - s.vx * f1 * 2, by = s.y - s.vy * f1 * 2, bz = s.z - s.vz * f1 * 2;
                double la = Math.sqrt(ax * ax + ay * ay + az * az), lb = Math.sqrt(bx * bx + by * by + bz * bz);
                if (ay / la < minSin || by / lb < minSin) continue;
                SettingColor base = shootColor.get();
                int a = (int) (255 * Math.min(1, s.life * 2) * (1 - k / 8.0));
                SettingColor c = new SettingColor(base.r, base.g, base.b, Math.max(0, a));
                event.renderer.line(cx + ax / la * R, cy + ay / la * R, cz + az / la * R,
                    cx + bx / lb * R, cy + by / lb * R, cz + bz / lb * R, c);
            }
        }
    }
}
