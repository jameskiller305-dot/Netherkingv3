package dev.netherking.build;

import org.bukkit.Axis;
import org.bukkit.Chunk;
import org.bukkit.HeightMap;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Orientable;
import org.bukkit.block.data.type.Candle;
import org.bukkit.block.data.type.Ladder;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.bukkit.Material.*;

public final class CastleGenerator implements BuildJob.Terrain {

    public static final int HALF = 250;

    private static final int CANAL_IN = 94;
    private static final int CANAL_OUT = 105;
    private static final int MOAT_IN = 67;
    private static final int MOAT_OUT = 79;
    private static final int PORTAL_Z = 212;
    private static final int WARD = 66;

    private final Editor e;
    private final World w;
    private final int cx;
    private final int cz;
    private final int by;
    private final CastleSite site;
    private final long seed;
    private final Random r;
    private final boolean[] occ = new boolean[500 * 500];
    private final Editor.Pick stone;
    private final Editor.Pick darkStone;
    private final Editor.Pick plinth;
    private final Editor.Pick redRoof;
    private final Editor.Pick pave;

    public CastleGenerator(World w, int cx, int cz, CastleSite site, long seed) {
        this.w = w;
        this.cx = cx;
        this.cz = cz;
        this.site = site;
        this.by = site.baseY();
        this.seed = seed;
        this.e = new Editor(w, seed);
        this.e.origin(cx, cz);
        this.e.limit(site.lowest(), site.highest());
        this.r = e.rnd;
        this.stone = (x, y, z) -> {
            double d = r.nextDouble();
            return d < 0.58 ? STONE_BRICKS : d < 0.76 ? CRACKED_STONE_BRICKS : d < 0.88 ? POLISHED_ANDESITE
                    : d < 0.95 ? TUFF_BRICKS : ANDESITE;
        };
        this.plinth = (x, y, z) -> r.nextDouble() < 0.8 ? DEEPSLATE_BRICKS : POLISHED_DEEPSLATE;
        this.redRoof = (x, y, z) -> {
            double d = r.nextDouble();
            return d < 0.80 ? RED_NETHER_BRICKS : d < 0.92 ? NETHER_WART_BLOCK : NETHER_BRICKS;
        };
        this.pave = (x, y, z) -> {
            double d = r.nextDouble();
            return d < 0.50 ? STONE_BRICKS : d < 0.75 ? ANDESITE : d < 0.90 ? POLISHED_ANDESITE : CRACKED_STONE_BRICKS;
        };
        this.darkStone = (x, y, z) -> r.nextDouble() < 0.85 ? DEEPSLATE_BRICKS : CRACKED_DEEPSLATE_BRICKS;
    }

    public Editor editor() {
        return e;
    }

    public int[] bounds() {
        return new int[]{cx - HALF, cz - HALF, cx + HALF - 1, cz + HALF - 1};
    }

    public void generate() {
        roads();
        lavaRing(CANAL_IN, CANAL_OUT);
        lavaRing(MOAT_IN, MOAT_OUT);
        innerWard();
        streets();
        marketLines();
        lots();
        outerWall();
        ward();
        castle();
        bridges();
        portal();
        forestFill();
    }

