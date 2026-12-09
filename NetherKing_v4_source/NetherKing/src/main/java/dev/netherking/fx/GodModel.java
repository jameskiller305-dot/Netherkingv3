package dev.netherking.fx;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * Voxel model of the Fallen Nether God: a colossal, hunched, antlered skeletal demon whose lower body is
 * a tattered spectral shroud dissolving into smoke.
 *
 * Pure Java (no Bukkit) so it can be unit tested and previewed. The plugin renders the voxels as
 * client-side BLOCKS, which every client (Java and Bedrock through Geyser) draws identically.
 *
 * Model space: x = right, y = up, z = forward (the way the god faces). Units are blocks at scale 1.
 */
public final class GodModel {

    public static final byte BONE = 1, JOINT = 2, TOOTH = 3, EYE = 4, DARK = 5, HORN = 6, CORE = 7, LIGHT = 8,
            GHOST = 9, WISP = 10, ARM_R = 11, FRAG = 12, RIB = 13;

    /** Model y (unscaled) of the highest point; everything is below ground when emergence u = 0. */
    public static final double H0 = 96;
    /** Highest point of the standing model (horn tips), unscaled. */
    public static final double FULL_H = 94;

    public static final double L1 = 17.5, L2 = 19.5;
    private static final double SHOULDER_X = 13.5, SHOULDER_Y = 46.5, SHOULDER_Z = 1.5;

    /** Per-frame pose. */
    public static final class Pose {
        /** 0 = buried, 1 = standing. */
        public double u = 1;
        /** Right arm: 0 = planted on the ground, 1 = thrust out in front, palm up. */
        public double reach = 1;
        /** Right-hand finger spread: 0 = clenched claw, 1 = wide open. */
        public double spread = 1;
        /** Left arm: 0 = planted, 1 = hanging at the side. */
        public double leftT = 1;
        /** 0..1: how much of the ghostly lower body has formed. */
        public double ghost = 1;
        /** 0..1: how many floating bone fragments are visible. */
        public double frags = 1;
        /** Animation clock in ticks. */
        public double time = 0;
    }

    private final double s;
    private final Map<Long, Byte> base = new HashMap<>();

    public GodModel(double scale) {
        this.s = scale;
        buildStatic();
    }

    // ---- key packing: 11 bits each, offset 1024 ----
    public static long key(int x, int y, int z) {
        return ((long) (x + 1024) << 22) | ((long) (y + 1024) << 11) | (long) (z + 1024);
    }

    public static int kx(long k) {
        return (int) ((k >> 22) & 2047) - 1024;
    }

    public static int ky(long k) {
        return (int) ((k >> 11) & 2047) - 1024;
    }

    public static int kz(long k) {
        return (int) (k & 2047) - 1024;
    }

    // ---- primitives (arguments in unscaled model units) ----
    private void put(Map<Long, Byte> m, int x, int y, int z, byte k) {
        if (k == 0) m.remove(key(x, y, z));
        else m.put(key(x, y, z), k);
    }

    private void ellipsoid(Map<Long, Byte> m, double cx, double cy, double cz, double rx, double ry, double rz, byte k) {
        cx *= s; cy *= s; cz *= s;
        rx = Math.max(rx * s, 0.75); ry = Math.max(ry * s, 0.75); rz = Math.max(rz * s, 0.75);
        for (int x = (int) Math.floor(cx - rx); x <= Math.ceil(cx + rx); x++)
            for (int y = (int) Math.floor(cy - ry); y <= Math.ceil(cy + ry); y++)
                for (int z = (int) Math.floor(cz - rz); z <= Math.ceil(cz + rz); z++) {
                    double a = (x + 0.5 - cx) / rx, b = (y + 0.5 - cy) / ry, c = (z + 0.5 - cz) / rz;
                    if (a * a + b * b + c * c <= 1.0) put(m, x, y, z, k);
                }
    }

    private void ball(Map<Long, Byte> m, double cx, double cy, double cz, double r, byte k) {
        ellipsoid(m, cx, cy, cz, r, r, r, k);
    }

    private void capsule(Map<Long, Byte> m, double ax, double ay, double az, double bx, double by, double bz, double r, byte k) {
        taper(m, ax, ay, az, bx, by, bz, r, r, k);
    }

