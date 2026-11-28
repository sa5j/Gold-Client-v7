package com.gold.client.hud;

import meteordevelopment.meteorclient.utils.render.color.Color;

/**
 * The blocky "GOLD CLiENT" logo, drawn with plain rectangles (no font needed) so it matches the reference picture
 * exactly: squared yellow letters, wide spacing, the little "i" made of a dot and a bar.
 * <p>
 * It is shared by the HUD element and the Gold GUI title. On top of the flat yellow a gold glint sweeps over the
 * letters every few seconds and a small sparkle flashes on the edge of the glint.
 * <p>
 * All geometry is in "logo units": every letter is {@link #H} units tall, strokes are 19 units thick.
 */
public final class GoldLogo {
    /** Something that can draw a flat coloured rectangle (HudRenderer or Renderer2D.COLOR). */
    public interface QuadSink {
        void quad(double x, double y, double w, double h, Color color);
    }

    public static final double H = 80;          // letter height
    public static final double TOTAL_W = 918;   // width of the whole logo

    // The exact yellow of the reference picture.
    private static final int BASE_R = 254, BASE_G = 224, BASE_B = 1;

    // Rectangles are {x, y, w, h} in logo units, relative to the letter's own left edge. No overlaps.
    private static final double[] G = {0, 0, 80, 19,  0, 19, 19, 42,  0, 61, 80, 19,  61, 33, 19, 28,  46, 33, 15, 19};
    private static final double[] O = {0, 0, 80, 19,  0, 19, 19, 42,  61, 19, 19, 42,  0, 61, 80, 19};
    private static final double[] L = {0, 0, 19, 61,  0, 61, 80, 19};
    private static final double[] D = {0, 0, 80, 19,  61, 19, 19, 42,  0, 33, 19, 28,  0, 61, 80, 19};
    private static final double[] C = {0, 0, 80, 19,  0, 19, 19, 42,  0, 61, 80, 19};
    private static final double[] I = {0, 0, 19, 20,  0, 27, 19, 53};
    private static final double[] E = {0, 0, 80, 19,  0, 19, 19, 42,  19, 33, 61, 19,  0, 61, 80, 19};
    private static final double[] T = {0, 0, 80, 19,  30.5, 19, 19, 61};
    // N: two bars plus a diagonal built from 3-unit-high rows (taken from the reference picture).
    private static final double[] N = {
        0, 0, 19, 80,  61, 0, 19, 80,
        19, 15, 4, 3,  19, 18, 9, 3,  19, 21, 13, 3,  19, 24, 17, 3,  19, 27, 21, 3,  19, 30, 26, 3,
        19, 33, 30, 3,  19, 36, 34, 3,  24, 39, 33, 3,  28, 42, 33, 3,  32, 45, 29, 3,  36, 48, 25, 3,
        40, 51, 21, 3,  45, 54, 16, 3,  49, 57, 12, 3,  53, 60, 8, 3,  57, 63, 4, 3
    };

    private static final double[][] GLYPHS = {G, O, L, D, C, L, I, E, N, T};
    // Left edge of each letter in logo units (measured from the reference picture).
    private static final double[] GLYPH_X = {0, 92, 184, 276, 440, 532, 624, 654, 746, 838};

    // Glint timing: a sweep that lasts SWEEP seconds, then a pause until PERIOD.
    private static final double PERIOD = 3.4, SWEEP = 1.1;
    private static final double GLINT_HALF_WIDTH = 70, GLINT_SLANT = 0.55;
    private static final double CELL = 6;   // flat-coloured cells the letters are cut into, so the glint can colour them

    private GoldLogo() {
    }

    /** Width in pixels of the logo when it is {@code height} pixels tall. */
    public static double width(double height) {
        return TOTAL_W * height / H;
    }

    private static double clamp01(double v) {
        return Math.max(0, Math.min(1, v));
    }

    private static double easeOutBack(double t) {
        double c1 = 1.70158, c3 = c1 + 1, u = t - 1;
        return 1 + c3 * u * u * u + c1 * u * u;
    }

    private static int mix(int a, int b, double f) {
        return (int) Math.round(a + (b - a) * clamp01(f));
    }

    private static int alpha(double a) {
        return (int) Math.max(0, Math.min(255, Math.round(a * 255)));
    }