    /** height used for repeating patterns, so the castle looks the same whatever Y it is built at */
    private int level(int y) {
        return y - by + 63;
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    private double hash(int x, int z) {
        long h = seed * 341873128712L + x * 132897987541L + z * 42317861L;
        h ^= h >>> 13;
        h *= 0x5DEECE66DL;
        h ^= h >>> 17;
        return (h & 0xFFFFFF) / (double) 0x1000000;
    }

    private double vnoise(double x, double z) {
        int x0 = (int) Math.floor(x);
        int z0 = (int) Math.floor(z);
        double fx = x - x0;
        double fz = z - z0;
        fx = fx * fx * (3 - 2 * fx);
        fz = fz * fz * (3 - 2 * fz);
        return lerp(lerp(hash(x0, z0), hash(x0 + 1, z0), fx), lerp(hash(x0, z0 + 1), hash(x0 + 1, z0 + 1), fx), fz);
    }

    private double fbm(double x, double z) {
        return vnoise(x, z) * 0.6 + vnoise(x * 2.1, z * 2.1) * 0.3 + vnoise(x * 4.3, z * 4.3) * 0.1;
    }

    private void occupy(int x1, int z1, int x2, int z2) {
        for (int x = Math.max(x1, -HALF); x <= Math.min(x2, HALF - 1); x++)
            for (int z = Math.max(z1, -HALF); z <= Math.min(z2, HALF - 1); z++)
                occ[(x + HALF) * 500 + (z + HALF)] = true;
    }

    private boolean occupied(int x, int z) {
        int ix = x + HALF;
        int iz = z + HALF;
        return ix < 0 || iz < 0 || ix >= 500 || iz >= 500 || occ[ix * 500 + iz];
    }

    @Override
    public void column(Chunk chunk, int ax, int az) {
        int x = ax - cx;
        int z = az - cz;
        int d = Math.max(Math.abs(x), Math.abs(z));
        if (d >= HALF) return;
        int lx = ax & 15;
        int lz = az & 15;
        int ground;
        int surf;
        if (site.nether()) {
            // the height map would return the bedrock ceiling, so look for ground downwards from the castle floor
            ground = by;
            while (ground >= site.lowest()) {
                Material m = chunk.getBlock(lx, ground, lz).getType();
                if (!m.isAir() && m != LAVA) break;
                ground--;
            }
            surf = Math.min(site.highest(), by + CastleSite.ABOVE);
        } else {
            ground = w.getHighestBlockYAt(ax, az, HeightMap.OCEAN_FLOOR);
            surf = w.getHighestBlockYAt(ax, az);
        }
        double k = 1.0;
        if (d > 232) {
            double t = (HALF - d) / 18.0;
            k = t * t * (3 - 2 * t);
        }
        int t = Math.max(site.lowest() + 2, (int) Math.round(lerp(ground, by, k)));
        for (int y = t + 1; y <= surf; y++) {
            Block b = chunk.getBlock(lx, y, lz);
            Material m = b.getType();
            if (!m.isAir() && m != BEDROCK) b.setType(AIR, false);
        }
        for (int y = Math.max(site.lowest(), Math.max(ground + 1, t - 80)); y < t; y++)
            chunk.getBlock(lx, y, lz).setType(NETHERRACK, false);
        chunk.getBlock(lx, t - 1, lz).setType(NETHERRACK, false);
        chunk.getBlock(lx, t - 2, lz).setType(NETHERRACK, false);
        double n = fbm(x * 0.045, z * 0.045);
        Material top;
        if (d < 100 && n > 0.55) top = BLACKSTONE;
        else if (n < 0.2) top = WARPED_NYLIUM;
        else if (n < 0.78) top = CRIMSON_NYLIUM;
        else top = NETHERRACK;
        chunk.getBlock(lx, t, lz).setType(top, false);
        if (k >= 1.0 && !occupied(x, z) && (top == CRIMSON_NYLIUM || top == WARPED_NYLIUM)) {
            double h = hash(ax * 7 + 3, az * 13 + 5);
            if (h < 0.05) {
                Material plant = top == CRIMSON_NYLIUM
                        ? (h < 0.02 ? CRIMSON_FUNGUS : CRIMSON_ROOTS)
                        : (h < 0.02 ? WARPED_FUNGUS : (h < 0.035 ? WARPED_ROOTS : NETHER_SPROUTS));
                chunk.getBlock(lx, t + 1, lz).setType(plant, false);
            }
        }
    }

    private void lamp(int x, int z) {
        e.box(x, by + 1, z, x, by + 4, z, CRIMSON_FENCE);
        e.set(x, by + 5, z, LANTERN);
    }

    private BlockData roadTile(int lat) {
        if (Math.abs(lat) == 5) return e.data(POLISHED_BASALT);
        double d = r.nextDouble();
        return e.data(d < 0.62 ? STONE_BRICKS : d < 0.82 ? ANDESITE : d < 0.93 ? POLISHED_ANDESITE : CRACKED_STONE_BRICKS);
    }

    private boolean roadZone(int t) {
        int a = Math.abs(t);
        return !(a <= MOAT_OUT || (a >= CANAL_IN && a <= CANAL_OUT));
    }

    private void roads() {
        for (int t = -239; t <= 239; t++) {
            if (!roadZone(t)) continue;
            for (int lat = -5; lat <= 5; lat++) {
                e.set(lat, by, t, roadTile(lat));
                e.set(t, by, lat, roadTile(lat));
            }
        }
        occupy(-6, -239, 6, 239);
        occupy(-239, -6, 239, 6);
        for (int t = -236; t <= 236; t += 12) {
            if (!roadZone(t)) continue;
            lamp(6, t);
            lamp(-6, t);
            lamp(t, 6);
            lamp(t, -6);
        }
    }

    private boolean nearBridge(int c) {
        int a = Math.abs(c);
        return a <= 7 || (a >= 50 && a <= 60);
    }

    private void lavaRing(int in, int out) {
        for (int x = -out; x <= out; x++)
            for (int z = -out; z <= out; z++) {
                int d = Math.max(Math.abs(x), Math.abs(z));
                if (d < in || d > out) continue;
                e.set(x, by - 6, z, BLACKSTONE);
                for (int y = by - 5; y <= by - 2; y++) e.set(x, y, z, LAVA);
                e.set(x, by - 1, z, AIR);
                e.set(x, by, z, AIR);
            }
        for (int d : new int[]{in - 1, out + 1})
            for (int x = -d; x <= d; x++)
                for (int z = -d; z <= d; z++) {
                    if (Math.max(Math.abs(x), Math.abs(z)) != d || ((x + z) & 1) != 0) continue;
                    int along = Math.abs(x) == d ? z : x;
                    if (!nearBridge(along)) e.set(x, by + 1, z, NETHER_BRICK_FENCE);
                }
        occupy(-out, -out, out, out);
    }

    private void innerWard() {
        for (int x = -93; x <= 93; x++)
            for (int z = -93; z <= 93; z++) {
                int d = Math.max(Math.abs(x), Math.abs(z));
                if (d <= MOAT_OUT || d >= CANAL_IN) continue;
                if (Math.abs(x) <= 6 || Math.abs(z) <= 6) continue;
                e.set(x, by, z, ((Math.abs(x) / 4 + Math.abs(z) / 4) & 1) == 0 ? POLISHED_BLACKSTONE : DEEPSLATE_TILES);
            }
        occupy(-93, -93, 93, 93);
        for (int sx = -1; sx <= 1; sx += 2)
            for (int sz = -1; sz <= 1; sz += 2) {
                obelisk(sx * 86, sz * 40, 16);
                obelisk(sx * 40, sz * 86, 16);
            }
    }

    private void obelisk(int x, int z, int h) {
        e.cyl(x, z, 2, by + 1, by + 2, POLISHED_BLACKSTONE_BRICKS);
        e.cone(x, z, 2, by + 3, h, Editor.m(BLACKSTONE));
        e.set(x, by + 3 + h, z, SHROOMLIGHT);
        for (int dx = -2; dx <= 2; dx += 4)
            for (int dz = -2; dz <= 2; dz += 4) {
                e.box(x + dx, by + 1, z + dz, x + dx, by + 2, z + dz, BLACKSTONE_WALL);
                e.set(x + dx, by + 3, z + dz, SOUL_LANTERN);
            }
    }

    private boolean inPortalBox(int x, int z) {
        return z >= 140 && Math.abs(x) <= 62;
    }

    private void tryStreet(int x, int z) {
        int d = Math.max(Math.abs(x), Math.abs(z));
        if (d < 106 || d > 238 || Math.abs(x) <= 6 || Math.abs(z) <= 6 || inPortalBox(x, z)) return;
        double v = r.nextDouble();
        e.set(x, by, z, v < 0.55 ? COBBLED_DEEPSLATE : v < 0.9 ? DEEPSLATE_TILES : GRAVEL);
        occupy(x, z, x, z);
    }

    private void streets() {
        for (int k = -12; k <= 11; k++) {
            int c = 10 + 20 * k;
            for (int t = -239; t <= 239; t++)
                for (int wd = -1; wd <= 1; wd++) {
                    tryStreet(t, c + wd);
                    tryStreet(c + wd, t);
                }
        }
    }

    private void lots() {
        for (int i = -11; i <= 11; i++)
            for (int j = -11; j <= 11; j++) {
                if (i == 0 || j == 0 || Math.max(Math.abs(i), Math.abs(j)) < 6) continue;
                int x = 20 * i;
                int z = 20 * j;
                if (inPortalBox(x, z)) continue;
                double n = fbm(i * 0.33 + 11, j * 0.33 + 7);
                double h = hash(i * 31 + 5, j * 17 + 3);
                if (n > 0.66) forestLot(x, z);
                else if (h < 0.035) rockLot(x, z);
                else if (j > 0) market(x, z);
                else if (i > 0) residential(x, z);
                else military(x, z);
                if (Math.abs(i) % 2 == 0 && Math.abs(j) % 2 == 0) lamp(x + 8, z + 8);
            }
        for (int sx = -1; sx <= 1; sx += 2)
            for (int sz = -1; sz <= 1; sz += 2) {
                for (int t : new int[]{130, 180, 225}) {
                    guardTower(sx * 10, sz * t, 14);
                    guardTower(sz * t, sx * 10, 14);
                }
            }
    }

    private void rockLot(int x, int z) {
        rock(x, z);
        for (int i = 0; i < 3; i++) tree(x + r.nextInt(15) - 7, z + r.nextInt(15) - 7, r.nextInt(3) != 0, 0);
        occupy(x - 7, z - 7, x + 7, z + 7);
    }

    private void rock(int x, int z) {
        int rad = 6;
        for (int dx = -rad; dx <= rad; dx++)
            for (int dz = -rad; dz <= rad; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                double hh = 9 - d * 1.35 + (hash(x + dx, z + dz) - 0.5) * 2.4;
                int ht = (int) Math.round(hh);
                for (int y = 1; y <= ht; y++) {
                    double v = r.nextDouble();
                    Material m = v < 0.45 ? BLACKSTONE : v < 0.8 ? BASALT : SMOOTH_BASALT;
                    if (y >= ht - 2 && v > 0.78 && d < 5) m = MAGMA_BLOCK;
                    e.set(x + dx, by + y, z + dz, m);
                }
            }
        for (int y = 3; y <= 8; y++) {
            e.set(x + 1, by + y, z + 2, MAGMA_BLOCK);
            e.set(x + 1, by + y, z + 3, MAGMA_BLOCK);
        }
    }

    private void market(int x, int z) {
        e.boxP(x - 7, by, z - 7, x + 7, by, z + 7, (a, b, c) -> {
            double d = r.nextDouble();
            return d < 0.45 ? POLISHED_BLACKSTONE : d < 0.85 ? COBBLED_DEEPSLATE : CRYING_OBSIDIAN;
        });
        occupy(x - 7, z - 7, x + 7, z + 7);
        int v = r.nextInt(10);
        if (v == 0) {
            beaconPlaza(x, z);
            return;
        }
        int skip = v <= 3 ? r.nextInt(4) : -1;
        int[][] spots = {{-4, -4}, {4, -4}, {-4, 4}, {4, 4}};
        for (int i = 0; i < 4; i++) {
            if (i == skip) {
                tree(x + spots[i][0], z + spots[i][1], r.nextInt(5) != 0, 0);
                continue;
            }
            tent(x + spots[i][0], z + spots[i][1]);
        }
        if (skip < 0) {
            lamp(x, z);
            e.set(x + 2, by + 1, z, BARREL);
            e.set(x - 2, by + 1, z, HAY_BLOCK);
        }
    }

    private void beaconPlaza(int x, int z) {
        e.boxP(x - 6, by, z - 6, x + 6, by, z + 6, (a, b, c) -> (Math.abs(a - x) + Math.abs(c - z)) % 4 == 0 ? RED_NETHER_BRICKS : POLISHED_BLACKSTONE_BRICKS);
        beacon(x, z, ORANGE_STAINED_GLASS);
        for (int dx = -4; dx <= 4; dx += 8)
            for (int dz = -4; dz <= 4; dz += 8) lamp(x + dx, z + dz);
    }

    private void beacon(int x, int z, Material tint) {
        e.box(x - 1, by, z - 1, x + 1, by, z + 1, IRON_BLOCK);
        e.set(x, by + 1, z, BEACON);
        e.set(x, by + 2, z, tint);
        occupy(x - 2, z - 2, x + 2, z + 2);
    }

    private void marketLines() {
        for (int ki = -12; ki <= 11; ki++)
            for (int kj = 5; kj <= 11; kj++) {
                int cx = 10 + 20 * ki;
                int cz = 10 + 20 * kj;
                if (Math.abs(cx) > 236 || cz > 236 || inPortalBox(cx, cz)) continue;
                e.box(cx, by + 1, cz, cx, by + 9, cz, CRIMSON_STEM);
                e.set(cx, by + 10, cz, LANTERN);
                if (cx + 20 <= 236 && !inPortalBox(cx + 20, cz)) fenceRun(cx, cz, 1, 0);
                if (cz + 20 <= 236 && !inPortalBox(cx, cz + 20)) fenceRun(cx, cz, 0, 1);
            }
    }

    private void fenceRun(int cx, int cz, int dx, int dz) {
        List<int[]> rope = new ArrayList<>();
        int prev = by + 9;
        for (int i = 1; i < 20; i++) {
            int y = by + 9 - (int) Math.round(2 * Math.sin(Math.PI * i / 20.0));
            if (y < prev) rope.add(new int[]{cx + dx * i, prev, cz + dz * i});
            if (y > prev) rope.add(new int[]{cx + dx * (i - 1), y, cz + dz * (i - 1)});
            rope.add(new int[]{cx + dx * i, y, cz + dz * i});
            prev = y;
        }
        e.rail(CRIMSON_FENCE, rope);
    }

    private void tent(int tx, int tz) {
        for (int dx = -3; dx <= 3; dx += 6)
            for (int dz = -2; dz <= 2; dz += 4)
                e.box(tx + dx, by + 1, tz + dz, tx + dx, by + 3, tz + dz, CRIMSON_FENCE);
        Material[][] trades = {
                {LANTERN, CANDLE, SOUL_LANTERN, CANDLE, LANTERN},                    // chandler
                {BREWING_STAND, POTTED_WARPED_FUNGUS, BREWING_STAND, POTTED_CRIMSON_FUNGUS, BREWING_STAND}, // alchemist
                {HAY_BLOCK, AIR, CAKE, AIR, HAY_BLOCK}};                             // baker: flour sacks and one cake
        int[] roll = new int[5];
        for (int i = 0; i < 5; i++) roll[i] = r.nextInt(6);   // same draw count as before: the town layout is unchanged
        Material[] wares = trades[roll[0] % trades.length];
        for (int dx = -2; dx <= 2; dx++) {
            e.set(tx + dx, by + 1, tz, dx % 2 == 0 ? BARREL : CRIMSON_PLANKS);
            e.set(tx + dx, by + 2, tz, wares[dx + 2]);
        }
        for (int i = 0; i <= 3; i++) {
            for (int dx = -3; dx <= 3; dx++) {
                Material m = (dx & 1) == 0 ? RED_NETHER_BRICKS : WHITE_WOOL;
                e.set(tx + dx, by + 4 + i, tz - 3 + i, m);
                e.set(tx + dx, by + 4 + i, tz + 3 - i, m);
                if (i > 0) {
                    e.set(tx + dx, by + 3 + i, tz - 3 + i, m);
                    e.set(tx + dx, by + 3 + i, tz + 3 - i, m);
                }
            }
        }
    }

    private void residential(int x, int z) {
        int s = z < 0 ? 1 : -1;
        int wd = r.nextBoolean() ? 9 : 11;
        int dp = r.nextBoolean() ? 7 : 9;
        for (int t = -7; t <= 7; t++) {
            if (!(t == 0)) {
                e.set(x + t, by + 1, z - 7, NETHER_BRICK_FENCE);
                e.set(x + t, by + 1, z + 7, NETHER_BRICK_FENCE);
            }
            e.set(x - 7, by + 1, z + t, NETHER_BRICK_FENCE);
            e.set(x + 7, by + 1, z + t, NETHER_BRICK_FENCE);
        }
        e.set(x, by + 1, z + s * 7, AIR);
        for (int t = 3; t <= 7; t++) e.set(x, by, z + s * t, POLISHED_BASALT);
        building(x, z, wd, dp, 4, s, CRIMSON_PLANKS, STRIPPED_CRIMSON_STEM, NETHER_BRICK_STAIRS, RED_NETHER_BRICKS, 0);
        occupy(x - 7, z - 7, x + 7, z + 7);
    }

    private void military(int x, int z) {
        int s = z < 0 ? 1 : -1;
        int roll = r.nextInt(3);
        if (roll == 0) {
            building(x, z, 13, 9, 5, s, DEEPSLATE_BRICKS, POLISHED_BLACKSTONE_BRICKS, DEEPSLATE_TILE_STAIRS, DEEPSLATE_TILES, 1);
        } else if (roll == 1) {
            building(x, z, 9, 7, 5, s, DEEPSLATE_BRICKS, POLISHED_BLACKSTONE_BRICKS, DEEPSLATE_TILE_STAIRS, DEEPSLATE_TILES, 2);
        } else {
            e.boxP(x - 7, by, z - 7, x + 7, by, z + 7, (a, b, c) -> r.nextBoolean() ? COARSE_DIRT : GRAVEL);
            for (int dx = -5; dx <= 5; dx += 5) {
                e.box(x + dx, by + 1, z - 4, x + dx, by + 2, z - 4, BLACKSTONE_WALL);
                e.set(x + dx, by + 3, z - 4, HAY_BLOCK);
                e.set(x + dx, by + 1, z + 4, ANVIL);
            }
            e.set(x, by + 1, z, SOUL_CAMPFIRE);
            for (int dx = -6; dx <= 6; dx += 12) {
                e.box(x + dx, by + 1, z + 6, x + dx, by + 6, z + 6, BLACKSTONE_WALL);
                e.set(x + dx, by + 7, z + 6, RED_WOOL);
            }
        }
        occupy(x - 7, z - 7, x + 7, z + 7);
    }

    private void forestLot(int x, int z) {
        int n = 2 + r.nextInt(3);
        for (int i = 0; i < n; i++) {
            int tx = x + r.nextInt(11) - 5;
            int tz = z + r.nextInt(11) - 5;
            tree(tx, tz, r.nextInt(3) == 0, r.nextInt(8) == 0 ? 2 : r.nextInt(5) == 0 ? 1 : 0);
        }
        for (int i = 0; i < 3; i++) {
            int bx = x + r.nextInt(13) - 6;
            int bz = z + r.nextInt(13) - 6;
            e.cyl(bx, bz, 1, by + 1, by + 1, r.nextBoolean() ? BASALT : BLACKSTONE);
            e.set(bx, by + 2, bz, SHROOMLIGHT);
        }
        occupy(x - 7, z - 7, x + 7, z + 7);
    }

    private void forestFill() {
        for (int i = 0; i < 900; i++) {
            int x = r.nextInt(460) - 230;
            int z = r.nextInt(460) - 230;
            int d = Math.max(Math.abs(x), Math.abs(z));
            boolean swQuad = x < -110 && z > 110;
            boolean rim = d > 224;
            boolean dense = fbm(x * 0.03 + 50, z * 0.03 + 90) > 0.58;
            if ((!swQuad && !rim && !dense) || occupied(x, z) || inPortalBox(x, z) || d < 108) continue;
            tree(x, z, r.nextInt(5) < 2, r.nextInt(9) == 0 ? 2 : r.nextInt(6) == 0 ? 1 : 0);
            occupy(x - 1, z - 1, x + 1, z + 1);
        }
    }

    private void tree(int x, int z, boolean warped, int size) {
        Material stem = warped ? WARPED_STEM : CRIMSON_STEM;
        Material wart = warped ? WARPED_WART_BLOCK : NETHER_WART_BLOCK;
        int h = size == 2 ? 24 + r.nextInt(8) : size == 1 ? 14 + r.nextInt(8) : 6 + r.nextInt(6);
        int rad = size == 2 ? 12 : size == 1 ? 8 : 4;
        int tw = size == 2 ? 2 : size == 1 ? 1 : 0;
        int span = size == 2 ? 3 : 2;
        e.box(x, by + 1, z, x + tw, by + h, z + tw, stem);
        int top = by + h;
        for (int dy = -span; dy <= span; dy++) {
            int rr = rad - Math.abs(dy) * (size >= 1 ? 2 : 1);
            if (rr < 1) continue;
            for (int dx = -rr; dx <= rr; dx++)
                for (int dz = -rr; dz <= rr; dz++) {
                    if (dx * dx + dz * dz > rr * rr + rr * 0.6) continue;
                    if (dy <= 0 && dx >= 0 && dx <= tw && dz >= 0 && dz <= tw) continue;
                    double v = r.nextDouble();
                    e.set(x + dx, top + dy, z + dz, v < 0.06 ? SHROOMLIGHT : wart);
                    if (dy == -span && v > 0.88) e.set(x + dx, top + dy - 1, z + dz, warped ? WARPED_WART_BLOCK : WEEPING_VINES);
                }
        }
    }

    private void building(int x, int z, int w, int d, int h, int s, Material wall, Material beam,
                          Material roofStair, Material ridge, int kind) {
        int x1 = x - w / 2;
        int x2 = x + w / 2;
        int z1 = z - d / 2;
        int z2 = z + d / 2;
        e.box(x1, by, z1, x2, by, z2, BLACKSTONE);
        e.boxP(x1, by + 1, z1, x2, by + h, z2, (a, b, c) -> {
            boolean cornerX = a == x1 || a == x2;
            boolean cornerZ = c == z1 || c == z2;
            if (cornerX && cornerZ) return beam;
            if (b == by + h) return beam;
            return wall;
        });
        e.box(x1 + 1, by + 1, z1 + 1, x2 - 1, by + h, z2 - 1, AIR);
        e.box(x1 + 1, by, z1 + 1, x2 - 1, by, z2 - 1, kind == 0 ? DARK_OAK_PLANKS : POLISHED_BLACKSTONE_BRICKS);
        int zf = s > 0 ? z2 : z1;
        int zb = s > 0 ? z1 : z2;
        e.door(kind == 0 ? CRIMSON_DOOR : DARK_OAK_DOOR, x, by + 1, zf, s > 0 ? BlockFace.SOUTH : BlockFace.NORTH);
        e.set(x + 2, by + 3, zf + s, SOUL_LANTERN);
        e.box(x + 2, by + 1, zf + s, x + 2, by + 2, zf + s, CRIMSON_FENCE);
        for (int dx = -2; dx <= 2; dx += 4) {
            e.box(x + dx, by + 2, zf, x + dx, by + 3, zf, RED_STAINED_GLASS);
            e.box(x + dx, by + 2, zb, x + dx, by + 3, zb, RED_STAINED_GLASS);
        }
        e.box(x1, by + 2, z, x1, by + 3, z, RED_STAINED_GLASS);
        e.box(x2, by + 2, z, x2, by + 3, z, RED_STAINED_GLASS);
        int zi = s > 0 ? z1 + 1 : z2 - 1;      // row against the back wall
        BlockFace back = s > 0 ? BlockFace.NORTH : BlockFace.SOUTH;
        BlockFace front = back.getOppositeFace();
        if (kind == 0) {
            // home: bed and night light in one back corner, kitchen in the other, table by the side wall
            e.bed(RED_BED, x1 + 1, by + 1, zi, back);
            e.set(x1 + 2, by + 1, zi, BLACKSTONE_WALL);
            e.set(x1 + 2, by + 2, zi, LANTERN);
            e.set(x2 - 1, by + 1, zi, e.dir(FURNACE, front));
            e.set(x2 - 2, by + 1, zi, CRAFTING_TABLE);
            e.set(x2 - 3, by + 1, zi, WATER_CAULDRON);
            e.set(x2 - 1, by + 1, z, e.slab(CRIMSON_SLAB, true));
            e.set(x2 - 1, by + 2, z, candle(2));
            e.set(x2 - 2, by + 1, z, e.stair(CRIMSON_STAIRS, BlockFace.WEST, false));
            e.set(x2 - 1, by + 1, z + s, e.stair(CRIMSON_STAIRS, front, false));
            e.box(x - 1, by + 1, z, x + 1, by + 1, z + s, RED_CARPET);
            e.set(x, by + h, z, e.lantern(LANTERN, true));
        } else if (kind == 1) {
            // barracks: a row of bunks with night stands, a mess table and an armour stand by the door
            for (int bx = x1 + 1; bx <= x2 - 1; bx += 3) {
                e.bed(RED_BED, bx, by + 1, zi, back);
                e.set(bx + 1, by + 1, zi, BLACKSTONE_WALL);
                e.set(bx + 1, by + 2, zi, SOUL_LANTERN);
            }
            for (int tx = x1 + 2; tx <= x1 + 4; tx++) {
                e.set(tx, by + 1, z + s, e.slab(CRIMSON_SLAB, true));
                e.set(tx, by + 1, z + s * 2, e.stair(CRIMSON_STAIRS, front, false));
            }
            e.set(x1 + 3, by + 2, z + s, candle(3));
            for (int tx = x2 - 3; tx <= x2 - 1; tx += 2) {
                e.set(tx, by + 1, zf - s, CHISELED_POLISHED_BLACKSTONE);
                e.set(tx, by + 2, zf - s, NETHER_BRICK_FENCE);
                e.set(tx, by + 3, zf - s, SKELETON_SKULL);
            }
            e.box(x, by + 1, zi + s * 2, x, by + 1, zf - s, RED_CARPET);
            e.set(x - 3, by + h, z, e.lantern(SOUL_LANTERN, true));
            e.set(x + 3, by + h, z, e.lantern(SOUL_LANTERN, true));
        } else {
            // smithy: hot work along the back wall, finishing bench and supplies at the sides
            e.set(x1 + 1, by + 1, zi, e.dir(BLAST_FURNACE, front));
            e.set(x1 + 2, by + 1, zi, LAVA_CAULDRON);
            e.set(x1 + 3, by + 1, zi, WATER_CAULDRON);
            e.set(x1 + 2, by + 1, zi + s * 2, ANVIL);
            e.set(x1 + 5, by + 1, zi, SMITHING_TABLE);
            e.set(x2 - 1, by + 1, zi, BARREL);
            e.set(x2 - 1, by + 2, zi, BARREL);
            e.set(x2 - 1, by + 1, z, e.floorGrindstone(front));
            e.set(x, by + h, z, e.lantern(SOUL_LANTERN, true));
        }
        e.set(x1 + 1, by + 1, zf - s, CRIMSON_FENCE);
        e.set(x1 + 1, by + 2, zf - s, LANTERN);
        e.boxP(x1, by + h + 1, z1, x2, by + h + 1, z2, (a, b, c) -> wall);
        e.gable(x1, z1, x2, z2, by + h + 2, roofStair, ridge);
    }

    private BlockData candle(int count) {
        Candle c = (Candle) CANDLE.createBlockData();
        c.setCandles(count);
        c.setLit(true);
        return c;
    }

    private void guardTower(int x, int z, int h) {
        int r3 = 3;
        e.cyl(x, z, r3, by + 1, by + h + 1, stone);
        e.cyl(x, z, r3 - 1, by + 1, by + h + 1, AIR);
        e.ring(x, z, r3, by + 1, by + 3, Editor.m(POLISHED_BLACKSTONE_BRICKS));
        e.cyl(x, z, r3, by, by, BLACKSTONE);
        e.cyl(x, z, r3 - 1, by + h, by + h, POLISHED_BLACKSTONE_BRICKS);
        boolean southDoor = Math.abs(x) <= Math.abs(z) && z < 0;
        int lz = southDoor ? z - 2 : z + 2;
        e.set(x, by + h, lz, AIR);
        for (int y = by + 1; y <= by + h + 1; y++) {
            Ladder l = (Ladder) LADDER.createBlockData();
            l.setFacing(southDoor ? BlockFace.SOUTH : BlockFace.NORTH);
            e.set(x, y, lz, l);
        }
        for (int dx = -3; dx <= 3; dx++)
            for (int dz = -3; dz <= 3; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 <= 12 && d2 > 6 && ((dx + dz) & 1) == 0) e.set(x + dx, by + h + 2, z + dz, POLISHED_BLACKSTONE_BRICKS);
            }
        e.set(x, by + h + 1, southDoor ? z + 1 : z - 1, SOUL_CAMPFIRE);
        int fx = Integer.signum(-x);
        int fz = Integer.signum(-z);
        if (Math.abs(x) > Math.abs(z)) {
            e.box(x + fx * 2, by + 1, z, x + fx * 3, by + 2, z, AIR);
        } else {
            e.box(x, by + 1, z + fz * 2, x, by + 2, z + fz * 3, AIR);
        }
        occupy(x - 4, z - 4, x + 4, z + 4);
    }