    /** Capsule whose radius changes linearly from r0 to r1. */
    private void taper(Map<Long, Byte> m, double ax, double ay, double az, double bx, double by, double bz, double r0, double r1, byte k) {
        double len = Math.sqrt((bx - ax) * (bx - ax) + (by - ay) * (by - ay) + (bz - az) * (bz - az));
        int n = Math.max(1, (int) Math.ceil(len * s / 0.5));
        for (int i = 0; i <= n; i++) {
            double t = i / (double) n;
            double rr = Math.max((r0 + (r1 - r0) * t) * s, 0.55);
            double px = (ax + (bx - ax) * t) * s, py = (ay + (by - ay) * t) * s, pz = (az + (bz - az) * t) * s;
            for (int x = (int) Math.floor(px - rr); x <= Math.ceil(px + rr); x++)
                for (int y = (int) Math.floor(py - rr); y <= Math.ceil(py + rr); y++)
                    for (int z = (int) Math.floor(pz - rr); z <= Math.ceil(pz + rr); z++) {
                        double dx = x + 0.5 - px, dy = y + 0.5 - py, dz = z + 0.5 - pz;
                        if (dx * dx + dy * dy + dz * dz <= rr * rr) put(m, x, y, z, k);
                    }
        }
    }

    private void spike(Map<Long, Byte> m, double ax, double ay, double az, double bx, double by, double bz, double r0, byte k) {
        taper(m, ax, ay, az, bx, by, bz, r0, 0.2, k);
    }

    /** Polyline through control points with tapering radius (antlers, claws, tendrils). */
    private void curve(Map<Long, Byte> m, double[][] pts, double r0, double r1, byte k) {
        double total = 0;
        for (int i = 1; i < pts.length; i++) total += dist(pts[i - 1], pts[i]);
        double run = 0;
        for (int i = 1; i < pts.length; i++) {
            double d = dist(pts[i - 1], pts[i]);
            double ra = r0 + (r1 - r0) * run / total, rb = r0 + (r1 - r0) * (run + d) / total;
            taper(m, pts[i - 1][0], pts[i - 1][1], pts[i - 1][2], pts[i][0], pts[i][1], pts[i][2], ra, rb, k);
            run += d;
        }
    }

