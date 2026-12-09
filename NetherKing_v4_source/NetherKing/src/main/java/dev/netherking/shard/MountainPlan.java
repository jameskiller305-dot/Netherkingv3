package dev.netherking.shard;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Pure-Java generator for the crimson mountain range that rings the corrupted area. Produces a height grid
 * (blocks above the local ground reference) and per-block material codes. No Bukkit dependency.
 */
final class MountainPlan {

    static final int BLACKSTONE = 0, BASALT = 1, SMOOTH_BASALT = 2, NETHERRACK = 3, NYLIUM = 4, MAGMA = 5,
            SHROOMLIGHT = 6, CRYING = 7, WART = 8, DEEPSLATE = 9, RED_BRICKS = 10;

    record Peak(int x, int z, int height, double baseRadius) {
    }

    final int minX, minZ, size;
    final int[] height;            // blocks above the ground reference, 0 = untouched
    final List<Peak> peaks = new ArrayList<>();
    private final long seed;
    private final int cx, cz;

    MountainPlan(long seed, int cx, int cz, int coreRadius, int count, double ringFactor, int hMin, int hMax, int bMin, int bMax) {
        this.seed = seed;
        this.cx = cx;
        this.cz = cz;
        Random rnd = new Random(seed);
        int ring = (int) Math.round(coreRadius * ringFactor);
        int margin = bMax + 14;
        int ext = ring + margin;
        this.size = ext * 2 + 1;
        this.minX = cx - ext;
        this.minZ = cz - ext;
        this.height = new int[size * size];

        // mountain centres around the ring, jittered in angle and radius, one randomly widened gap
        double start = rnd.nextDouble() * Math.PI * 2;
        List<double[]> ms = new ArrayList<>();   // x, z, height, baseRadius, rotation
        for (int i = 0; i < count; i++) {
            double a = start + (i + (rnd.nextDouble() - 0.5) * 0.5) * 2 * Math.PI / count;
            double r = ring + (rnd.nextDouble() - 0.5) * 12;
            double hh = hMin + Math.pow(rnd.nextDouble(), 0.7) * (hMax - hMin);
            double br = bMin + rnd.nextDouble() * (bMax - bMin);
            ms.add(new double[]{cx + Math.cos(a) * r, cz + Math.sin(a) * r, hh, br, a});
        }
        // sub-peaks: each mountain is a cluster of 2-4 summits with different heights
        List<double[]> summits = new ArrayList<>();   // x, z, height, radius, stretchAlong, rotation
        for (double[] mt : ms) {
            int n = 2 + rnd.nextInt(3);
            for (int j = 0; j < n; j++) {
                double off = j == 0 ? 0 : mt[3] * (0.35 + rnd.nextDouble() * 0.45);
                double ang = rnd.nextDouble() * Math.PI * 2;
                double hx = mt[0] + Math.cos(ang) * off, hz = mt[1] + Math.sin(ang) * off;
                double hh = j == 0 ? mt[2] : mt[2] * (0.45 + rnd.nextDouble() * 0.45);
                double rr = j == 0 ? mt[3] : mt[3] * (0.55 + rnd.nextDouble() * 0.35);
                summits.add(new double[]{hx, hz, hh, rr, 0.8 + rnd.nextDouble() * 0.9, mt[4] + Math.PI / 2});
                if (j == 0 || hh > mt[2] * 0.7) peaks.add(new Peak((int) Math.round(hx), (int) Math.round(hz), (int) Math.round(hh), rr));
            }
            // needles on the flanks
            int needles = 2 + rnd.nextInt(2);
            for (int j = 0; j < needles; j++) {
                double ang = rnd.nextDouble() * Math.PI * 2, off = mt[3] * (0.2 + rnd.nextDouble() * 0.45);
                summits.add(new double[]{mt[0] + Math.cos(ang) * off, mt[1] + Math.sin(ang) * off, mt[2] * (0.5 + rnd.nextDouble() * 0.5), 3 + rnd.nextDouble() * 3, 1, 0});
            }
        }
        for (int zi = 0; zi < size; zi++)
            for (int xi = 0; xi < size; xi++) {
                double x = minX + xi, z = minZ + zi;
                double best = 0;
                double rough = ridged(x * 0.075, z * 0.075, seed) ;
                double fine = ridged(x * 0.19 + 31, z * 0.19 - 17, seed + 5);
                double wx = x + (vnoise(x * 0.045, z * 0.045, seed + 9) - 0.5) * 22 + (vnoise(x * 0.11, z * 0.11, seed + 13) - 0.5) * 7;
                double wz = z + (vnoise(x * 0.045 + 50, z * 0.045 - 50, seed + 10) - 0.5) * 22 + (vnoise(x * 0.11 + 7, z * 0.11, seed + 14) - 0.5) * 7;
                for (double[] sm : summits) {
                    double dx = wx - sm[0], dz = wz - sm[1];
                    double cs = Math.cos(sm[5]), sn = Math.sin(sm[5]);
                    double u = (dx * cs + dz * sn) / sm[4], v = -dx * sn + dz * cs;
                    double d = Math.sqrt(u * u + v * v) / sm[3];
                    if (d >= 1) continue;
                    double prof = Math.pow(1 - d, 1.25 + 0.35 * (sm[3] < 6 ? 1 : 0));
                    double hgt = sm[2] * (prof * (0.62 + 0.62 * rough) + 0.22 * (fine - 0.5) * (1 - d));
                    // stepped ledges
                    hgt = Math.floor(hgt / 3.0) * 3.0 * 0.35 + hgt * 0.65;
                    if (hgt > best) best = hgt;
                }
                // low foothills tie the range together without making a wall
                double rr = Math.sqrt((x - cx) * (x - cx) + (z - cz) * (z - cz));
                double band = Math.max(0, 1 - Math.abs(rr - ring) / 15.0);
                double foot = band * (4 + 9 * ridged(x * 0.05 - 5, z * 0.05 + 3, seed + 21)) * (0.6 + 0.8 * vnoise(x * 0.04, z * 0.04, seed + 2)) - 2;
                if (foot > best) best = foot;
                height[zi * size + xi] = best < 1.5 ? 0 : (int) Math.round(best);
            }
    }