    private void tower(int x, int z, int rad, int h, int roofH, int fx, int fz) {
        int ri = rad - 2;
        e.cyl(x, z, rad, by + 1, by + h, stone);
        e.ring(x, z, rad, by + 1, by + 4, Editor.m(POLISHED_BLACKSTONE_BRICKS));
        e.cyl(x, z, ri, by + 1, by + h, AIR);
        e.cyl(x, z, rad, by, by, BLACKSTONE);
        e.ring(x, z, rad + 1, by + h - 1, by + h, Editor.m(POLISHED_BLACKSTONE_BRICKS));
        e.cone(x, z, rad + 1, by + h + 1, roofH, redRoof);
        e.set(x, by + h + 1 + roofH, z, LIGHTNING_ROD);
        for (int y = by + 8; y < by + h - 4; y += 9) {
            for (int sgn = -1; sgn <= 1; sgn += 2) {
                e.box(x + sgn * (rad - 1), y, z, x + sgn * rad, y + 2, z, AIR);
                e.box(x + sgn * rad, y, z, x + sgn * rad, y + 2, z, ((level(y) / 9) & 1) == 0 ? BLACK_STAINED_GLASS : RED_STAINED_GLASS);
                e.box(x, y, z + sgn * (rad - 1), x, y + 2, z + sgn * rad, AIR);
                e.box(x, y, z + sgn * rad, x, y + 2, z + sgn * rad, ((level(y) / 9) & 1) == 0 ? BLACK_STAINED_GLASS : RED_STAINED_GLASS);
            }
        }
        spiral(x, z, ri - 1, by + 1, by + h - 1);
        if (fx != 0) {
            for (int dz = -1; dz <= 1; dz++) e.box(x + fx * (rad - 1), by + 1, z + dz, x + fx * rad, by + 3, z + dz, AIR);
            e.box(x + fx * (rad + 1), by + 1, z + 2, x + fx * (rad + 1), by + 2, z + 2, CRIMSON_FENCE);
            e.set(x + fx * (rad + 1), by + 3, z + 2, SOUL_LANTERN);
        } else {
            for (int dx = -1; dx <= 1; dx++) e.box(x + dx, by + 1, z + fz * (rad - 1), x + dx, by + 3, z + fz * rad, AIR);
            e.box(x + 2, by + 1, z + fz * (rad + 1), x + 2, by + 2, z + fz * (rad + 1), CRIMSON_FENCE);
            e.set(x + 2, by + 3, z + fz * (rad + 1), SOUL_LANTERN);
        }
        occupy(x - rad - 1, z - rad - 1, x + rad + 1, z + rad + 1);
    }