    private static double dist(double[] a, double[] b) {
        return Math.sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]));
    }

    private void box(Map<Long, Byte> m, double x1, double y1, double z1, double x2, double y2, double z2, byte k) {
        x1 *= s; y1 *= s; z1 *= s; x2 *= s; y2 *= s; z2 *= s;
        if (x2 - x1 < 1) { double c = (x1 + x2) / 2; x1 = c - 0.5; x2 = c + 0.5; }
        if (y2 - y1 < 1) { double c = (y1 + y2) / 2; y1 = c - 0.5; y2 = c + 0.5; }
        if (z2 - z1 < 1) { double c = (z1 + z2) / 2; z1 = c - 0.5; z2 = c + 0.5; }
        for (int x = (int) Math.floor(x1); x <= Math.ceil(x2); x++)
            for (int y = (int) Math.floor(y1); y <= Math.ceil(y2); y++)
                for (int z = (int) Math.floor(z1); z <= Math.ceil(z2); z++)
                    if (x + 0.5 >= x1 && x + 0.5 <= x2 && y + 0.5 >= y1 && y + 0.5 <= y2 && z + 0.5 >= z1 && z + 0.5 <= z2)
                        put(m, x, y, z, k);
    }

    /** Re-colours cells that already exist along a thin path (cracks, carvings). */
    private void carve(Map<Long, Byte> m, double[][] pts, byte k) {
        for (int i = 1; i < pts.length; i++) {
            double len = dist(pts[i - 1], pts[i]);
            int n = Math.max(1, (int) Math.ceil(len * s / 0.4));
            for (int j = 0; j <= n; j++) {
                double t = j / (double) n;
                int x = (int) Math.floor((pts[i - 1][0] + (pts[i][0] - pts[i - 1][0]) * t) * s);
                int y = (int) Math.floor((pts[i - 1][1] + (pts[i][1] - pts[i - 1][1]) * t) * s);
                int z = (int) Math.floor((pts[i - 1][2] + (pts[i][2] - pts[i - 1][2]) * t) * s);
                long kk = key(x, y, z);
                Byte cur = m.get(kk);
                if (cur != null && (cur == BONE)) m.put(kk, k);
            }
        }
    }

    // ---- spine geometry helpers ----
    /** z of the spine at height y: the god is hunched, the back curving forward towards the neck. */
    private static double spineZ(double y) {
        double t = Math.max(0, Math.min(1, (y - 24) / 23.0));
        return -3.0 + 7.0 * Math.pow(t, 1.7);
    }

    // ---- static skeleton ----
    private void buildStatic() {
        Map<Long, Byte> m = base;
        double zTop = spineZ(47);   // ~4

        // pelvis: iliac wings, sacrum, hip sockets
        for (int sx = -1; sx <= 1; sx += 2) {
            ellipsoid(m, sx * 6.0, 26, -3.0, 3.8, 3.4, 2.4, BONE);
            ellipsoid(m, sx * 7.4, 27.6, -3.6, 2.2, 3.0, 1.4, BONE);
            ball(m, sx * 3.8, 22.5, -1.5, 2.2, JOINT);
            spike(m, sx * 8.0, 29, -4, sx * 11.5, 33, -7, 1.3, HORN);
            capsule(m, sx * 3.8, 22.5, -1.5, sx * 5.5, 17, -1.0, 1.0, BONE);   // tattered femur stubs fading into the shroud
        }
        box(m, -2.5, 22, -5, 2.5, 27, -2.2, BONE);
        spike(m, 0, 23, -5, 0, 17, -8.5, 1.4, BONE);

        // spine: knobbly vertebrae with back spikes
        for (double y = 26; y <= 47; y += 1.7) {
            double z = spineZ(y);
            ball(m, 0, y, z, 1.7, JOINT);
            double sp = 3.2 + 1.5 * Math.sin(y * 0.9);
            spike(m, 0, y, z - 1.2, 0, y + 1.2, z - 1.2 - sp, 0.95, BONE);
        }
        for (double y = 26; y < 47; y += 1.7) capsule(m, 0, y, spineZ(y), 0, y + 1.7, spineZ(y + 1.7), 1.0, BONE);

        // ribcage: 9 levels of curved ribs that leave the front open so the glowing core shows through
        for (int i = 0; i < 9; i++) {
            double y0 = 28.5 + i * 1.95;
            double rx = 4.2 + 5.2 * Math.sin(Math.PI * (i + 1) / 10.0);
            double rz = rx * 0.74;
            double zc = spineZ(y0) + rz * 0.92;
            double maxA = i >= 6 ? 172 : 150 - i * 0.5;
            for (int sx = -1; sx <= 1; sx += 2)
                for (double a = 6; a <= maxA; a += 3.2) {
                    double rad = Math.toRadians(a);
                    double px = sx * rx * Math.sin(rad);
                    double pz = zc - rz * Math.cos(rad);
                    double front = Math.max(0, -Math.cos(rad));
                    double py = y0 - 2.6 * front - 0.6 * Math.sin(rad);
                    double rr = i >= 6 ? 1.25 : 1.1;
                    ellipsoid(m, px, py, pz, rr, rr * 0.9, rr, RIB);
                }
        }
        // sternum plate, glowing heart-core behind it
        for (double y = 44; y > 37; y -= 1.4) ellipsoid(m, 0, y, spineZ(y) + 7.0, 1.3, 0.9, 0.9, BONE);
        ball(m, 0, 36.2, spineZ(36) + 3.4, 2.7, CORE);

        // shoulder girdle
        for (int sx = -1; sx <= 1; sx += 2) {
            capsule(m, 0, 46.2, zTop + 0.6, sx * 12.5, 47.4, SHOULDER_Z + 0.8, 1.15, BONE);
            ellipsoid(m, sx * 9.5, 41, spineZ(41) - 3.4, 4.6, 6.2, 1.0, BONE);          // scapula
            spike(m, sx * 9.5, 46, spineZ(43) - 3.8, sx * 14.5, 53, spineZ(43) - 6.0, 1.2, BONE);
            ball(m, sx * SHOULDER_X, SHOULDER_Y, SHOULDER_Z, 3.1, JOINT);
            // pauldron thorns
            curve(m, new double[][]{{sx * 12.5, 49, 2}, {sx * 17, 55, 1}, {sx * 19.5, 63, -2}}, 1.9, 0.3, HORN);
            curve(m, new double[][]{{sx * 14, 49, 4}, {sx * 20, 53, 6}, {sx * 25, 58, 6}}, 1.5, 0.3, HORN);
            curve(m, new double[][]{{sx * 13, 48, -1}, {sx * 19, 50, -5}, {sx * 24, 49, -10}}, 1.4, 0.3, HORN);
        }

        // neck: elongated vertebrae thrusting the skull forward
        for (int i = 0; i < 5; i++) {
            double t = i / 4.0;
            double y = 47 + t * 8, z = zTop + t * 5.5;
            ball(m, 0, y, z, 1.9 - 0.2 * t, JOINT);
            spike(m, 0, y + 0.5, z - 1.2, 0, y + 1.5, z - 4.5, 0.8, BONE);
        }

        skull(m, zTop + 7.5);
    }

    private void skull(Map<Long, Byte> m, double zc) {
        // cranium: tall, elongated, swept back
        ellipsoid(m, 0, 62.5, zc + 0.5, 5.4, 9.2, 6.6, BONE);
        ellipsoid(m, 0, 65, zc - 3.2, 4.8, 8.0, 5.2, BONE);
        // long muzzle
        ellipsoid(m, 0, 55.5, zc + 6.5, 3.6, 5.4, 5.6, BONE);
        box(m, -3.2, 51.8, zc + 3, 3.2, 53.6, zc + 11.5, BONE);
        // brow ridge & cheekbones
        for (int sx = -1; sx <= 1; sx += 2) {
            taper(m, sx * 0.6, 60.4, zc + 7.4, sx * 5.6, 59.0, zc + 3.4, 1.5, 1.0, BONE);
            ellipsoid(m, sx * 4.6, 55.8, zc + 5.0, 1.6, 1.4, 2.2, BONE);
            spike(m, sx * 5.2, 55.0, zc + 4.5, sx * 8.5, 52.0, zc + 1.0, 1.1, BONE);
            // deep eye sockets, glowing eyes far inside
            ellipsoid(m, sx * 2.8, 58.0, zc + 7.2, 2.1, 2.3, 2.3, DARK);
            ellipsoid(m, sx * 2.8, 58.0, zc + 6.1, 1.25, 1.3, 1.1, EYE);
            put(m, (int) Math.floor(sx * 2.8 * s), (int) Math.floor(58.0 * s), (int) Math.floor((zc + 5.2) * s), LIGHT);
        }
        // nasal cavity
        ellipsoid(m, 0, 55.2, zc + 10.8, 0.9, 1.9, 1.3, DARK);
        // sagittal crest of spikes
        for (double y = 66; y <= 73; y += 2.0) spike(m, 0, y, zc - 1.0 - (y - 66) * 0.5, 0, y + 2.2, zc - 3.6 - (y - 66) * 0.8, 0.95, BONE);
        // upper fangs
        for (double x = -3; x <= 3.01; x += 1.0)
            spike(m, x, 51.9, zc + 10.5, x, 49.4 + (Math.abs(x) > 2.4 ? -2.0 : 0), zc + 10.8, 0.7, TOOTH);
        // lower jaw hanging open in a silent scream
        for (int sx = -1; sx <= 1; sx += 2) {
            curve(m, new double[][]{{sx * 4.6, 56, zc + 1.5}, {sx * 4.4, 50.5, zc + 4.5}, {sx * 3.5, 44.2, zc + 9.8}, {sx * 1.6, 42.4, zc + 13.2}}, 1.3, 0.9, BONE);
        }
        taper(m, -1.6, 42.4, zc + 13.2, 1.6, 42.4, zc + 13.2, 0.9, 0.9, BONE);
        spike(m, 0, 42.2, zc + 13.4, 0, 38.0, zc + 15.0, 1.2, BONE);
        for (double x = -2.6; x <= 2.61; x += 0.95)
            spike(m, x, 42.6, zc + 12.4, x, 45.6 + (Math.abs(x) > 2 ? 1.2 : 0), zc + 12.2, 0.65, TOOTH);
        // cracks across the skull
        carve(m, new double[][]{{0, 71, zc + 4}, {0.8, 67, zc + 6.5}, {2.0, 63.5, zc + 7.0}, {2.4, 61, zc + 7.6}}, DARK);
        carve(m, new double[][]{{-3, 69, zc + 2}, {-4.4, 64, zc + 4}, {-5.2, 60, zc + 3}}, DARK);
        carve(m, new double[][]{{3.4, 68, zc + 1}, {4.6, 65, zc + 3.4}}, DARK);

        // antlers: great swept-back crown with tines
        for (int sx = -1; sx <= 1; sx += 2) {
            double[][] beam = {{sx * 4.2, 68, zc + 1.5}, {sx * 8.0, 74, zc - 1.5}, {sx * 11.5, 82, zc - 4}, {sx * 11.0, 91, zc - 8}};
            curve(m, beam, 2.0, 0.45, HORN);
            curve(m, new double[][]{{sx * 8.0, 74, zc - 1.5}, {sx * 14, 77, zc - 1}, {sx * 19, 83, zc - 3}}, 1.4, 0.35, HORN);
            curve(m, new double[][]{{sx * 11.5, 82, zc - 4}, {sx * 17, 86, zc - 6}, {sx * 22, 92, zc - 9}}, 1.3, 0.3, HORN);
            curve(m, new double[][]{{sx * 11.2, 87, zc - 6}, {sx * 7, 91, zc - 4}}, 1.0, 0.3, HORN);
            curve(m, new double[][]{{sx * 5.0, 66, zc - 2}, {sx * 9.5, 66, zc - 6}, {sx * 15, 70, zc - 11}}, 1.5, 0.35, HORN);
        }
        curve(m, new double[][]{{0, 72, zc - 3.5}, {0, 79, zc - 6}, {0, 86, zc - 9.5}}, 1.7, 0.4, HORN);
    }

    // ---- posable limbs ----
    private static double[] norm(double x, double y, double z) {
        double l = Math.sqrt(x * x + y * y + z * z);
        if (l < 1e-9) return new double[]{0, 1, 0};
        return new double[]{x / l, y / l, z / l};
    }

    private static double[] lerp(double[] a, double[] b, double t) {
        return norm(a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t);
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    /** Joint positions and hand frame of an arm for a given pose. */
    private static final class Arm {
        double[] S, E, W, f, n, sd;
    }

    private Arm solve(int sx, double groundY, double t, boolean right) {
        double[] S = {sx * SHOULDER_X, SHOULDER_Y, SHOULDER_Z};
        double[] T = {sx * 21, groundY + 1.6, 13};
        double dx = T[0] - S[0], dy = T[1] - S[1], dz = T[2] - S[2];
        double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double dmax = (L1 + L2) * 0.985;
        double[] dir = norm(dx, dy, dz);
        if (d > dmax) d = dmax;
        d = Math.max(d, 3.0);
        double a = (L1 * L1 - L2 * L2 + d * d) / (2 * d);
        double h = Math.sqrt(Math.max(0, L1 * L1 - a * a));
        double[] pole = {sx * 1.0, 0.45, -0.9};
        double pd = dot(pole, dir);
        double[] po = norm(pole[0] - dir[0] * pd, pole[1] - dir[1] * pd, pole[2] - dir[2] * pd);
        double[] E = {S[0] + dir[0] * a + po[0] * h, S[1] + dir[1] * a + po[1] * h, S[2] + dir[2] * a + po[2] * h};
        double[] W = {S[0] + dir[0] * d, S[1] + dir[1] * d, S[2] + dir[2] * d};
        double[] uIk = norm(E[0] - S[0], E[1] - S[1], E[2] - S[2]);
        double[] fIk = norm(W[0] - E[0], W[1] - E[1], W[2] - E[2]);
        double[] uEnd, fEnd, nIk = {0, -1, 0}, nEnd;
        if (right) {
            uEnd = norm(0.34, 0.17, 0.92);
            fEnd = norm(0.10, 0.27, 0.96);
            nEnd = new double[]{0, 1, 0};
        } else {
            uEnd = norm(-0.30, -0.94, 0.12);
            fEnd = norm(-0.08, -0.98, 0.18);
            nEnd = new double[]{0.7, 0, -0.35};
        }
        double[] u = lerp(uIk, uEnd, t);
        double[] f = lerp(fIk, fEnd, t);
        double[] El = {S[0] + u[0] * L1, S[1] + u[1] * L1, S[2] + u[2] * L1};
        double[] Wr = {El[0] + f[0] * L2, El[1] + f[1] * L2, El[2] + f[2] * L2};
        double[] n0 = lerp(nIk, nEnd, t);
        double nd = dot(n0, f);
        double[] n = norm(n0[0] - f[0] * nd, n0[1] - f[1] * nd, n0[2] - f[2] * nd);
        double[] sdv = cross(f, n);
        Arm arm = new Arm();
        arm.S = S; arm.E = El; arm.W = Wr; arm.f = f; arm.n = n; arm.sd = sdv;
        return arm;
    }

    private void arm(Map<Long, Byte> m, int sx, double groundY, double t, double spread, boolean right) {
        Arm a = solve(sx, groundY, t, right);
        byte bone = right ? ARM_R : BONE;
        // upper arm with a knuckled ridge, elbow joint with a long spur
        taper(m, a.S[0], a.S[1], a.S[2], a.E[0], a.E[1], a.E[2], 2.5, 1.9, bone);
        double[] side = norm(a.sd[0], a.sd[1], a.sd[2]);
        ball(m, a.E[0], a.E[1], a.E[2], 3.0, JOINT);
        double[] back = norm(-a.f[0] + 0.0, -a.f[1] + 0.2, -a.f[2]);
        spike(m, a.E[0], a.E[1], a.E[2], a.E[0] + back[0] * 6.5, a.E[1] + back[1] * 6.5 + 1.5, a.E[2] + back[2] * 6.5, 1.3, HORN);
        // forearm: twin bones with a gap
        for (int k = -1; k <= 1; k += 2) {
            double ox = side[0] * k * 1.7, oy = side[1] * k * 1.7, oz = side[2] * k * 1.7;
            taper(m, a.E[0] + ox, a.E[1] + oy, a.E[2] + oz, a.W[0] + ox * 0.7, a.W[1] + oy * 0.7, a.W[2] + oz * 0.7, 1.55, 1.2, bone);
        }
        ball(m, a.W[0], a.W[1], a.W[2], 2.6, JOINT);
        hand(m, a, spread, right, sx);
    }

    private void hand(Map<Long, Byte> m, Arm a, double spread, boolean right, int sx) {
        final double hs = 1.95;
        double[] f = a.f, n = a.n, sd = a.sd;
        double[] pc = {a.W[0] + f[0] * 3.0 * hs, a.W[1] + f[1] * 3.0 * hs, a.W[2] + f[2] * 3.0 * hs};
        for (double i = -1; i <= 1.01; i += 0.5)
            capsule(m, a.W[0] + sd[0] * 2.4 * hs * i, a.W[1] + sd[1] * 2.4 * hs * i, a.W[2] + sd[2] * 2.4 * hs * i,
                    pc[0] + sd[0] * 3.0 * hs * i, pc[1] + sd[1] * 3.0 * hs * i, pc[2] + sd[2] * 3.0 * hs * i, 0.85 * hs, right ? ARM_R : BONE);
        double[] lens = {11.5, 14.0, 13.0, 10.0};
        double[] ws = {-2.2, -0.75, 0.75, 2.2};
        double fan = 0.18 + 0.75 * spread;
        double curl = right ? 0.10 + 0.34 * (1 - spread) + 0.10 : 0.16;
        for (int i = 0; i < 4; i++) {
            double[] b0 = {pc[0] + sd[0] * ws[i] * hs, pc[1] + sd[1] * ws[i] * hs, pc[2] + sd[2] * ws[i] * hs};
            double[] dirF = norm(f[0] + sd[0] * ws[i] * 0.2 * fan * 2.2, f[1] + sd[1] * ws[i] * 0.2 * fan * 2.2, f[2] + sd[2] * ws[i] * 0.2 * fan * 2.2);
            finger(m, b0, dirF, n, lens[i] * hs * 0.8, curl, 0.62 * hs, right);
        }
        // opposable thumb
        double thumbSide = right ? -1 : 1;
        double[] tb = {a.W[0] + f[0] * 1.6 * hs + sd[0] * 2.4 * hs * thumbSide, a.W[1] + f[1] * 1.6 * hs + sd[1] * 2.4 * hs * thumbSide, a.W[2] + f[2] * 1.6 * hs + sd[2] * 2.4 * hs * thumbSide};
        double[] td = norm(f[0] * 0.7 + sd[0] * thumbSide * (0.4 + 0.5 * spread), f[1] * 0.7 + sd[1] * thumbSide * 0.4, f[2] * 0.7 + sd[2] * thumbSide * 0.4);
        finger(m, tb, td, n, 8.5 * hs * 0.8, curl, 0.7 * hs, right);
    }

    private void finger(Map<Long, Byte> m, double[] b, double[] d, double[] n, double len, double curl, double r, boolean right) {
        double[] p = {b[0], b[1], b[2]};
        double[] dir = d;
        double seg = len / 3.0;
        byte bone = right ? ARM_R : BONE;
        ball(m, p[0], p[1], p[2], r * 1.25, JOINT);
        for (int i = 0; i < 3; i++) {
            double[] q = {p[0] + dir[0] * seg, p[1] + dir[1] * seg, p[2] + dir[2] * seg};
            taper(m, p[0], p[1], p[2], q[0], q[1], q[2], i == 2 ? r * 0.8 : r, i == 2 ? r * 0.55 : r * 0.85, bone);
            if (i < 2) ball(m, q[0], q[1], q[2], r * 1.2, JOINT);
            p = q;
            dir = norm(dir[0] + n[0] * curl, dir[1] + n[1] * curl, dir[2] + n[2] * curl);
        }
        spike(m, p[0], p[1], p[2], p[0] + dir[0] * 3.6, p[1] + dir[1] * 3.6, p[2] + dir[2] * 3.6, r * 0.8, HORN);
    }

    // ---- spectral lower body ----
    private static double hash(int a, int b, int c) {
        long h = a * 374761393L + b * 668265263L + c * 2147483647L;
        h = (h ^ (h >>> 13)) * 1274126177L;
        h ^= h >>> 16;
        return (h & 0xFFFFFF) / (double) 0x1000000;
    }

    private static double vnoise(double x, double y, double z) {
        int xi = (int) Math.floor(x), yi = (int) Math.floor(y), zi = (int) Math.floor(z);
        double fx = x - xi, fy = y - yi, fz = z - zi;
        fx = fx * fx * (3 - 2 * fx); fy = fy * fy * (3 - 2 * fy); fz = fz * fz * (3 - 2 * fz);
        double r = 0;
        for (int dx = 0; dx <= 1; dx++)
            for (int dy = 0; dy <= 1; dy++)
                for (int dz = 0; dz <= 1; dz++) {
                    double w = (dx == 0 ? 1 - fx : fx) * (dy == 0 ? 1 - fy : fy) * (dz == 0 ? 1 - fz : fz);
                    r += w * hash(xi + dx, yi + dy, zi + dz);
                }
        return r;
    }

    /** Swirling, eroded shroud from the pelvis down. Cells at the bottom are sparse so it reads as smoke. */
    private void ghost(Map<Long, Byte> m, double form, double time) {
        if (form <= 0.01) return;
        int top = (int) Math.ceil(25 * s);
        for (int cy = 0; cy <= top; cy++) {
            double yu = cy / s;
            double yf = Math.max(0, Math.min(1, yu / 25.0));              // 0 at the feet, 1 at the pelvis
            double rad = (4.6 + 7.4 * Math.pow(1 - yf, 0.8) * 0.9 + 1.5 * yf) * s;
            double thick = 1.4 + 0.8 * yf;
            int r = (int) Math.ceil(rad + thick + 2);
            for (int x = -r; x <= r; x++)
                for (int z = -r; z <= r; z++) {
                    double dx = x + 0.5, dz = z + 0.5 - 0.5;
                    double d = Math.sqrt(dx * dx + dz * dz);
                    double ang = Math.atan2(dz, dx);
                    double tw = ang + yu * 0.11 + time * 0.045;
                    double n = vnoise(Math.cos(tw) * 2.2 + 11, yu * 0.30 - time * 0.07, Math.sin(tw) * 2.2 + 7);
                    double outer = rad * (0.85 + 0.55 * n);
                    if (d > outer || d < outer - thick) continue;
                    double thr = 0.34 + 0.55 * (1 - yf);                   // more holes towards the bottom
                    double n2 = vnoise(x * 0.45 + time * 0.03, cy * 0.45 - time * 0.09, z * 0.45);
                    if (n2 < thr * (1.3 - 0.9 * form) + (1 - form) * 0.5) continue;
                    byte kind = (vnoise(x * 0.3, cy * 0.3 + time * 0.04, z * 0.3) < 0.42 || yf < 0.3) ? WISP : GHOST;
                    put(m, x, cy, z, kind);
                }
        }
        // long trailing streamers
        for (int k = 0; k < 7; k++) {
            double a0 = k * 2 * Math.PI / 7 + time * 0.03;
            double[] prev = null;
            for (int j = 0; j <= 9; j++) {
                double t = j / 9.0;
                double y = (22 - 21 * t) ;
                double rr = 8.5 + 3.5 * t + 2.0 * Math.sin(time * 0.06 + k + t * 3);
                double a = a0 + t * 1.6 * (k % 2 == 0 ? 1 : -1);
                double[] p = {Math.cos(a) * rr, y, Math.sin(a) * rr * 0.9};
                if (prev != null && t < form * 1.1) taper(m, prev[0], prev[1], prev[2], p[0], p[1], p[2], 1.1 - 0.7 * t, 1.0 - 0.7 * t, WISP);
                prev = p;
            }
        }
    }

    // ---- floating bone fragments ----
    private void fragments(Map<Long, Byte> m, double amount, double time) {
        if (amount <= 0.01) return;
        Random rnd = new Random(1337);
        int n = (int) Math.round(22 * Math.min(1, amount));
        for (int i = 0; i < 22; i++) {
            double rr = 17 + rnd.nextDouble() * 15;
            double a0 = rnd.nextDouble() * Math.PI * 2;
            double w = (0.010 + rnd.nextDouble() * 0.02) * (i % 2 == 0 ? 1 : -1);
            double y0 = 14 + rnd.nextDouble() * 78;
            double ph = rnd.nextDouble() * 6.28;
            int shape = rnd.nextInt(3);
            double ln = 1.2 + rnd.nextDouble() * 1.8;
            if (i >= n) continue;
            double a = a0 + time * w;
            double px = Math.cos(a) * rr, pz = Math.sin(a) * rr * 0.9 + 4;
            double py = y0 + Math.sin(time * 0.05 + ph) * 2.4;
            switch (shape) {
                case 0 -> capsule(m, px, py - ln, pz, px + 0.4, py + ln, pz, 0.8, FRAG);
                case 1 -> {
                    ball(m, px, py, pz, 1.1, FRAG);
                    spike(m, px, py, pz, px + ln, py + ln * 0.6, pz, 0.8, FRAG);
                }
                default -> {
                    box(m, px - 1, py - 0.7, pz - 1, px + 1, py + 0.7, pz + 1, FRAG);
                    put(m, (int) Math.floor((px + 1.2) * s), (int) Math.floor(py * s), (int) Math.floor(pz * s), FRAG);
                }
            }
        }
    }

    /**
     * Builds the god for the given pose. Cells are returned relative to the point on the ground directly
     * below the pelvis; only cells at or above the ground plane are included.
     */
    public Map<Long, Byte> build(Pose p) {
        Map<Long, Byte> m = new HashMap<>(base.size() * 2);
        ghost(m, p.ghost, p.time);
        fragments(m, p.frags, p.time);
        m.putAll(base);
        double groundY = (1 - p.u) * H0;
        arm(m, 1, groundY, p.reach, p.spread, true);
        arm(m, -1, groundY, p.leftT, 0.5, false);
        int gc = (int) Math.round(groundY * s);
        Map<Long, Byte> out = new HashMap<>(m.size());
        for (Map.Entry<Long, Byte> en : m.entrySet()) {
            int y = ky(en.getKey());
            if (y < gc) continue;
            out.put(key(kx(en.getKey()), y - gc, kz(en.getKey())), en.getValue());
        }
        return out;
    }

    /** Distance (cells) along the right arm from the shoulder; used to animate energy flowing to the hand. */
    public double armDistance(int mx, int my, int mz) {
        double dx = mx + 0.5 - SHOULDER_X * s, dy = my + 0.5 - SHOULDER_Y * s, dz = mz + 0.5 - SHOULDER_Z * s;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** Centre (model units, scaled) of the orb sitting above the open right palm for a given orb radius (blocks). */
    public double[] orbCentre(double radiusBlocks) {
        Arm a = solve(1, 0, 1, true);
        double[] pc = {a.W[0] + a.f[0] * 3.0 * 1.95, a.W[1] + a.f[1] * 3.0 * 1.95, a.W[2] + a.f[2] * 3.0 * 1.95};
        double off = Math.min(radiusBlocks / s * 0.9 + 1.5, 10.5);
        return new double[]{(pc[0] + a.n[0] * off) * s, (pc[1] + a.n[1] * off) * s, (pc[2] + a.n[2] * off) * s};
    }

    /** Maximum orb radius that still sits comfortably in the hand, in blocks. */
    public double maxOrbRadius() {
        return 10.5 * s;
    }

    /** Palm centre (scaled model units) of the extended right hand. */
    public double[] palm() {
        Arm a = solve(1, 0, 1, true);
        return new double[]{(a.W[0] + a.f[0] * 5.85) * s, (a.W[1] + a.f[1] * 5.85) * s, (a.W[2] + a.f[2] * 5.85) * s};
    }

    /** Positions (scaled model units) along the extended right arm: shoulder, elbow, wrist. */
    public double[][] rightArmJoints(double reach) {
        Arm a = solve(1, 0, reach, true);
        return new double[][]{{a.S[0] * s, a.S[1] * s, a.S[2] * s}, {a.E[0] * s, a.E[1] * s, a.E[2] * s}, {a.W[0] * s, a.W[1] * s, a.W[2] * s}};
    }

    /** Eye centres in scaled model units (x sign, y, z). */
    public double[] eye(int sx) {
        double zc = spineZ(47) + 7.5;
        return new double[]{sx * 2.8 * s, 58.0 * s, (zc + 8.4) * s};
    }

    public double[] heart() {
        return new double[]{0, 36.2 * s, (spineZ(36) + 3.4) * s};
    }

    /** Height of the standing model's highest point in cells at the model's scale. */
    public int fullHeightCells() {
        return (int) Math.ceil(FULL_H * s);
    }

    public double scale() {
        return s;
    }
}
