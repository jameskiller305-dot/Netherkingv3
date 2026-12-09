package dev.netherking.build;

import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Rotatable;
import org.bukkit.block.data.type.Candle;
import org.bukkit.block.data.type.Chest;
import org.bukkit.block.data.type.Ladder;

import java.util.ArrayList;
import java.util.List;

import static org.bukkit.Material.*;

/**
 * Furnishes the inside of the castle. Every room has one purpose:
 * great hall and throne (banquets), central tower galleries and observatory,
 * west wing: library / forge and armoury / barracks,
 * east wing: kitchen and dining / royal bedchamber / war council room,
 * gatehouse guard rooms, and the royal storeroom (the only chests in the castle) in the west square tower.
 * Layouts are fixed, nothing is scattered at random, and every small block sits on a full surface.
 * All heights are relative to {@code by}.
 */
final class CastleInterior {

    private static final BlockFace N = BlockFace.NORTH, S = BlockFace.SOUTH, E = BlockFace.EAST, W = BlockFace.WEST;

    private final Editor e;
    private final World w;
    private final int cx, cz, by;
    private final Loot.Pool[] pools = new Loot.Pool[8];
    private int chests;

    CastleInterior(Editor e, World w, int cx, int cz, int by) {
        this.e = e;
        this.w = w;
        this.cx = cx;
        this.cz = cz;
        this.by = by;
        for (int s = 0; s < 8; s++) if (s != 2) pools[s] = Loot.pool(s);
    }

    void build() {
        hall();
        nave();
        for (int sx = -1; sx <= 1; sx += 2) wing(sx);
        for (int sx = -1; sx <= 1; sx += 2) guardRoom(sx);
        storeroom();
    }

    // ------------------------------------------------------------ furniture

    private void chair(int x, int y, int z, BlockFace back) {
        e.set(x, y, z, e.stair(CRIMSON_STAIRS, back, false));
    }

