package com.gold.client.modules;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java geometry used by Dig ESP (no Minecraft classes, so it can be unit tested).
 *
 * The chunk is given as a flat array of cells (AIR / SOLID / FLUID), index = ((yi * 16) + z) * 16 + x,
 * where yi = worldY - minY. It looks for straight corridors that are completely closed in by solid blocks
 * (tunnels) and straight vertical holes closed in on all sides (shafts). Natural caves are curvy and wide, so
 * they almost never produce a perfectly straight, perfectly walled run of several blocks.
 */
final class DigScanner {
    static final byte AIR = 0, SOLID = 1, FLUID = 2;
    /** Cell outside the chunk sideways. It is not known, so wall checks let it pass. */
    private static final byte UNKNOWN = 3;

    /** A found run. x/z are chunk-local (0-15), y is the world height. Max values are inclusive. */
    record Box(boolean shaft, int x1, int y1, int z1, int x2, int y2, int z2) {}

    private final byte[] cells;
    private final int minY, height;
    private final int[] surface;
    private final int minDepth;
    /** layerAir[yi] = this horizontal layer contains at least one air cell. */
    private final boolean[] layerAir;

    DigScanner(byte[] cells, int minY, int height, int[] surface, int minDepth) {
        this.cells = cells;
        this.minY = minY;
        this.height = height;
        this.surface = surface;
        this.minDepth = minDepth;
        this.layerAir = new boolean[height];
        for (int yi = 0; yi < height; yi++) {
            int base = yi << 8;
            for (int i = 0; i < 256; i++) {
                if (cells[base + i] == AIR) { layerAir[yi] = true; break; }
            }
        }
    }

    private byte cell(int x, int yi, int z) {
        if (x < 0 || x > 15 || z < 0 || z > 15) return UNKNOWN;
        if (yi < 0) return SOLID;          // below the world: bedrock
        if (yi >= height) return AIR;      // above the world: sky
        return cells[((yi << 4) + z << 4) + x];
    }

    private static boolean wall(byte c) {
        return c == SOLID || c == UNKNOWN;
    }

    /** True when the block at this height is far enough below the surface of column (x, z). */
    private boolean deepEnough(int x, int z, int yi) {
        int s = surface[(z << 4) + x];
        if (s == Integer.MIN_VALUE) return false;
        return minY + yi <= s - minDepth;
    }

    /** Is the w-by-h cross section at position t along the axis a clean, walled-in opening? */
    private boolean crossOk(boolean alongX, int t, int u, int yi, int w, int h) {
        // Floor first: it rejects almost everything immediately.
        for (int d = 0; d < w; d++) {
            int x = alongX ? t : u + d, z = alongX ? u + d : t;
            if (cell(x, yi - 1, z) != SOLID) return false;
        }
        for (int d = 0; d < w; d++) {
            int x = alongX ? t : u + d, z = alongX ? u + d : t;
            if (cell(x, yi + h, z) != SOLID) return false;
            for (int dy = 0; dy < h; dy++) {
                if (cell(x, yi + dy, z) != AIR) return false;
            }
            if (!deepEnough(x, z, yi + h - 1)) return false;
        }
        for (int dy = 0; dy < h; dy++) {
            int xa = alongX ? t : u - 1, za = alongX ? u - 1 : t;
            int xb = alongX ? t : u + w, zb = alongX ? u + w : t;
            if (!wall(cell(xa, yi + dy, za)) || !wall(cell(xb, yi + dy, zb))) return false;
        }
        return true;
    }

    private void addTunnel(List<Box> out, boolean alongX, int t0, int t1, int u, int yi, int w, int h) {
        int y1 = minY + yi, y2 = minY + yi + h - 1;
        if (alongX) out.add(new Box(false, t0, y1, u, t1, y2, u + w - 1));
        else out.add(new Box(false, u, y1, t0, u + w - 1, y2, t1));
    }

    /**
     * @param maxWidth    widest tunnel to look for (1-5)
     * @param maxHeight   tallest tunnel to look for (1-5)
     * @param minLength   shortest run (blocks) that counts as a tunnel
     * @param shaftWidth  widest vertical shaft to look for (1-3)
     * @param minShaft    shortest vertical run that counts as a shaft
     * @param cap         stop after this many results
     */
    List<Box> find(boolean tunnels, boolean shafts, int maxWidth, int maxHeight, int minLength,
                   int shaftWidth, int minShaft, int cap) {
        List<Box> out = new ArrayList<>();

        int deepest = Integer.MIN_VALUE;
        for (int s : surface) if (s != Integer.MIN_VALUE) deepest = Math.max(deepest, s);
        if (deepest == Integer.MIN_VALUE) return out;
        // Highest cell index worth looking at.
        int topYi = Math.min(height - 1, deepest - minDepth - minY);

        if (tunnels) {
            for (int w = 1; w <= maxWidth && out.size() < cap; w++) {
                for (int h = 1; h <= maxHeight && out.size() < cap; h++) {
                    for (int axis = 0; axis < 2; axis++) {
                        boolean alongX = axis == 0;
                        for (int u = 0; u + w <= 16; u++) {
                            for (int yi = 0; yi <= topYi; yi++) {
                                if (!layerAir[yi]) continue;
                                int start = -1;
                                for (int t = 0; t <= 16; t++) {
                                    boolean ok = t < 16 && crossOk(alongX, t, u, yi, w, h);
                                    if (ok) {
                                        if (start < 0) start = t;
                                        continue;
                                    }
                                    if (start >= 0) {
                                        int len = t - start;
                                        // A run that touches the chunk edge may go on in the next chunk.
                                        boolean edge = start == 0 || t == 16;
                                        int need = edge ? Math.max(3, minLength / 2) : minLength;
                                        if (len >= need && out.size() < cap) addTunnel(out, alongX, start, t - 1, u, yi, w, h);
                                        start = -1;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (shafts) {
            for (int w = 1; w <= shaftWidth && out.size() < cap; w++) {
                for (int x0 = 0; x0 + w <= 16; x0++) {
                    for (int z0 = 0; z0 + w <= 16; z0++) {
                        int start = -1;
                        for (int yi = 0; yi <= topYi + 1; yi++) {
                            boolean ok = yi <= topYi && shaftOk(x0, z0, yi, w);
                            if (ok) {
                                if (start < 0) start = yi;
                                continue;
                            }
                            if (start >= 0) {
                                if (yi - start >= minShaft && out.size() < cap) {
                                    out.add(new Box(true, x0, minY + start, z0, x0 + w - 1, minY + yi - 1, z0 + w - 1));
                                }
                                start = -1;
                            }
                        }
                    }
                }
            }
        }
        return out;
    }

    private boolean shaftOk(int x0, int z0, int yi, int w) {
        for (int dx = 0; dx < w; dx++) {
            for (int dz = 0; dz < w; dz++) {
                if (cell(x0 + dx, yi, z0 + dz) != AIR) return false;
                if (!deepEnough(x0 + dx, z0 + dz, yi)) return false;
            }
        }
        for (int d = 0; d < w; d++) {
            if (!wall(cell(x0 - 1, yi, z0 + d)) || !wall(cell(x0 + w, yi, z0 + d))) return false;
            if (!wall(cell(x0 + d, yi, z0 - 1)) || !wall(cell(x0 + d, yi, z0 + w))) return false;
        }
        return true;
    }
}