    /**
     * Draws the logo.
     *
     * @param x,y     top-left corner in pixels
     * @param height  letter height in pixels
     * @param opacity 0..1
     * @param time    seconds, drives the glint
     * @param glint   gold glint sweep + sparkle
     * @param glow    soft gold glow behind the letters
     * @param introMs milliseconds since the pop-in started; pass a negative number for no pop-in animation
     */
    public static void draw(QuadSink q, double x, double y, double height, double opacity, double time,
                            boolean glint, boolean glow, double introMs) {
        if (opacity <= 0.003 || height < 1) return;
        double s = height / H;

        // ---- glint position
        double phase = (time % PERIOD) / SWEEP;
        boolean sweeping = glint && phase <= 1;
        double center = -GLINT_HALF_WIDTH + (TOTAL_W + GLINT_HALF_WIDTH * 2 + H * GLINT_SLANT)
            * (phase * phase * (3 - 2 * phase));

        for (int g = 0; g < GLYPHS.length; g++) {
            // pop-in: every letter rises from below with a small overshoot, one after the other
            double lift = 0, a = opacity;
            if (introMs >= 0) {
                double t = clamp01((introMs - g * 45.0) / 450.0);
                lift = (1.0 - easeOutBack(t)) * height * 0.9;
                a = opacity * Math.min(1, t * 2);
            }
            if (a <= 0.003) continue;

            double gx = x + GLYPH_X[g] * s, gy = y + lift;
            double[] rects = GLYPHS[g];

            if (glow) {
                for (int k = 3; k >= 1; k--) {
                    double e = k * 3.4;
                    Color c = new Color(255, 196, 20, alpha(a * 0.17 / k * 1.6));
                    for (int i = 0; i < rects.length; i += 4) {
                        q.quad(gx + (rects[i] - e) * s, gy + (rects[i + 1] - e) * s,
                            (rects[i + 2] + e * 2) * s, (rects[i + 3] + e * 2) * s, c);
                    }
                }
            }

            for (int i = 0; i < rects.length; i += 4) {
                double rx = rects[i], ry = rects[i + 1], rw = rects[i + 2], rh = rects[i + 3];
                if (!sweeping) {
                    q.quad(gx + rx * s, gy + ry * s, rw * s, rh * s, new Color(BASE_R, BASE_G, BASE_B, alpha(a)));
                    continue;
                }
                int nx = Math.max(1, (int) Math.ceil(rw / CELL)), ny = Math.max(1, (int) Math.ceil(rh / CELL));
                double cw = rw / nx, ch = rh / ny;
                for (int ix = 0; ix < nx; ix++) {
                    for (int iy = 0; iy < ny; iy++) {
                        double ux = GLYPH_X[g] + rx + (ix + 0.5) * cw, uy = ry + (iy + 0.5) * ch;
                        double d = Math.abs((ux + uy * GLINT_SLANT) - center) / GLINT_HALF_WIDTH;
                        double f = clamp01(1 - d);
                        f = f * f * (3 - 2 * f);
                        q.quad(gx + (rx + ix * cw) * s, gy + (ry + iy * ch) * s, cw * s, ch * s,
                            new Color(mix(BASE_R, 255, f * 0.92), mix(BASE_G, 252, f * 0.92), mix(BASE_B, 205, f * 0.92), alpha(a)));
                    }
                }
            }
        }

        // ---- sparkle: a small four-point star riding on the front of the glint
        if (sweeping && phase > 0.05 && phase < 0.95) {
            double env = Math.sin(phase * Math.PI);
            double uy = 16;
            double ux = center - uy * GLINT_SLANT;
            if (ux > 0 && ux < TOTAL_W) {
                double r = 15 * env * s, t = Math.max(1.0, 1.7 * s * env);
                double px = x + ux * s, py = y + uy * s;
                Color star = new Color(255, 255, 238, alpha(opacity * env));
                q.quad(px - r, py - t / 2, r * 2, t, star);
                q.quad(px - t / 2, py - r, t, r * 2, star);
                Color core = new Color(255, 255, 255, alpha(opacity * env));
                q.quad(px - r * 0.3, py - t * 0.9, r * 0.6, t * 1.8, core);
            }
        }
    }
}