    /** table tops are upper slabs, so anything standing on them rests flush */
    private void table(int x1, int z1, int x2, int z2, int y) {
        for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++)
            for (int z = Math.min(z1, z2); z <= Math.max(z1, z2); z++) e.set(x, y, z, e.slab(CRIMSON_SLAB, true));
    }

    private void candle(int x, int y, int z, int count) {
        Candle c = (Candle) CANDLE.createBlockData();
        c.setCandles(count);
        c.setLit(true);
        e.set(x, y, z, c);
    }

    private void skullOn(int x, int y, int z, Material skull, BlockFace look) {
        Rotatable r = (Rotatable) skull.createBlockData();
        r.setRotation(look);
        e.set(x, y, z, r);
    }

    private void banner(int x, int y, int z, BlockFace face) {
        e.set(x, y, z, e.dir(RED_WALL_BANNER, face));
    }

    /** wall lamp: a corbel built into the wall with a lantern standing on it */
    private void sconce(int x, int y, int z, BlockFace wall) {
        e.set(x, y, z, e.stair(POLISHED_BLACKSTONE_BRICK_STAIRS, wall, true));
        e.set(x, y + 1, z, SOUL_LANTERN);
    }

    /** lantern on a chain from the ceiling block at {@code ceiling} */
    private void hanging(int x, int z, int lampY, int ceiling) {
        e.box(x, lampY + 1, z, x, ceiling - 1, z, IRON_BARS);
        e.set(x, lampY, z, e.lantern(LANTERN, true));
    }

    /** four-armed iron ring at {@code y} with a lantern under each tip; the chain is drawn by the caller */
    private void ring(int x, int z, int y) {
        List<int[]> arms = new ArrayList<>();
        for (int d = -2; d <= 2; d++) {
            arms.add(new int[]{x + d, y, z});
            if (d != 0) arms.add(new int[]{x, y, z + d});
        }
        e.rail(IRON_BARS, arms);
        for (int d = -2; d <= 2; d += 4) {
            e.set(x + d, y - 1, z, e.lantern(LANTERN, true));
            e.set(x, y - 1, z + d, e.lantern(LANTERN, true));
        }
    }

    private void armorStand(int x, int y, int z, BlockFace look) {
        e.set(x, y, z, CHISELED_POLISHED_BLACKSTONE);
        e.set(x, y + 1, z, NETHER_BRICK_FENCE);
        skullOn(x, y + 2, z, SKELETON_SKULL, look);
    }

    /** carpet with a black border */
    private void rug(int x1, int z1, int x2, int z2, int y) {
        int ax = Math.min(x1, x2), bx = Math.max(x1, x2), az = Math.min(z1, z2), bz = Math.max(z1, z2);
        for (int x = ax; x <= bx; x++)
            for (int z = az; z <= bz; z++)
                e.set(x, y, z, x == ax || x == bx || z == az || z == bz ? BLACK_CARPET : RED_CARPET);
    }

    private void bed(int headX, int y, int headZ, BlockFace towardHead) {
        e.bed(RED_BED, headX, y, headZ, towardHead);
    }

    private void nightStand(int x, int y, int z) {
        e.set(x, y, z, BLACKSTONE_WALL);
        e.set(x, y + 1, z, LANTERN);
    }

    /** a loot chest half; {@code type} joins neighbouring halves into double chests */
    private void lootChest(int x, int y, int z, BlockFace face, Chest.Type type, int sector) {
        Chest c = (Chest) CHEST.createBlockData();
        c.setFacing(face);
        c.setType(type);
        e.set(x, y, z, c);
        final Loot.Pool pool = pools[sector];
        final int off = chests++ * 7;
        e.after(x, z, () -> {
            Block b = w.getBlockAt(cx + x, y, cz + z);
            if (b.getState() instanceof org.bukkit.block.Chest ch) Loot.fill(ch.getBlockInventory(), pool, off);
        });
    }

    // ------------------------------------------------------------ great hall

    private void statue(int x, int z, BlockFace face) {
        e.box(x - 1, by + 1, z - 1, x + 1, by + 1, z + 1, POLISHED_BLACKSTONE_BRICKS);
        e.box(x - 1, by + 2, z - 1, x + 1, by + 3, z + 1, BLACKSTONE);
        e.box(x - 1, by + 4, z, x + 1, by + 5, z, POLISHED_BLACKSTONE);
        e.box(x - 1, by + 6, z - 1, x + 1, by + 8, z + 1, NETHERITE_BLOCK);
        e.box(x - 2, by + 6, z, x - 2, by + 8, z, BLACKSTONE_WALL);
        e.box(x + 2, by + 6, z, x + 2, by + 8, z, BLACKSTONE_WALL);
        e.set(x, by + 9, z, GILDED_BLACKSTONE);
        skullOn(x, by + 10, z, SKELETON_SKULL, face);
        // spear, grounded on the floor
        int sx = x + face.getModX() * 2;
        e.box(sx, by + 1, z, sx, by + 11, z, IRON_BARS);
        e.set(sx, by + 12, z, NETHERITE_BLOCK);
        e.set(x - 1, by + 9, z, RED_CARPET);
        e.set(x + 1, by + 9, z, RED_CARPET);
    }

    private void greatFireplace(int x) {
        e.box(x - 3, by + 1, -20, x + 3, by + 10, -18, NETHER_BRICKS);
        // open firebox with an iron grate
        e.box(x - 1, by + 1, -19, x + 1, by + 3, -18, AIR);
        e.box(x - 1, by + 1, -19, x + 1, by + 1, -19, NETHERRACK);
        e.box(x - 1, by + 2, -19, x + 1, by + 2, -19, FIRE);
        List<int[]> grate = new ArrayList<>();
        for (int d = -1; d <= 1; d++) grate.add(new int[]{x + d, by + 1, -18});
        e.rail(IRON_BARS, grate);
        // mantel shelf
        e.box(x - 2, by + 4, -20, x + 2, by + 4, -18, RED_NETHER_BRICKS);
        for (int d = -3; d <= 3; d++) e.set(x + d, by + 4, -17, e.stair(NETHER_BRICK_STAIRS, N, true));
        e.box(x - 1, by + 10, -20, x + 1, by + 43, -19, NETHER_BRICKS);
        e.set(x, by + 5, -17, e.dir(SKELETON_WALL_SKULL, S));
        banner(x, by + 7, -17, S);
        candle(x - 3, by + 5, -17, 3);
        candle(x + 3, by + 5, -17, 3);
        e.set(x - 2, by + 5, -17, SOUL_LANTERN);
        e.set(x + 2, by + 5, -17, SOUL_LANTERN);
    }

    private void hall() {
        // floor medallion: ring of crying obsidian around a gilded red emblem
        for (int dx = -11; dx <= 11; dx++)
            for (int dz = -11; dz <= 11; dz++) {
                double d = Math.hypot(dx, dz);
                if (d >= 9 && d <= 10.4) e.set(dx, by, dz, CRYING_OBSIDIAN);
                else if (d >= 7.6 && d < 9) e.set(dx, by, dz, GILDED_BLACKSTONE);
                else if (d < 3.4) e.set(dx, by, dz, d < 1.6 ? GILDED_BLACKSTONE : RED_NETHER_BRICKS);
            }
        // two banquet tables, chairs drawn up to them, the same setting on both
        for (int sx = -1; sx <= 1; sx += 2) {
            int tx = sx * 14;
            table(tx, -8, tx, 10, by + 1);
            for (int z = -8; z <= 10; z += 2) {
                chair(tx - 1, by + 1, z, W);
                chair(tx + 1, by + 1, z, E);
            }
            candle(tx, by + 2, -7, 3);
            e.set(tx, by + 2, -5, SOUL_LANTERN);
            candle(tx, by + 2, -3, 2);
            e.set(tx, by + 2, -1, POTTED_CRIMSON_FUNGUS);
            e.set(tx, by + 2, 1, CAKE);
            e.set(tx, by + 2, 3, POTTED_CRIMSON_FUNGUS);
            candle(tx, by + 2, 5, 2);
            e.set(tx, by + 2, 7, SOUL_LANTERN);
            candle(tx, by + 2, 9, 3);
        }
        greatFireplace(-21);
        greatFireplace(21);
        // knight statues along both side walls, banners and skulls above
        for (int sx = -1; sx <= 1; sx += 2)
            for (int z : new int[]{-15, -9, 5, 11}) {
                BlockFace in = sx > 0 ? W : E;
                statue(sx * 29, z, in);
                e.set(sx * 32, by + 18, z, e.dir(SKELETON_WALL_SKULL, in));
                banner(sx * 32, by + 17, z, in);
            }
        for (int sx = -1; sx <= 1; sx += 2)
            for (int z = -18; z <= 18; z += 6) {
                if (Math.abs(z) < 3) continue;
                sconce(sx * 32, by + 6, z, sx > 0 ? E : W);
                sconce(sx * 32, by + 24, z, sx > 0 ? E : W);
            }
        // great doorways to the wings, framed in chiselled stone with banners
        for (int sx = -1; sx <= 1; sx += 2) {
            e.box(sx * 33, by + 1, -1, sx * 34, by + 4, 1, AIR);
            for (int y = by + 1; y <= by + 5; y++) {
                e.set(sx * 33, y, -2, CHISELED_STONE_BRICKS);
                e.set(sx * 33, y, 2, CHISELED_STONE_BRICKS);
            }
            e.box(sx * 33, by + 5, -2, sx * 33, by + 5, 2, CHISELED_STONE_BRICKS);
            banner(sx * 32, by + 4, -2, sx > 0 ? W : E);
            banner(sx * 32, by + 4, 2, sx > 0 ? W : E);
        }
        // glowing crimson ceiling frieze
        for (int x = -32; x <= 32; x += 4) {
            e.set(x, by + 43, -20, SHROOMLIGHT);
            e.set(x, by + 43, 20, SHROOMLIGHT);
        }
    }

    // ------------------------------------------------------------ central nave (open to the great tower)

    private void nave() {
        // open the hall ceiling into the tower shaft, keeping two beams for the hall chandeliers
        e.box(-8, by + 44, -6, 8, by + 44, 10, AIR);
        e.box(-8, by + 44, -6, 8, by + 44, -6, POLISHED_BLACKSTONE_BRICKS);
        e.box(-8, by + 44, 6, 8, by + 44, 6, POLISHED_BLACKSTONE_BRICKS);
        for (int f : new int[]{60, 78, 90}) {
            for (int x = -8; x <= 8; x++)
                for (int z = -6; z <= 10; z++) {
                    if (Math.abs(x) < 6 && z > -4 && z < 8) continue;
                    e.set(x, by + f, z, ((x + z) & 1) == 0 ? POLISHED_BLACKSTONE_BRICKS : CRIMSON_PLANKS);
                }
            // one continuous balustrade around the opening
            List<int[]> rail = new ArrayList<>();
            for (int x = -6; x <= 6; x++)
                for (int z = -4; z <= 8; z++)
                    if (Math.abs(x) == 6 || z == -4 || z == 8) rail.add(new int[]{x, by + f + 1, z});
            e.rail(BLACKSTONE_WALL, rail);
            for (int x = -6; x <= 6; x += 6)
                for (int z = -4; z <= 8; z += 6)
                    if (x != 0 || z != 2) e.set(x, by + f + 2, z, SOUL_LANTERN);
            e.box(-5, by + f, -3, 5, by + f, 7, AIR);
        }
        // ladder shaft from the hall floor to the observatory
        for (int y = by + 1; y <= by + 95; y++) {
            e.set(7, y, -5, POLISHED_BLACKSTONE_BRICKS);
            Ladder l = (Ladder) LADDER.createBlockData();
            l.setFacing(W);
            e.set(6, y, -5, l);
        }
        // one great chain from the tower roof carrying three lamp rings
        e.box(0, by + 50, 2, 0, by + 95, 2, IRON_BARS);
        for (int y : new int[]{50, 68, 84}) ring(0, 2, by + y);
        e.set(0, by + 49, 2, e.lantern(SOUL_LANTERN, true));
        // observatory study
        for (int z = -2; z <= 6; z++) {
            if (z == 2) continue;
            e.set(-8, by + 91, z, BOOKSHELF);
            e.set(-8, by + 92, z, BOOKSHELF);
        }
        e.set(-8, by + 91, 2, ENCHANTING_TABLE);
        table(8, 1, 8, 3, by + 91);
        candle(8, by + 92, 1, 3);
        e.set(8, by + 92, 3, POTTED_WARPED_FUNGUS);
        chair(7, by + 91, 2, W);
        e.set(7, by + 91, 5, e.dir(LECTERN, W));
        banner(0, by + 92, 10, N);
        e.set(5, by + 61, 10, e.dir(SKELETON_WALL_SKULL, N));
        e.set(-5, by + 61, 10, e.dir(SKELETON_WALL_SKULL, N));
    }

    // ------------------------------------------------------------ wings

    /** u counts blocks outward from the hall wall: 1..13 is inside a wing */
    private static int X(int sx, int u) {
        return sx * (34 + u);
    }

    private void wing(int sx) {
        // timber floors (the hole for each staircase is cut afterwards)
        for (int f : new int[]{by + 12, by + 24})
            e.boxP(Math.min(X(sx, 1), X(sx, 13)), f, -15, Math.max(X(sx, 1), X(sx, 13)), f, 21,
                    (a, b, c) -> ((a + c) & 1) == 0 ? CRIMSON_PLANKS : DARK_OAK_PLANKS);
        // staircases: flight 1 (south), flight 2 (north)
        int xa = X(sx, 12), xb = X(sx, 13);
        for (int i = 0; i <= 10; i++) {
            int z = -15 + i, y = by + 1 + i;
            for (int x : new int[]{xa, xb}) {
                e.set(x, y, z, e.stair(STONE_BRICK_STAIRS, S, false));
                if (y - 1 >= by + 1) e.box(x, by + 1, z, x, y - 1, z, STONE_BRICKS);
            }
        }
        e.box(Math.min(xa, xb), by + 12, -15, Math.max(xa, xb), by + 12, -5, AIR);
        int xc = X(sx, 10), xd = X(sx, 11);
        for (int j = 0; j <= 10; j++) {
            int z = -4 - j, y = by + 13 + j;
            for (int x : new int[]{xc, xd}) {
                e.set(x, y, z, e.stair(STONE_BRICK_STAIRS, N, false));
                if (y - 1 >= by + 13) e.box(x, by + 13, z, x, y - 1, z, STONE_BRICKS);
            }
        }
        e.box(Math.min(xc, xd), by + 24, -14, Math.max(xc, xd), by + 24, -4, AIR);
        // balustrade around the upper stairwell
        List<int[]> rail = new ArrayList<>();
        for (int z = -14; z <= -3; z++) {
            rail.add(new int[]{X(sx, 9), by + 25, z});
            rail.add(new int[]{X(sx, 12), by + 25, z});
        }
        rail.add(new int[]{X(sx, 10), by + 25, -3});
        rail.add(new int[]{X(sx, 11), by + 25, -3});
        e.rail(NETHER_BRICK_FENCE, rail);

        if (sx < 0) {
            library(sx, by + 1);
            armory(sx, by + 13);
            barracks(sx, by + 25);
        } else {
            kitchen(sx, by + 1);
            bedchamber(sx, by + 13);
            warRoom(sx, by + 25);
        }
    }

    // ---- west wing, ground floor
    private void library(int sx, int y0) {
        BlockFace toHall = sx > 0 ? W : E, out = toHall.getOppositeFace();
        // book walls with a stone cornice, leaving the doorway clear
        for (int z = -14; z <= 12; z++) {
            if (z >= -3 && z <= 3) continue;
            e.box(X(sx, 1), y0, z, X(sx, 1), y0 + 3, z, BOOKSHELF);
            e.set(X(sx, 1), y0 + 4, z, e.slab(POLISHED_BLACKSTONE_BRICK_SLAB, false));
        }
        for (int u = 1; u <= 8; u++) {
            e.box(X(sx, u), y0, -15, X(sx, u), y0 + 3, -15, BOOKSHELF);
            e.set(X(sx, u), y0 + 4, -15, e.slab(POLISHED_BLACKSTONE_BRICK_SLAB, false));
        }
        sconce(X(sx, 1), y0 + 2, -3, out == W ? E : W);
        sconce(X(sx, 1), y0 + 2, 3, out == W ? E : W);
        // two reading tables with a central aisle
        for (int u : new int[]{4, 8}) {
            table(X(sx, u), -11, X(sx, u), -6, y0);
            for (int z = -10; z <= -6; z += 2) {
                chair(X(sx, u - 1), y0, z, toHall);
                chair(X(sx, u + 1), y0, z, out);
            }
            candle(X(sx, u), y0 + 1, -10, 3);
            candle(X(sx, u), y0 + 1, -7, 2);
        }
        e.set(X(sx, 6), y0, -13, e.dir(LECTERN, S));
        for (int z = -11; z <= 4; z++) e.set(X(sx, 6), y0, z, RED_CARPET);
        // enchanting alcove, entered from the aisle
        int tx = X(sx, 6);
        for (int dx = -2; dx <= 2; dx++)
            for (int dz = -2; dz <= 2; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != 2 || (dx == 0 && dz == -2)) continue;
                e.box(tx + dx, y0, 7 + dz, tx + dx, y0 + 1, 7 + dz, BOOKSHELF);
            }
        e.set(tx, y0, 5, RED_CARPET);
        e.set(tx, y0, 6, RED_CARPET);
        e.set(tx, y0, 7, ENCHANTING_TABLE);
        // reading corner at the south end
        for (int u = 1; u <= 3; u++) e.box(X(sx, u), y0, 21, X(sx, u), y0 + 2, 21, BOOKSHELF);
        chair(X(sx, 1), y0, 17, toHall);
        table(X(sx, 1), 18, X(sx, 1), 18, y0);
        candle(X(sx, 1), y0 + 1, 18, 3);
        chair(X(sx, 1), y0, 19, toHall);
        for (int z = 16; z <= 20; z++) e.set(X(sx, 2), y0, z, RED_CARPET);
        // doorway through to the royal storeroom
        e.box(X(sx, 14), y0, 9, X(sx, 15), y0 + 2, 10, AIR);
        for (int z : new int[]{8, 11}) e.box(X(sx, 14), y0, z, X(sx, 14), y0 + 3, z, CHISELED_POLISHED_BLACKSTONE);
        e.box(X(sx, 14), y0 + 3, 9, X(sx, 14), y0 + 3, 10, CHISELED_POLISHED_BLACKSTONE);
        sconce(X(sx, 13), y0 + 2, 8, out);
        sconce(X(sx, 13), y0 + 2, 11, out);
        hanging(X(sx, 6), -8, y0 + 4, y0 + 11);
        hanging(X(sx, 6), 1, y0 + 4, y0 + 11);
        hanging(X(sx, 6), 7, y0 + 4, y0 + 11);
        hanging(X(sx, 2), 18, y0 + 4, y0 + 11);
    }

    // ---- west wing, first floor
    private void armory(int sx, int y0) {
        BlockFace toHall = sx > 0 ? W : E, out = toHall.getOppositeFace();
        // forge hearth with hood and chimney on the north wall
        for (int u : new int[]{2, 6}) e.box(X(sx, u), y0, -15, X(sx, u), y0 + 2, -15, NETHER_BRICKS);
        e.set(X(sx, 3), y0, -15, e.dir(BLAST_FURNACE, S));
        e.set(X(sx, 4), y0, -15, LAVA_CAULDRON);
        e.set(X(sx, 5), y0, -15, e.dir(BLAST_FURNACE, S));
        for (int u = 2; u <= 6; u++) {
            e.set(X(sx, u), y0 + 3, -15, NETHER_BRICKS);
            e.set(X(sx, u), y0 + 3, -14, e.stair(NETHER_BRICK_STAIRS, N, true));
        }
        e.box(X(sx, 3), y0 + 4, -15, X(sx, 5), y0 + 10, -15, NETHER_BRICKS);
        // anvils and quench trough in front of the fire
        e.set(X(sx, 3), y0, -12, e.dir(ANVIL, N));
        e.set(X(sx, 4), y0, -12, WATER_CAULDRON);
        e.set(X(sx, 5), y0, -12, e.dir(ANVIL, N));
        e.set(X(sx, 7), y0, -13, e.floorGrindstone(S));
        // fuel and stock beside the stair
        e.box(X(sx, 8), y0, -15, X(sx, 8), y0 + 1, -15, COAL_BLOCK);
        e.box(X(sx, 9), y0, -15, X(sx, 9), y0 + 1, -15, BARREL);
        e.set(X(sx, 9), y0, -14, BARREL);
        // work bench along the hall wall
        Material[] bench = {CRAFTING_TABLE, SMITHING_TABLE, STONECUTTER, SMITHING_TABLE, CRAFTING_TABLE};
        for (int i = 0; i < bench.length; i++) e.set(X(sx, 1), y0, -9 + i, bench[i]);
        sconce(X(sx, 1), y0 + 2, -7, toHall);
        // armour stands down both long walls
        for (int z = 2; z <= 10; z += 2) {
            armorStand(X(sx, 1), y0, z, out);
            armorStand(X(sx, 13), y0, z, toHall);
        }
        for (int z = 3; z <= 9; z += 3) banner(X(sx, 1), y0 + 4, z, out);
        // training floor
        rug(X(sx, 5), 2, X(sx, 9), 10, y0);
        for (int z : new int[]{4, 8}) {
            e.set(X(sx, 7), y0, z, NETHER_BRICK_FENCE);
            e.set(X(sx, 7), y0 + 1, z, HAY_BLOCK);
        }
        // spare stock at the south end
        for (int u = 1; u <= 3; u++) {
            e.set(X(sx, u), y0, 21, BARREL);
            e.set(X(sx, u), y0 + 1, 21, BARREL);
        }
        hanging(X(sx, 4), -9, y0 + 4, y0 + 11);
        hanging(X(sx, 7), -1, y0 + 4, y0 + 11);
        hanging(X(sx, 7), 6, y0 + 4, y0 + 11);
        hanging(X(sx, 2), 17, y0 + 4, y0 + 11);
    }

    // ---- west wing, top floor
    private void barracks(int sx, int y0) {
        BlockFace toHall = sx > 0 ? W : E, out = toHall.getOppositeFace();
        // bunks with their heads to the walls
        for (int z = -13; z <= 11; z += 3) bed(X(sx, 1), y0, z, toHall);
        for (int z = -12; z <= 6; z += 6) nightStand(X(sx, 1), y0, z);
        for (int z = 2; z <= 11; z += 3) bed(X(sx, 13), y0, z, out);
        nightStand(X(sx, 13), y0, 3);
        nightStand(X(sx, 13), y0, 9);
        // mess table
        table(X(sx, 7), -1, X(sx, 7), 7, y0);
        for (int z = -1; z <= 7; z += 2) {
            chair(X(sx, 6), y0, z, toHall);
            chair(X(sx, 8), y0, z, out);
        }
        for (int z = 0; z <= 6; z += 3) candle(X(sx, 7), y0 + 1, z, 3);
        for (int z = -12; z <= 12; z++) e.set(X(sx, 4), y0, z, RED_CARPET);
        for (int z = 1; z <= 12; z++) e.set(X(sx, 10), y0, z, RED_CARPET);
        // arms by the door of the stair
        for (int u = 3; u <= 7; u += 2) armorStand(X(sx, u), y0, -15, S);
        banner(X(sx, 4), y0 + 4, -15, S);
        banner(X(sx, 6), y0 + 4, -15, S);
        // sergeant's quarters at the south end
        bed(X(sx, 1), y0, 20, toHall);
        nightStand(X(sx, 1), y0, 19);
        table(X(sx, 1), 16, X(sx, 1), 16, y0);
        candle(X(sx, 1), y0 + 1, 16, 2);
        chair(X(sx, 2), y0, 16, out);
        e.set(X(sx, 3), y0, 19, RED_CARPET);
        e.set(X(sx, 3), y0, 20, RED_CARPET);
        hanging(X(sx, 4), -9, y0 + 4, y0 + 11);
        hanging(X(sx, 7), 3, y0 + 4, y0 + 11);
        hanging(X(sx, 4), 10, y0 + 4, y0 + 11);
        hanging(X(sx, 2), 17, y0 + 4, y0 + 11);
    }

    // ---- east wing, ground floor
    private void kitchen(int sx, int y0) {
        BlockFace toHall = sx > 0 ? W : E, out = toHall.getOppositeFace();
        // cooking range under a stone hood
        for (int z = -12; z <= -6; z++) e.set(X(sx, 1), y0, z, e.dir((z & 1) == 0 ? SMOKER : FURNACE, out));
        for (int z = -13; z <= -5; z++) e.set(X(sx, 1), y0 + 2, z, e.stair(NETHER_BRICK_STAIRS, toHall, true));
        e.box(X(sx, 1), y0 + 3, -10, X(sx, 1), y0 + 10, -8, NETHER_BRICKS);
        // counter and herb shelf on the north wall
        Material[] counter = {BARREL, BARREL, CRAFTING_TABLE, WATER_CAULDRON, COMPOSTER, BARREL, BARREL};
        for (int i = 0; i < counter.length; i++) e.set(X(sx, 2 + i), y0, -15, counter[i]);
        for (int u = 3; u <= 7; u++) {
            e.set(X(sx, u), y0 + 2, -15, e.slab(CRIMSON_SLAB, true));
            if ((u & 1) == 1) e.set(X(sx, u), y0 + 3, -15, u == 5 ? POTTED_WARPED_FUNGUS : POTTED_CRIMSON_FUNGUS);
        }
        // preparation table
        table(X(sx, 3), -11, X(sx, 3), -8, y0);
        e.set(X(sx, 3), y0 + 1, -11, CAKE);
        candle(X(sx, 3), y0 + 1, -8, 2);
        // dining table
        table(X(sx, 7), -9, X(sx, 7), -3, y0);
        for (int z = -9; z <= -3; z += 2) {
            chair(X(sx, 6), y0, z, toHall);
            chair(X(sx, 8), y0, z, out);
        }
        candle(X(sx, 7), y0 + 1, -8, 3);
        e.set(X(sx, 7), y0 + 1, -6, POTTED_CRIMSON_FUNGUS);
        candle(X(sx, 7), y0 + 1, -4, 3);
        // pantry: sacks and casks against the south wall
        for (int u = 9; u <= 11; u++) e.box(X(sx, u), y0, 4, X(sx, u), y0 + 1, 4, BARREL);
        e.box(X(sx, 12), y0, 3, X(sx, 13), y0 + 1, 4, HAY_BLOCK);
        for (int u = 1; u <= 3; u++) e.box(X(sx, u), y0, 6, X(sx, u), y0 + 1, 6, BARREL);
        sconce(X(sx, 1), y0 + 2, 3, toHall);
        hanging(X(sx, 5), -10, y0 + 4, y0 + 11);
        hanging(X(sx, 7), -6, y0 + 4, y0 + 11);
        hanging(X(sx, 7), 1, y0 + 4, y0 + 11);
    }

    // ---- east wing, first floor
    private void bedchamber(int sx, int y0) {
        BlockFace toHall = sx > 0 ? W : E, out = toHall.getOppositeFace();
        // four-poster against the north wall
        bed(X(sx, 4), y0, -15, N);
        bed(X(sx, 5), y0, -15, N);
        for (int u : new int[]{3, 6})
            for (int z : new int[]{-15, -13}) e.box(X(sx, u), y0, z, X(sx, u), y0 + 3, z, CRIMSON_FENCE);
        e.boxP(Math.min(X(sx, 3), X(sx, 6)), y0 + 4, -15, Math.max(X(sx, 3), X(sx, 6)), y0 + 4, -13, Editor.m(RED_WOOL));
        nightStand(X(sx, 2), y0, -15);
        nightStand(X(sx, 7), y0, -15);
        banner(X(sx, 2), y0 + 3, -15, S);
        banner(X(sx, 7), y0 + 3, -15, S);
        rug(X(sx, 3), -12, X(sx, 6), -9, y0);
        // wardrobe and writing desk
        e.box(X(sx, 9), y0, -15, X(sx, 9), y0 + 2, -14, BARREL);
        table(X(sx, 9), -10, X(sx, 9), -9, y0);
        candle(X(sx, 9), y0 + 1, -10, 3);
        e.set(X(sx, 9), y0 + 1, -9, POTTED_WARPED_FUNGUS);
        chair(X(sx, 8), y0, -10, toHall);
        // fireplace and sitting area on the hall wall
        for (int z : new int[]{-4, 0}) e.box(X(sx, 1), y0, z, X(sx, 1), y0 + 1, z, NETHER_BRICKS);
        for (int z = -3; z <= -1; z++) e.set(X(sx, 1), y0, z, SOUL_CAMPFIRE);
        e.box(X(sx, 1), y0 + 2, -4, X(sx, 1), y0 + 2, 0, NETHER_BRICKS);
        e.box(X(sx, 1), y0 + 3, -2, X(sx, 1), y0 + 10, -2, NETHER_BRICKS);
        candle(X(sx, 1), y0 + 3, -4, 3);
        candle(X(sx, 1), y0 + 3, 0, 3);
        rug(X(sx, 2), -4, X(sx, 3), 0, y0);
        chair(X(sx, 4), y0, -3, out);
        table(X(sx, 4), -2, X(sx, 4), -2, y0);
        candle(X(sx, 4), y0 + 1, -2, 2);
        chair(X(sx, 4), y0, -1, out);
        // book cases on the south wall
        for (int u = 7; u <= 9; u++) e.box(X(sx, u), y0, 4, X(sx, u), y0 + 2, 4, BOOKSHELF);
        e.set(X(sx, 6), y0, 4, POTTED_CRIMSON_FUNGUS);
        hanging(X(sx, 5), -10, y0 + 5, y0 + 11);
        hanging(X(sx, 6), -2, y0 + 4, y0 + 11);
        hanging(X(sx, 8), 2, y0 + 4, y0 + 11);
    }

    // ---- east wing, top floor
    private void warRoom(int sx, int y0) {
        BlockFace toHall = sx > 0 ? W : E, out = toHall.getOppositeFace();
        // council table carrying a relief map of the Nether
        for (int u = 4; u <= 6; u++)
            for (int z = -10; z <= 0; z++) {
                double n = Math.sin(u * 0.9) + Math.cos(z * 0.7) + Math.sin((u + z) * 0.5);
                Material m = n > 1.2 ? NETHERRACK : n > 0.4 ? CRIMSON_NYLIUM : n > -0.6 ? WARPED_NYLIUM : n > -1.4 ? BASALT : ORANGE_CONCRETE;
                e.set(X(sx, u), y0, z, m);
            }
        e.box(X(sx, 5), y0 + 1, -5, X(sx, 5), y0 + 2, -5, RED_NETHER_BRICK_WALL);   // the castle, in miniature
        e.set(X(sx, 5), y0 + 3, -5, RED_NETHER_BRICKS);
        skullOn(X(sx, 4), y0 + 1, -8, SKELETON_SKULL, out);
        skullOn(X(sx, 6), y0 + 1, -2, WITHER_SKELETON_SKULL, toHall);
        candle(X(sx, 5), y0 + 1, -10, 4);
        candle(X(sx, 5), y0 + 1, 0, 4);
        for (int z = -9; z <= -1; z += 2) {
            chair(X(sx, 3), y0, z, toHall);
            chair(X(sx, 7), y0, z, out);
        }
        chair(X(sx, 5), y0, -11, N);
        chair(X(sx, 5), y0, 1, S);
        // chart desks along the hall wall
        for (int z : new int[]{-11, -10, -2, -1}) e.set(X(sx, 1), y0, z, CARTOGRAPHY_TABLE);
        e.set(X(sx, 1), y0, -6, e.dir(LECTERN, out));
        for (int z = -8; z <= -4; z += 2) banner(X(sx, 1), y0 + 4, z, out);
        sconce(X(sx, 1), y0 + 2, -13, toHall);
        sconce(X(sx, 1), y0 + 2, 2, toHall);
        // trophies of war on the south wall
        for (int u = 9; u <= 13; u += 2) {
            armorStand(X(sx, u), y0, 4, N);
            banner(X(sx, u), y0 + 4, 4, N);
        }
        hanging(X(sx, 5), -8, y0 + 4, y0 + 11);
        hanging(X(sx, 5), -2, y0 + 4, y0 + 11);
        hanging(X(sx, 11), 1, y0 + 4, y0 + 11);
    }

    // ------------------------------------------------------------ gatehouse guard rooms

    private void guardRoom(int sx) {
        int x1 = Math.min(sx * 7, sx * 13), x2 = Math.max(sx * 7, sx * 13);
        e.box(x1, by + 1, 22, x2, by + 10, 30, AIR);
        e.box(sx * 6, by + 1, 25, sx * 6, by + 3, 27, AIR);
        for (int y = by + 1; y <= by + 4; y++) {
            e.set(sx * 6, y, 24, CHISELED_STONE_BRICKS);
            e.set(sx * 6, y, 28, CHISELED_STONE_BRICKS);
        }
        BlockFace toPassage = sx > 0 ? W : E;
        // two cots for the night watch
        bed(sx * 8, by + 1, 22, N);
        bed(sx * 11, by + 1, 22, N);
        nightStand(sx * 9, by + 1, 22);
        nightStand(sx * 12, by + 1, 22);
        // watch table
        table(sx * 10, 26, sx * 10, 27, by + 1);
        chair(sx * 9, by + 1, 26, toPassage.getOppositeFace() == E ? W : E);
        chair(sx * 11, by + 1, 27, toPassage.getOppositeFace() == E ? E : W);
        candle(sx * 10, by + 2, 26, 3);
        e.set(sx * 10, by + 2, 27, SOUL_LANTERN);
        // arms rack
        for (int x = 8; x <= 12; x += 2) armorStand(sx * x, by + 1, 30, N);
        banner(sx * 9, by + 4, 30, N);
        banner(sx * 11, by + 4, 30, N);
        hanging(sx * 10, 25, by + 4, by + 11);
    }

    // ------------------------------------------------------------ royal storeroom (west square tower)

    private void storeroom() {
        // interior of the square tower: x -62..-50, z 8..20, ladder on the north wall at x -56
        // west wall, facing east: the north half of a double chest is LEFT
        int[][] west = {{9, 0, 1}, {12, 3, 3}, {15, 4, 4}, {18, 5, 5}};
        for (int[] c : west) {
            lootChest(-62, by + 1, c[0], E, Chest.Type.LEFT, c[1]);
            lootChest(-62, by + 1, c[0] + 1, E, Chest.Type.RIGHT, c[2]);
        }
        // east wall, facing west: the south half is LEFT
        int[][] east = {{13, 7, 7}, {16, 5, 6}};
        for (int[] c : east) {
            lootChest(-50, by + 1, c[0], W, Chest.Type.RIGHT, c[1]);
            lootChest(-50, by + 1, c[0] + 1, W, Chest.Type.LEFT, c[2]);
        }
        // stacked casks down the middle, with an aisle on either side
        for (int z = 12; z <= 17; z++) {
            e.set(-57, by + 1, z, BARREL);
            e.set(-56, by + 1, z, BARREL);
            if (z >= 13 && z <= 16) {
                e.set(-57, by + 2, z, BARREL);
                e.set(-56, by + 2, z, BARREL);
            }
        }
        for (int z = 9; z <= 18; z += 3) banner(-62, by + 4, z, E);
        sconce(-62, by + 2, 20, W);
        sconce(-50, by + 2, 20, E);
        hanging(-59, 11, by + 5, by + 16);
        hanging(-59, 17, by + 5, by + 16);
        hanging(-53, 11, by + 5, by + 16);
        hanging(-53, 17, by + 5, by + 16);
    }
}