    private void spiral(int x, int z, int rr, int y0, int y1) {
        int per = Math.max(16, (int) Math.round(2 * Math.PI * rr));
        int steps = (y1 - y0) * 2;
        BlockData bottom = e.slab(POLISHED_BLACKSTONE_BRICK_SLAB, false);
        BlockData topSlab = e.slab(POLISHED_BLACKSTONE_BRICK_SLAB, true);
        for (int i = 0; i < steps; i++) {
            double a = i * 2 * Math.PI / per;
            int y = y0 + i / 2;
            for (int wd = 0; wd < 2; wd++) {
                int px = x + (int) Math.round((rr - wd) * Math.cos(a));
                int pz = z + (int) Math.round((rr - wd) * Math.sin(a));
                e.set(px, y, pz, (i & 1) == 0 ? bottom : topSlab);
            }
        }
        for (int y = y0; y <= y1; y++) e.set(x, y, z, level(y) % 6 == 0 ? SHROOMLIGHT : POLISHED_BLACKSTONE_BRICKS);
    }

    private void outerWall() {
        int a = 240;
        int b = 242;
        int hg = 14;
        e.boxP(-b, by + 1, -b, b, by + hg, -a, stone);
        e.boxP(-b, by + 1, a, b, by + hg, b, stone);
        e.boxP(-b, by + 1, -a + 1, -a, by + hg, a - 1, stone);
        e.boxP(a, by + 1, -a + 1, b, by + hg, a - 1, stone);
        e.walls(-b, by + 1, -b, b, by + 3, b, Editor.m(POLISHED_BLACKSTONE_BRICKS));
        for (int t = -b; t <= b; t += 2) {
            e.set(t, by + hg + 1, -b, STONE_BRICKS);
            e.set(t, by + hg + 1, b, STONE_BRICKS);
            e.set(-b, by + hg + 1, t, STONE_BRICKS);
            e.set(b, by + hg + 1, t, STONE_BRICKS);
        }
        for (int lat = -5; lat <= 5; lat++) {
            e.box(lat, by + 1, -b, lat, by + 11, -a, AIR);
            e.box(lat, by + 1, a, lat, by + 11, b, AIR);
            e.box(-b, by + 1, lat, -a, by + 11, lat, AIR);
            e.box(a, by + 1, lat, b, by + 11, lat, AIR);
            e.box(lat, by + 8, -241, lat, by + 11, -241, IRON_BARS);
            e.box(lat, by + 8, 241, lat, by + 11, 241, IRON_BARS);
            e.box(-241, by + 8, lat, -241, by + 11, lat, IRON_BARS);
            e.box(241, by + 8, lat, 241, by + 11, lat, IRON_BARS);
            for (int t = a; t <= b; t++) {
                e.set(lat, by, -t, roadTile(lat));
                e.set(lat, by, t, roadTile(lat));
                e.set(-t, by, lat, roadTile(lat));
                e.set(t, by, lat, roadTile(lat));
            }
        }
        occupy(-HALF, -HALF, HALF - 1, -238);
        occupy(-HALF, 238, HALF - 1, HALF - 1);
        occupy(-HALF, -HALF, -238, HALF - 1);
        occupy(238, -HALF, HALF - 1, HALF - 1);
        for (int sx = -1; sx <= 1; sx += 2)
            for (int sz = -1; sz <= 1; sz += 2) {
                tower(sx * 241, sz * 241, 8, 30, 14, -sx, 0);
                tower(sx * 12, sz * 241, 6, 26, 12, 0, -sz);
                tower(sz * 241, sx * 12, 6, 26, 12, -sz, 0);
                tower(sx * 120, sz * 241, 6, 22, 10, 0, -sz);
                tower(sz * 241, sx * 120, 6, 22, 10, -sz, 0);
            }
    }