    int at(int x, int z) {
        int xi = x - minX, zi = z - minZ;
        if (xi < 0 || zi < 0 || xi >= size || zi >= size) return 0;
        return height[zi * size + xi];
    }

    int columns() {
        int n = 0;
        for (int h : height) if (h > 0) n++;
        return n;
    }

    /**
     * Material for a block at world (x, y, z) in a column whose finished top is {@code top} and whose rock
     * starts at {@code floor}; y == top is the visible surface.
     */
    int material(int x, int y, int z, int top, int floor) {
        double rel = (y - floor) / (double) Math.max(1, top - floor);
        int depth = top - y;
        // glowing crimson fissures: thin zero-crossings of 3D noise, strongest on the upper mountain
        double c = Math.abs(vnoise(x * 0.11, y * 0.13, z * 0.11 + 100, seed + 77) - 0.5);
        double c2 = Math.abs(vnoise(x * 0.23 + 9, y * 0.2, z * 0.23, seed + 78) - 0.5);
        double crackWidth = 0.022 + 0.018 * rel;
        if (depth <= 3 && (c < crackWidth || c2 < crackWidth * 0.55)) {
            double g = hash(x, y, z);
            return g < 0.18 ? SHROOMLIGHT : g < 0.30 ? RED_BRICKS : MAGMA;
        }
        double h = hash(x * 3, y, z * 3);
        if (depth > 3) return h < 0.55 ? BLACKSTONE : h < 0.85 ? NETHERRACK : DEEPSLATE;
        if (rel < 0.18) return h < 0.45 ? NYLIUM : h < 0.8 ? NETHERRACK : WART;
        if (rel < 0.55) {
            int band = Math.floorMod(y / 2 + (int) (hash(x / 5, 0, z / 5) * 3), 5);
            return band == 0 ? BASALT : band == 1 ? SMOOTH_BASALT : band == 2 ? DEEPSLATE : h < 0.7 ? BLACKSTONE : NETHERRACK;
        }
        return h < 0.5 ? BLACKSTONE : h < 0.75 ? BASALT : h < 0.9 ? DEEPSLATE : CRYING;
    }

    // ---- noise ----
    static double hash(int a, int b, int c) {
        long h = a * 374761393L + b * 668265263L + c * 2147483647L;
        h = (h ^ (h >>> 13)) * 1274126177L;
        h ^= h >>> 16;
        return (h & 0xFFFFFF) / (double) 0x1000000;
    }

    static double hash(int a, int b, int c, long s) {
        return hash(a ^ (int) s, b + (int) (s >> 8), c ^ (int) (s >> 16));
    }

    static double vnoise(double x, double z, long s) {
        return vnoise(x, 0.5, z, s);
    }

    static double vnoise(double x, double y, double z, long s) {
        int xi = (int) Math.floor(x), yi = (int) Math.floor(y), zi = (int) Math.floor(z);
        double fx = x - xi, fy = y - yi, fz = z - zi;
        fx = fx * fx * (3 - 2 * fx);
        fy = fy * fy * (3 - 2 * fy);
        fz = fz * fz * (3 - 2 * fz);
        double r = 0;
        for (int dx = 0; dx <= 1; dx++)
            for (int dy = 0; dy <= 1; dy++)
                for (int dz = 0; dz <= 1; dz++) {
                    double w = (dx == 0 ? 1 - fx : fx) * (dy == 0 ? 1 - fy : fy) * (dz == 0 ? 1 - fz : fz);
                    r += w * hash(xi + dx, yi + dy, zi + dz, s);
                }
        return r;
    }

    /** Ridged fractal noise in 0..1: sharp crests, good for jagged rock. */
    static double ridged(double x, double z, long s) {
        double sum = 0, amp = 0.55, f = 1;
        for (int o = 0; o < 3; o++) {
            double n = 1 - Math.abs(vnoise(x * f, z * f, s + o * 31) * 2 - 1);
            sum += n * n * amp;
            amp *= 0.5;
            f *= 2.1;
        }
        return Math.min(1, sum / 0.8);
    }
}
