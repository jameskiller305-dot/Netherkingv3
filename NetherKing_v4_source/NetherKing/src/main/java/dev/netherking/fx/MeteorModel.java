package dev.netherking.fx;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Irregular voxel meteor: a lumpy, cratered rock with a molten core and glowing fissures.
 * Pure Java. Only the visible shell is generated (plus one interior light cell), which keeps the number of
 * block updates per meteor per tick small.
 */
public final class MeteorModel {

    public static final byte ROCK = 1, CRIMSON = 2, MAGMA = 3, MOLTEN = 4, LIGHT = 5, ASH = 6;

    /** Cell offset (relative to the meteor centre) and kind. */
    public record Cell(int x, int y, int z, byte kind) {
    }

    private final List<Cell> cells = new ArrayList<>();
    private final double radius;

    public MeteorModel(long seed, double radius) {
        this.radius = radius;
        Random rnd = new Random(seed);
        // a few lumps displace the surface; the shape is deliberately not a sphere
        int lumps = 6 + rnd.nextInt(4);
        double[][] lump = new double[lumps][4];
        for (double[] l : lump) {
            double th = rnd.nextDouble() * Math.PI * 2, ph = Math.acos(rnd.nextDouble() * 2 - 1);
            l[0] = Math.sin(ph) * Math.cos(th);
            l[1] = Math.cos(ph);
            l[2] = Math.sin(ph) * Math.sin(th);
            l[3] = (rnd.nextDouble() - 0.35) * 0.55 * radius;
        }
        double sx = 0.85 + rnd.nextDouble() * 0.35, sy = 0.8 + rnd.nextDouble() * 0.4, sz = 0.85 + rnd.nextDouble() * 0.35;
        int r = (int) Math.ceil(radius * 1.6) + 1;
        boolean[][][] solid = new boolean[2 * r + 1][2 * r + 1][2 * r + 1];
        for (int x = -r; x <= r; x++)
            for (int y = -r; y <= r; y++)
                for (int z = -r; z <= r; z++) {
                    double dx = (x + 0.0) / sx, dy = (y + 0.0) / sy, dz = (z + 0.0) / sz;
                    double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    if (d < 1e-6) {
                        solid[x + r][y + r][z + r] = true;
                        continue;
                    }
                    double surf = radius;
                    for (double[] l : lump) {
                        double dot = (dx * l[0] + dy * l[1] + dz * l[2]) / d;
                        if (dot > 0.55) surf += l[3] * ((dot - 0.55) / 0.45);
                    }
                    solid[x + r][y + r][z + r] = d <= surf;
                }
        for (int x = -r; x <= r; x++)
            for (int y = -r; y <= r; y++)
                for (int z = -r; z <= r; z++) {
                    if (!solid[x + r][y + r][z + r]) continue;
                    boolean shell = false;
                    int[][] nb = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
                    for (int[] n : nb) {
                        int a = x + n[0] + r, b = y + n[1] + r, c = z + n[2] + r;
                        if (a < 0 || b < 0 || c < 0 || a > 2 * r || b > 2 * r || c > 2 * r || !solid[a][b][c]) {
                            shell = true;
                            break;
                        }
                    }
                    if (!shell) continue;
                    double h = hash(x, y, z, seed);
                    double crack = Math.abs(vn(x * 0.55, y * 0.55 + 3, z * 0.55, seed) - 0.5);
                    byte kind;
                    if (crack < 0.055) kind = h < 0.55 ? MOLTEN : MAGMA;
                    else if (h < 0.50) kind = ROCK;
                    else if (h < 0.72) kind = CRIMSON;
                    else if (h < 0.90) kind = ASH;
                    else kind = MAGMA;
                    cells.add(new Cell(x, y, z, kind));
                }
        cells.add(new Cell(0, 0, 0, LIGHT));
    }

    public List<Cell> cells() {
        return cells;
    }

    public double radius() {
        return radius;
    }

    private static double hash(int a, int b, int c, long s) {
        long h = (a * 374761393L + b * 668265263L + c * 2147483647L) ^ (s * 0x9E3779B97F4A7C15L);
        h = (h ^ (h >>> 13)) * 1274126177L;
        h ^= h >>> 16;
        return (h & 0xFFFFFF) / (double) 0x1000000;
    }

    private static double vn(double x, double y, double z, long s) {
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
}