    // ------------------------------------------------------------------
    // Castle ward, forecourt and the gothic castle itself
    // (modelled on the reference screenshot: grey stone, crimson spires,
    //  skull-and-banner facade, great pointed gateway, lava forecourt)
    // ------------------------------------------------------------------

    private void ward() {
        e.boxP(-WARD, by, -WARD, WARD, by, WARD, pave);
        for (int z = 33; z <= WARD; z++)
            for (int lat = -5; lat <= 5; lat++) e.set(lat, by, z, roadTile(lat));
        occupy(-WARD, -WARD, WARD, WARD);
        for (int sx = -1; sx <= 1; sx += 2)
            for (int sz = -1; sz <= 1; sz += 2) {
                fountain(sx * 42, sz * 42);
                beacon(sx * 60, sz * 60, ORANGE_STAINED_GLASS);
            }
        pond(-24, 49);
        pond(24, 49);
        for (int z = 38; z <= 64; z += 8) {
            lamp(7, z);
            lamp(-7, z);
        }
    }

    private void pond(int cx, int cz) {
        for (int dx = -12; dx <= 12; dx++)
            for (int dz = -9; dz <= 9; dz++) {
                double d = (dx / 10.0) * (dx / 10.0) + (dz / 8.0) * (dz / 8.0);
                if (d <= 1.0) {
                    e.set(cx + dx, by - 2, cz + dz, BLACKSTONE);
                    e.set(cx + dx, by - 1, cz + dz, BLACKSTONE);
                    e.set(cx + dx, by, cz + dz, LAVA);
                } else if (d <= 1.35) {
                    e.set(cx + dx, by, cz + dz, r.nextBoolean() ? BLACKSTONE : POLISHED_BLACKSTONE_BRICKS);
                }
            }
    }

    private void fountain(int x, int z) {
        e.cyl(x, z, 5, by + 1, by + 2, BLACKSTONE);
        e.cyl(x, z, 4, by + 1, by + 1, LAVA);
        e.cyl(x, z, 4, by + 2, by + 2, AIR);
        e.box(x, by + 1, z, x, by + 6, z, POLISHED_BLACKSTONE_BRICKS);
        e.set(x, by + 7, z, SHROOMLIGHT);
    }

    private void massing(int x1, int z1, int x2, int z2, int h) {
        e.boxP(x1, by + 1, z1, x2, by + h, z2, stone);
        e.walls(x1, by + 1, z1, x2, by + 4, z2, plinth);
        for (int y = by + 12; y < by + h; y += 12) e.walls(x1, y, z1, x2, y, z2, Editor.m(POLISHED_ANDESITE));
    }

    private void crenel(int x1, int z1, int x2, int z2, int y) {
        for (int x = x1; x <= x2; x++)
            for (int z = z1; z <= z2; z++) {
                if (x != x1 && x != x2 && z != z1 && z != z2) continue;
                if (((x + z) & 1) == 0) e.set(x, y, z, STONE_BRICKS);
            }
    }

    private void pinnacle(int x, int z, int y, int h) {
        e.box(x, y, z, x, y + h - 1, z, STONE_BRICKS);
        e.cone(x, z, 1, y + h, 4, redRoof);
    }

    private void needle(int x, int z, int y, int h) {
        e.box(x, y, z, x, y + h - 1, z, STONE_BRICKS);
        for (int i = 3; i < h; i += 4) {
            e.set(x + 1, y + i, z, STONE_BRICK_STAIRS);
            e.set(x - 1, y + i, z, STONE_BRICK_STAIRS);
        }
        e.cone(x, z, 1, y + h, 5, redRoof);
    }

    private void skull(int x, int y, int z, BlockFace f) {
        e.set(x, y, z, e.dir(SKELETON_WALL_SKULL, f));
        e.set(x, y - 1, z, e.dir(RED_WALL_BANNER, f));
    }

    private void window(int x, int y0, int z) {
        window(x, y0, z, 10);
    }

    private void window(int x, int y0, int z, int h) {
        for (int dy = 0; dy < h; dy++)
            for (int dx = -1; dx <= 1; dx++)
                e.set(x + dx, y0 + dy, z, (dx == 0 && dy % 4 == 3) ? STONE_BRICKS : (dy % 5 == 4 ? RED_STAINED_GLASS : BLACK_STAINED_GLASS));
        e.box(x, y0 + h, z, x, y0 + h + 1, z, BLACK_STAINED_GLASS);
        for (int dy = 0; dy < h; dy++) {
            e.set(x - 2, y0 + dy, z, CHISELED_STONE_BRICKS);
            e.set(x + 2, y0 + dy, z, CHISELED_STONE_BRICKS);
        }
        e.set(x - 1, y0 + h, z, CHISELED_STONE_BRICKS);
        e.set(x + 1, y0 + h, z, CHISELED_STONE_BRICKS);
        e.set(x - 1, y0 + h + 1, z, CHISELED_STONE_BRICKS);
        e.set(x + 1, y0 + h + 1, z, CHISELED_STONE_BRICKS);
        e.set(x, y0 + h + 2, z, CHISELED_STONE_BRICKS);
        e.box(x - 2, y0 - 1, z, x + 2, y0 - 1, z, POLISHED_ANDESITE);
    }

    private void roseWindow(int cx, int cy, int z, int rad) {
        for (int dx = -rad; dx <= rad; dx++)
            for (int dy = -rad; dy <= rad; dy++) {
                double d = Math.sqrt(dx * dx + dy * dy);
                if (d > rad + 0.4) continue;
                if (d >= rad - 1) {
                    e.set(cx + dx, cy + dy, z, CHISELED_STONE_BRICKS);
                } else if (d < 1.2) {
                    e.set(cx + dx, cy + dy, z, RED_STAINED_GLASS);
                } else {
                    double ang = Math.atan2(dy, dx) + Math.PI;
                    int sector = (int) (ang / (Math.PI / 6));
                    boolean spoke = Math.abs(ang / (Math.PI / 6) - Math.round(ang / (Math.PI / 6))) < 0.12;
                    e.set(cx + dx, cy + dy, z, spoke ? STONE_BRICKS : ((sector & 1) == 0 ? RED_STAINED_GLASS : BLACK_STAINED_GLASS));
                }
            }
    }

    private void gateway(int zFront, int zBack) {
        for (int dy = 0; dy <= 24; dy++) {
            int half = dy <= 14 ? 5 : Math.max(0, 5 - (dy - 14) / 2);
            e.box(-half, by + 1 + dy, zBack, half, by + 1 + dy, zFront, AIR);
            e.set(-half - 1, by + 1 + dy, zFront, CHISELED_STONE_BRICKS);
            e.set(half + 1, by + 1 + dy, zFront, CHISELED_STONE_BRICKS);
            if (dy >= 16) e.box(-half, by + 1 + dy, zFront - 2, half, by + 1 + dy, zFront - 2, IRON_BARS);
        }
        e.set(0, by + 26, zFront, CHISELED_STONE_BRICKS);
        e.set(0, by + 25, zFront, CHISELED_STONE_BRICKS);
        e.box(-2, by + 1, zBack, 2, by + 1, zFront + 6, RED_CARPET);
        for (int sx = -1; sx <= 1; sx += 2) {
            e.box(sx * 6, by + 1, zFront + 1, sx * 6, by + 5, zFront + 1, POLISHED_BLACKSTONE_BRICKS);
            e.set(sx * 6, by + 6, zFront + 1, SOUL_LANTERN);
        }
    }

    private void slimTower(int x, int z, int rad, int h, int roofH) {
        e.cyl(x, z, rad, by + 1, by + h, stone);
        e.ring(x, z, rad, by + 1, by + 4, plinth);
        for (int y = by + 12; y < by + h - 6; y += 12) {
            e.box(x - rad, y, z, x - rad, y + 3, z, BLACK_STAINED_GLASS);
            e.box(x + rad, y, z, x + rad, y + 3, z, BLACK_STAINED_GLASS);
            e.box(x, y, z - rad, x, y + 3, z - rad, BLACK_STAINED_GLASS);
            e.box(x, y, z + rad, x, y + 3, z + rad, BLACK_STAINED_GLASS);
            e.ring(x, z, rad, y + 6, y + 6, Editor.m(POLISHED_ANDESITE));
        }
        e.ring(x, z, rad + 1, by + h - 1, by + h, stone);
        e.cone(x, z, rad + 1, by + h + 1, roofH, redRoof);
        e.set(x, by + h + 1 + roofH, z, LIGHTNING_ROD);
        occupy(x - rad - 1, z - rad - 1, x + rad + 1, z + rad + 1);
    }

    private void squareTower(int x, int z, int w, int d, int h, int doorSide) {
        int x1 = x - w / 2;
        int x2 = x + w / 2;
        int z1 = z - d / 2;
        int z2 = z + d / 2;
        massing(x1, z1, x2, z2, h);
        e.box(x1 + 1, by + 1, z1 + 1, x2 - 1, by + h - 1, z2 - 1, AIR);
        for (int y = by + 16; y < by + h - 1; y += 16) {
            e.box(x1 + 1, y, z1 + 1, x2 - 1, y, z2 - 1, POLISHED_BLACKSTONE_BRICKS);
            e.set(x, y, z1 + 1, AIR);
        }
        for (int y = by + 1; y < by + h - 1; y++) {
            Ladder l = (Ladder) LADDER.createBlockData();
            l.setFacing(BlockFace.SOUTH);
            e.set(x, y, z1 + 1, l);
        }
        int zf = doorSide > 0 ? z2 : z1;
        e.box(x - 1, by + 1, zf, x + 1, by + 3, zf, AIR);
        e.box(x - 2, by + 1, zf, x - 2, by + 4, zf, CHISELED_STONE_BRICKS);
        e.box(x + 2, by + 1, zf, x + 2, by + 4, zf, CHISELED_STONE_BRICKS);
        e.box(x - 1, by + 4, zf, x + 1, by + 4, zf, CHISELED_STONE_BRICKS);
        for (int y = by + 14; y < by + h - 8; y += 14)
            for (int sx = -1; sx <= 1; sx += 2) {
                e.box(x + sx * 3, y, z2, x + sx * 3, y + 3, z2, BLACK_STAINED_GLASS);
                e.box(x + sx * 3, y, z1, x + sx * 3, y + 3, z1, BLACK_STAINED_GLASS);
            }
        e.boxP(x1, by + h + 1, z1, x2, by + h + 1, z2, stone);
        crenel(x1, z1, x2, z2, by + h + 2);
        for (int cx = x1; cx <= x2; cx += x2 - x1)
            for (int cz = z1; cz <= z2; cz += z2 - z1) {
                e.cyl(cx, cz, 2, by + h - 5, by + h + 8, stone);
                e.cone(cx, cz, 3, by + h + 9, 9, redRoof);
            }
        e.cone(x, z, Math.max(w, d) / 2, by + h + 2, Math.max(w, d) / 2 + 8, redRoof);
        skull(x, by + h - 6, z2 + 1, BlockFace.SOUTH);
        occupy(x1 - 1, z1 - 1, x2 + 1, z2 + 1);
    }

    private void castle() {
        // --- masses -----------------------------------------------------
        massing(-34, -22, 34, 22, 44);            // great hall
        massing(-14, 20, 14, 32, 56);             // gatehouse
        massing(-48, -16, -34, 22, 36);           // west wing
        massing(34, -16, 48, 22, 36);             // east wing
        e.box(-47, by + 1, -15, -35, by + 35, 21, AIR);
        e.box(35, by + 1, -15, 47, by + 35, 21, AIR);
        e.gable(-48, -16, -34, 22, by + 37, RED_NETHER_BRICK_STAIRS, RED_NETHER_BRICKS);
        e.gable(34, -16, 48, 22, by + 37, RED_NETHER_BRICK_STAIRS, RED_NETHER_BRICKS);
        crenel(-34, -22, 34, 22, by + 45);
        e.walls(-34, by + 45, -22, 34, by + 45, 22, Editor.m(STONE_BRICKS));
        e.boxP(-34, by + 44, -22, 34, by + 44, 22, stone);
        crenel(-14, 20, 14, 32, by + 58);
        e.walls(-14, by + 57, 20, 14, by + 57, 32, Editor.m(STONE_BRICKS));

        // --- great central tower ---------------------------------------
        e.boxP(-10, by + 45, -8, 10, by + 96, 12, stone);
        e.box(-8, by + 45, -6, 8, by + 95, 10, AIR);
        for (int y = by + 57; y < by + 96; y += 12) e.walls(-10, y, -8, 10, y, 12, Editor.m(POLISHED_ANDESITE));
        e.cone(0, 2, 12, by + 97, 34, redRoof);
        e.set(0, by + 131, 2, LIGHTNING_ROD);
        for (int cx = -10; cx <= 10; cx += 20)
            for (int cz = -8; cz <= 12; cz += 20) {
                e.cyl(cx, cz, 3, by + 80, by + 104, stone);
                e.cone(cx, cz, 4, by + 105, 13, redRoof);
            }
        for (int wx : new int[]{-5, 5}) {
            window(wx, by + 58, 12);
            window(wx, by + 76, 12);
        }
        skull(0, by + 86, 13, BlockFace.SOUTH);
        skull(-5, by + 92, 13, BlockFace.SOUTH);
        skull(5, by + 92, 13, BlockFace.SOUTH);

        // --- towers -----------------------------------------------------
        squareTower(-56, 14, 14, 14, 58, 1);
        tower(-44, 20, 6, 64, 22, 0, 1);
        slimTower(-30, 10, 4, 84, 28);
        tower(-17, 30, 5, 68, 22, 0, 1);
        tower(17, 30, 5, 68, 22, 0, 1);
        slimTower(30, 8, 4, 84, 28);
        tower(44, 14, 9, 72, 30, 1, 0);
        squareTower(58, 14, 12, 12, 52, 1);
        tower(0, -30, 10, 84, 40, 0, -1);
        tower(-30, -26, 7, 60, 24, 0, -1);
        tower(30, -26, 7, 60, 24, 0, -1);
        slimTower(-16, -32, 4, 72, 26);
        slimTower(16, -32, 4, 72, 26);

        // --- gateway, rose window, facade -------------------------------
        gateway(32, 20);
        roseWindow(0, by + 40, 32, 6);
        for (int sx = -1; sx <= 1; sx += 2) {
            window(sx * 9, by + 28, 32);
            window(sx * 28, by + 14, 22);
            window(sx * 28, by + 30, 22);
            window(sx * 41, by + 3, 22, 6);
            window(sx * 41, by + 15, 22, 6);
            window(sx * 41, by + 27, 22, 6);
            skull(sx * 9, by + 45, 33, BlockFace.SOUTH);
            skull(sx * 28, by + 28, 23, BlockFace.SOUTH);
            skull(sx * 28, by + 43, 23, BlockFace.SOUTH);
            skull(sx * 37, by + 20, 23, BlockFace.SOUTH);
            if (sx > 0) skull(sx * 45, by + 20, 23, BlockFace.SOUTH);
        }
        skull(0, by + 30, 33, BlockFace.SOUTH);
        skull(0, by + 51, 33, BlockFace.SOUTH);
        for (int sx = -1; sx <= 1; sx += 2)
            for (int x : new int[]{24, 32}) {
                e.box(sx * x, by + 1, 23, sx * x, by + 44, 23, STONE_BRICKS);
                pinnacle(sx * x, 23, by + 45, 6);
            }
        for (int sx = -1; sx <= 1; sx += 2)
            for (int sz = -1; sz <= 1; sz += 2) pinnacle(sx * 34, sz * 22, by + 46, 14);
        // slender grey needle spires with crimson tips along the gatehouse, wings and tower crowns
        for (int sx = -1; sx <= 1; sx += 2) {
            needle(sx * 14, 32, by + 58, 16);
            needle(sx * 14, 20, by + 58, 12);
            needle(sx * 48, 22, by + 38, 14);
            needle(sx * 48, -16, by + 38, 14);
            needle(sx * 25, 23, by + 46, 20);
            for (int cz = -8; cz <= 12; cz += 10) needle(sx * 10, cz, by + 97, 8);
        }

        // --- great hall interior ---------------------------------------
        e.box(-32, by + 1, -20, 32, by + 43, 20, AIR);
        e.boxP(-32, by, -20, 32, by, 20, (a, b, c) -> Math.abs(a) <= 3 ? POLISHED_BLACKSTONE_BRICKS
                : (((a + c) & 1) == 0 ? POLISHED_BLACKSTONE : DEEPSLATE_TILES));
        gateway(32, 20);
        for (int x = -24; x <= 24; x += 8)
            for (int sz = -1; sz <= 1; sz += 2) {
                if (x == 0) continue;               // keeps the aisle from the gate to the throne open
                int z = sz * 12;
                for (int y = by + 1; y <= by + 43; y++)
                    e.set(x, y, z, (y == by + 6 || y == by + 18 || y == by + 30) ? SHROOMLIGHT : POLISHED_BLACKSTONE_BRICKS);
                e.set(x, by + 1, z, CHISELED_POLISHED_BLACKSTONE);
            }
        for (int x = -12; x <= 12; x += 12)
            for (int z = -6; z <= 6; z += 12) {
                e.box(x, by + 30, z, x, by + 43, z, IRON_BARS);
                e.set(x, by + 29, z, e.lantern(SOUL_LANTERN, true));
                List<int[]> arms = new ArrayList<>();
                for (int d = -2; d <= 2; d++) {
                    arms.add(new int[]{x + d, by + 32, z});
                    if (d != 0) arms.add(new int[]{x, by + 32, z + d});
                }
                e.rail(IRON_BARS, arms);
                for (int d = -2; d <= 2; d += 4) {
                    e.set(x + d, by + 31, z, e.lantern(SOUL_LANTERN, true));
                    e.set(x, by + 31, z + d, e.lantern(SOUL_LANTERN, true));
                }
            }
        e.box(-2, by + 1, -12, 2, by + 1, 20, RED_CARPET);
        e.box(-3, by + 1, -12, -3, by + 1, 20, BLACK_CARPET);
        e.box(3, by + 1, -12, 3, by + 1, 20, BLACK_CARPET);
        e.box(-9, by + 1, -20, 9, by + 1, -14, POLISHED_BLACKSTONE_BRICKS);
        e.box(-7, by + 2, -20, 7, by + 2, -16, POLISHED_BLACKSTONE_BRICKS);
        e.box(-5, by + 3, -20, 5, by + 3, -18, POLISHED_BLACKSTONE_BRICKS);
        BlockData st = e.stair(POLISHED_BLACKSTONE_BRICK_STAIRS, BlockFace.NORTH, false);
        for (int x = -9; x <= 9; x++) e.set(x, by + 1, -13, st);
        for (int x = -7; x <= 7; x++) e.set(x, by + 2, -15, st);
        for (int x = -5; x <= 5; x++) e.set(x, by + 3, -17, st);
        e.set(0, by + 4, -19, e.stair(RED_NETHER_BRICK_STAIRS, BlockFace.NORTH, false));
        e.box(-2, by + 4, -20, 2, by + 12, -20, POLISHED_BLACKSTONE_BRICKS);
        e.box(-2, by + 6, -20, -2, by + 12, -20, CRYING_OBSIDIAN);
        e.box(2, by + 6, -20, 2, by + 12, -20, CRYING_OBSIDIAN);
        e.box(0, by + 13, -20, 0, by + 17, -20, BLACKSTONE_WALL);
        e.set(-1, by + 4, -19, RED_NETHER_BRICK_SLAB);
        e.set(1, by + 4, -19, RED_NETHER_BRICK_SLAB);
        for (int bx : new int[]{-8, 8}) {
            e.set(bx, by + 1, -10, NETHERITE_BLOCK);
            e.set(bx, by + 2, -10, SOUL_CAMPFIRE);
            e.set(bx, by + 1, 12, NETHERITE_BLOCK);
            e.set(bx, by + 2, 12, SOUL_CAMPFIRE);
        }
        BlockData bannerS = e.dir(RED_WALL_BANNER, BlockFace.SOUTH);
        for (int bx : new int[]{-12, -8, 8, 12}) e.set(bx, by + 14, -20, bannerS);
        for (int bz = -12; bz <= 12; bz += 8) {
            e.set(-32, by + 16, bz, e.dir(RED_WALL_BANNER, BlockFace.EAST));
            e.set(32, by + 16, bz, e.dir(RED_WALL_BANNER, BlockFace.WEST));
        }
        e.box(-7, by + 20, -21, 7, by + 38, -21, BLACK_STAINED_GLASS);
        roseWindow(0, by + 30, -21, 6);
        for (int sx = -1; sx <= 1; sx += 2) {
            obelisk(sx * 20, 46, 12);
            obelisk(sx * 52, -44, 12);
        }
        new CastleInterior(e, w, cx, cz, by).build();
        occupy(-62, -40, 62, 36);
    }

    private void bridges() {
        for (int sign = -1; sign <= 1; sign += 2)
            for (int axisX = 0; axisX <= 1; axisX++) {
                boolean alongX = axisX == 1;
                bridge(alongX, sign, 0, MOAT_IN - 2, MOAT_OUT + 2, 5);
                for (int u : new int[]{-55, 0, 55})
                    bridge(alongX, sign, u, CANAL_IN - 2, CANAL_OUT + 2, u == 0 ? 5 : 3);
            }
    }

    private void bridge(boolean alongX, int sign, int u, int from, int to, int halfW) {
        int len = to - from + 1;
        int hump = Math.max(3, len / 6);
        BlockFace fwd = alongX ? (sign > 0 ? BlockFace.EAST : BlockFace.WEST) : (sign > 0 ? BlockFace.SOUTH : BlockFace.NORTH);
        int prev = by;
        for (int i = 0; i < len; i++) {
            int s = from + i;
            int yd = by + (int) Math.round(hump * Math.sin(Math.PI * (i + 0.5) / len));
            boolean up = yd > prev;
            boolean down = yd < prev;
            for (int lat = -halfW; lat <= halfW; lat++) {
                int x = alongX ? sign * s : u + lat;
                int z = alongX ? u + lat : sign * s;
                e.box(x, yd + 1, z, x, yd + 5, z, AIR);
                boolean edge = Math.abs(lat) == halfW;
                if (!edge && up) e.set(x, yd, z, e.stair(STONE_BRICK_STAIRS, fwd, false));
                else if (!edge && down) e.set(x, yd, z, e.stair(STONE_BRICK_STAIRS, fwd.getOppositeFace(), false));
                else e.set(x, yd, z, edge ? STONE_BRICKS : (Math.abs(lat) == 1 ? CHISELED_STONE_BRICKS : STONE_BRICKS));
                if (edge) {
                    e.set(x, yd + 1, z, STONE_BRICK_WALL);
                    if (i % 6 == 3) {
                        e.set(x, yd + 2, z, STONE_BRICK_WALL);
                        e.set(x, yd + 3, z, LANTERN);
                    }
                }
                if (i < 3 || i >= len - 3) e.box(x, by - 1, z, x, yd - 1, z, STONE_BRICKS);
                if ((i == len / 3 || i == 2 * len / 3) && edge) e.box(x, by - 6, z, x, yd - 1, z, STONE_BRICKS);
            }
            prev = yd;
        }
    }

    private void portal() {
        int pz = PORTAL_Z;
        for (int x = -42; x <= 42; x++)
            for (int z = 148; z <= 232; z++) {
                double dx = x;
                double dz = z - 190;
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > 42.5) continue;
                Material m;
                if (d > 40 || (d > 33 && d < 35)) m = RED_NETHER_BRICKS;
                else if (d < 6) m = GILDED_BLACKSTONE;
                else m = ((int) (d / 4) & 1) == 0 ? POLISHED_BLACKSTONE_BRICKS : POLISHED_BLACKSTONE;
                if (Math.abs(x) > 6 || z > 150) e.set(x, by, z, m);
            }
        occupy(-42, 148, 42, 232);
        e.box(-15, by + 1, pz - 3, 15, by + 3, pz + 3, POLISHED_BLACKSTONE_BRICKS);
        BlockData stairs = e.stair(POLISHED_BLACKSTONE_BRICK_STAIRS, BlockFace.SOUTH, false);
        for (int x = -15; x <= 15; x++) {
            e.set(x, by + 1, pz - 6, stairs);
            e.set(x, by + 1, pz - 5, POLISHED_BLACKSTONE_BRICKS);
            e.set(x, by + 2, pz - 5, stairs);
            e.set(x, by + 1, pz - 4, POLISHED_BLACKSTONE_BRICKS);
            e.set(x, by + 2, pz - 4, POLISHED_BLACKSTONE_BRICKS);
            e.set(x, by + 3, pz - 4, stairs);
        }
        e.box(-14, by + 4, pz - 3, -9, by + 40, pz + 3, POLISHED_BLACKSTONE_BRICKS);
        e.box(9, by + 4, pz - 3, 14, by + 40, pz + 3, POLISHED_BLACKSTONE_BRICKS);
        e.box(-14, by + 26, pz - 3, 14, by + 34, pz + 3, POLISHED_BLACKSTONE_BRICKS);
        e.box(-8, by + 4, pz - 3, 8, by + 25, pz + 3, AIR);
        for (int sx = -1; sx <= 1; sx += 2) {
            e.box(sx * 11, by + 4, pz - 3, sx * 11, by + 40, pz - 3, CRYING_OBSIDIAN);
            e.box(sx * 13, by + 4, pz - 3, sx * 13, by + 40, pz - 3, CHISELED_POLISHED_BLACKSTONE);
            for (int y = by + 8; y <= by + 38; y += 8) e.box(sx * 14, y, pz - 3, sx * 9, y, pz - 3, GILDED_BLACKSTONE);
            e.cone(sx * 12, pz, 6, by + 41, 16, (a, b, c) -> (level(b) & 1) == 0 ? NETHER_BRICKS : RED_NETHER_BRICKS);
            e.cyl(sx * 22, pz, 4, by + 4, by + 36, POLISHED_BLACKSTONE_BRICKS);
            e.cone(sx * 22, pz, 5, by + 37, 18, Editor.m(BLACKSTONE));
            e.set(sx * 22, by + 55, pz, LIGHTNING_ROD);
            e.box(sx * 17, by + 1, pz - 3, sx * 17, by + 2, pz - 3, POLISHED_BLACKSTONE_BRICKS);
            e.box(sx * 17, by + 1, pz + 3, sx * 17, by + 3, pz + 3, POLISHED_BLACKSTONE_BRICKS);
            e.set(sx * 17, by + 4, pz - 3, SOUL_CAMPFIRE);
            e.set(sx * 17, by + 3, pz - 3, NETHERITE_BLOCK);
            e.box(sx * 17, by + 4, pz + 3, sx * 17, by + 4, pz + 3, SHROOMLIGHT);
        }
        e.cone(0, pz, 9, by + 35, 16, (a, b, c) -> (level(b) & 1) == 0 ? NETHER_BRICKS : RED_NETHER_BRICKS);
        e.box(-6, by + 28, pz - 3, 6, by + 32, pz - 3, CRYING_OBSIDIAN);
        e.box(-4, by + 29, pz - 3, 4, by + 31, pz - 3, GILDED_BLACKSTONE);
        for (int x = -8; x <= 8; x++) {
            e.set(x, by + 3, pz, OBSIDIAN);
            e.set(x, by + 25, pz, OBSIDIAN);
        }
        for (int y = by + 3; y <= by + 25; y++) {
            e.set(-8, y, pz, OBSIDIAN);
            e.set(8, y, pz, OBSIDIAN);
        }
        Orientable p = (Orientable) NETHER_PORTAL.createBlockData();
        p.setAxis(Axis.X);
        for (int x = -7; x <= 7; x++)
            for (int y = by + 4; y <= by + 24; y++) e.set(x, y, pz, p);
        for (int x = -30; x <= 30; x += 10) {
            if (Math.abs(x) < 20) continue;
            obelisk(x, pz - 30, 14);
        }
    }
}
