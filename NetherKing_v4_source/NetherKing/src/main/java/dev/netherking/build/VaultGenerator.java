package dev.netherking.build;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Lightable;
import org.bukkit.block.data.type.Barrel;
import org.bukkit.block.data.type.Chest;
import org.bukkit.block.data.type.Switch;

import java.util.ArrayList;
import java.util.List;

import static org.bukkit.Material.*;

public final class VaultGenerator {

    private static final int R = 48;
    private static final int IH = 32;
    private static final int HR = 18;

    private final Editor e;
    private final World w;
    private final int vx;
    private final int vz;
    private final int surface;
    private final int floor;
    private final int levels;
    private final List<int[]> buttons = new ArrayList<>();
    private final List<int[]> lamps = new ArrayList<>();
    private final Loot.Pool[] pools = new Loot.Pool[8];
    private int containers;
    private int entranceZ;

    public VaultGenerator(World w, int vx, int vz, int surface, int levels, long seed) {
        this.w = w;
        this.vx = vx;
        this.vz = vz;
        this.surface = surface;
        this.levels = Math.max(1, Math.min(3, levels));
        this.floor = surface - IH - 6;
        this.e = new Editor(w, seed);
        this.e.origin(vx, vz);
        for (int s = 0; s < 8; s++) if (s != 2) pools[s] = Loot.pool(s);
    }

    public static boolean fits(World w, int surface) {
        return surface - IH - 8 > w.getMinHeight() + 2 && surface < w.getMaxHeight() - 20;
    }

    public Editor editor() {
        return e;
    }

    public int containers() {
        return containers;
    }

    public Location entrance() {
        return new Location(w, vx + 0.5, surface + 1, vz + entranceZ + 2.5);
    }

    public DoorManager.Spec spec() {
        return new DoorManager.Spec("vault-" + vx + "_" + vz, w.getUID(), vx, floor + 8, vz + 20, 7, 15, buttons, lamps);
    }

    private static double angle(int dx, int dz) {
        double a = Math.toDegrees(Math.atan2(dz, dx));
        return a < 0 ? a + 360 : a;
    }

    private static int sector(double ang) {
        return ((int) Math.floor((ang + 22.5) / 45.0)) % 8;
    }

    private static double delta(double ang, int s) {
        double d = ang - s * 45;
        while (d > 180) d -= 360;
        while (d < -180) d += 360;
        return d;
    }

    private boolean valid(int dx, int dz, int sec) {
        double r = Math.hypot(dx, dz);
        if (r < 22.5 || r > 46.5) return false;
        double ang = angle(dx, dz);
        int s = sector(ang);
        if (s != sec) return false;
        return r * Math.sin(Math.toRadians(22.5 - Math.abs(delta(ang, s)))) >= 2.5;
    }

    public void generate() {
        int top = floor + IH;
        // first, so every later wall, trim, ornament and statue pass is locked out of these coordinates
        doorControls();
        for (int dz = -53; dz <= 53; dz++)
            for (int dx = -53; dx <= 53; dx++) {
                double r = Math.hypot(dx, dz);
                if (r > R + 4.5) continue;
                column(dx, dz, r, top);
            }
        walls(top);
        hub(top);
        doorWall(top);
        antechamber(top);
        tunnel(top);
        chambers();
        grandeur(top);
    }

    private void column(int dx, int dz, double r, int top) {
        if (r > R + 0.5) {
            int layer = (int) Math.ceil(r - (R + 0.5));
            Material m = layer == 1 ? POLISHED_BLACKSTONE_BRICKS : layer == 3 ? DEEPSLATE_TILES : BLACKSTONE;
            e.box(dx, floor - 2, dz, dx, top + 3, dz, m);
            return;
        }
        e.set(dx, floor - 2, dz, BLACKSTONE);
        e.set(dx, floor - 1, dz, BLACKSTONE);
        Material fm;
        if (r < 2.5) fm = GILDED_BLACKSTONE;
        else if (r < 4) fm = CRYING_OBSIDIAN;
        else if (r < 6) fm = RED_NETHER_BRICKS;
        else if (((int) r) % 10 == 0) fm = CHISELED_POLISHED_BLACKSTONE;
        else fm = ((dx + dz) & 1) == 0 ? POLISHED_BLACKSTONE_BRICKS : POLISHED_BLACKSTONE;
        e.set(dx, floor, dz, fm);
        e.box(dx, floor + 1, dz, dx, top, dz, AIR);
        e.set(dx, top + 1, dz, Math.floorMod(dx, 8) == 0 && Math.floorMod(dz, 8) == 0 ? SHROOMLIGHT : POLISHED_BLACKSTONE_BRICKS);
        e.set(dx, top + 2, dz, DEEPSLATE_TILES);
        e.set(dx, top + 3, dz, BLACKSTONE);
    }

    private void walls(int top) {
        for (int dz = -R; dz <= R; dz++)
            for (int dx = -R; dx <= R; dx++) {
                double r = Math.hypot(dx, dz);
                if (r <= HR || r > R + 0.5) continue;
                double ang = angle(dx, dz);
                int s = sector(ang);
                double dl = Math.abs(delta(ang, s));
                double lateral = r * Math.sin(Math.toRadians(dl));
                double toBorder = r * Math.sin(Math.toRadians(22.5 - dl));
                if (r <= HR + 2) {
                    for (int y = floor + 1; y <= top; y++) {
                        boolean open = s != 2 && lateral < 3.5 && (y - floor) <= 8 + 2 * (3.5 - lateral);
                        if (!open) e.set(dx, y, dz, (y - floor) % 8 == 0 ? POLISHED_BLACKSTONE_BRICKS : DEEPSLATE_TILES);
                    }
                } else if (toBorder < 1.0) {
                    Material m = ((int) r) % 6 < 1 ? POLISHED_BLACKSTONE_BRICKS : DEEPSLATE_BRICKS;
                    e.box(dx, floor + 1, dz, dx, top, dz, m);
                }
            }
    }

    private void hub(int top) {
        e.cyl(0, 0, 6, floor + 1, floor + 1, RED_NETHER_BRICKS);
        e.cyl(0, 0, 4, floor + 2, floor + 2, POLISHED_BLACKSTONE_BRICKS);
        e.cyl(0, 0, 2, floor + 3, floor + 3, GILDED_BLACKSTONE);
        e.set(0, floor + 4, 0, NETHERITE_BLOCK);
        e.set(0, floor + 5, 0, RESPAWN_ANCHOR);
        for (int k = 0; k < 8; k++) {
            double a = Math.toRadians(22.5 + 45 * k);
            int px = (int) Math.round(12 * Math.cos(a));
            int pz = (int) Math.round(12 * Math.sin(a));
            for (int y = floor + 1; y <= top; y++) {
                Material m = (y - floor == 5 || y - floor == 13 || y - floor == 21 || y - floor == 29) ? SHROOMLIGHT : POLISHED_BLACKSTONE_BRICKS;
                e.box(px, y, pz, px + 1, y, pz + 1, m);
            }
            double b = Math.toRadians(45 * k);
            int lx = (int) Math.round(8 * Math.cos(b));
            int lz = (int) Math.round(8 * Math.sin(b));
            e.set(lx, floor + 1, lz, NETHERITE_BLOCK);
            e.set(lx, floor + 2, lz, SOUL_CAMPFIRE);
        }
    }

    private BlockData button(BlockFace f) {
        Switch s = (Switch) POLISHED_BLACKSTONE_BUTTON.createBlockData();
        s.setFace(Switch.Face.WALL);
        s.setFacing(f);
        return s;
    }

    /**
     * The four door buttons and eight indicator lamps. Each coordinate is pinned, together with the wall block
     * a button hangs on and the open space a player needs in front of it.
     */
    private void doorControls() {
        int f = floor;
        for (int sx = -1; sx <= 1; sx += 2)
            for (BlockFace face : new BlockFace[]{BlockFace.SOUTH, BlockFace.NORTH}) {
                int out = face.getModZ();
                int x = sx * 8;
                int z = 20 + out * 4;          // 24 on the entrance side, 16 on the treasury side
                e.pin(x, f + 3, z - out, e.data(DEEPSLATE_TILES));
                e.pin(x, f + 3, z, button(face));
                buttons.add(new int[]{vx + x, f + 3, vz + z});
                for (int step = 1; step <= 2; step++)
                    for (int y = f + 1; y <= f + 4; y++) e.pin(x, y, z + out * step, e.data(AIR));
                // lamps sit flush in the ornament ring, where they can be seen
                for (int y : new int[]{f + 7, f + 11}) {
                    e.pin(x, y, z, e.data(REDSTONE_LAMP));
                    e.pin(x, y, z + out, e.data(AIR));
                    lamps.add(new int[]{vx + x, y, vz + z});
                }
            }
    }

    private void doorWall(int top) {
        int f = floor;
        e.box(-8, f + 1, 17, 8, top, 23, DEEPSLATE_TILES);
        for (int k = 8; k <= 24; k += 8) {
            e.box(-8, f + k, 23, 8, f + k, 23, POLISHED_BLACKSTONE_BRICKS);
            e.box(-8, f + k, 17, 8, f + k, 17, POLISHED_BLACKSTONE_BRICKS);
        }
        for (int z = 17; z <= 23; z++)
            for (int dy = -7; dy <= 7; dy++)
                for (int dx = -7; dx <= 7; dx++)
                    if (dx * dx + dy * dy <= 56) e.set(dx, f + 8 + dy, z, AIR);
        e.box(-7, f + 1, 19, 7, f + 30, 21, AIR);
        for (int x = -6; x <= 6; x += 2) {
            e.set(x, f + 20, 23, e.dir(PISTON, BlockFace.SOUTH));
            e.set(x, f + 26, 23, e.dir(STICKY_PISTON, BlockFace.SOUTH));
            e.set(x + 1, f + 20, 23, SHROOMLIGHT);
            e.set(x + 1, f + 26, 23, e.dir(OBSERVER, BlockFace.SOUTH));
            e.set(x, f + 23, 23, CHISELED_POLISHED_BLACKSTONE);
        }
        e.box(-8, f + 28, 23, 8, f + 28, 23, NETHERITE_BLOCK);
    }

    private void antechamber(int top) {
        int f = floor;
        e.box(-2, f + 1, 24, 2, f + 1, R, RED_CARPET);
        e.box(-3, f + 1, 24, -3, f + 1, R, BLACK_CARPET);
        e.box(3, f + 1, 24, 3, f + 1, R, BLACK_CARPET);
        for (int z = 28; z <= 46; z += 6)
            for (int sx = -1; sx <= 1; sx += 2) {
                int px = sx * 7;
                for (int y = f + 1; y <= top; y++) {
                    int rel = y - f;
                    Material m = (rel == 6 || rel == 14 || rel == 22 || rel == 30) ? SHROOMLIGHT : POLISHED_BLACKSTONE_BRICKS;
                    e.box(px, y, z, px + 1, y, z + 1, m);
                }
            }
        for (int sx = -1; sx <= 1; sx += 2) {
            e.set(sx * 5, f + 1, 26, NETHERITE_BLOCK);
            e.set(sx * 5, f + 2, 26, SOUL_CAMPFIRE);
        }
    }

    private void tunnel(int top) {
        int f = floor;
        e.box(-4, f + 1, 47, 4, f + 10, 53, AIR);
        e.box(-4, f, 49, 4, f, 53, POLISHED_BLACKSTONE_BRICKS);
        e.box(-5, f, 49, -5, f + 11, 53, POLISHED_BLACKSTONE_BRICKS);
        e.box(5, f, 49, 5, f + 11, 53, POLISHED_BLACKSTONE_BRICKS);
        e.box(-5, f + 11, 49, 5, f + 11, 53, DEEPSLATE_TILES);
        int zs = 54;
        int n = Math.max(0, surface - f);
        BlockData st = e.stair(POLISHED_BLACKSTONE_BRICK_STAIRS, BlockFace.SOUTH, false);
        for (int i = 0; i < n; i++) {
            int z = zs + i;
            int y = f + 1 + i;
            e.box(-4, y, z, 4, y + 9, z, AIR);
            e.box(-5, f, z, -5, y + 10, z, POLISHED_BLACKSTONE_BRICKS);
            e.box(5, f, z, 5, y + 10, z, POLISHED_BLACKSTONE_BRICKS);
            e.box(-5, y + 10, z, 5, y + 10, z, DEEPSLATE_TILES);
            if (y - 1 >= f + 1) e.box(-4, f + 1, z, 4, y - 1, z, POLISHED_BLACKSTONE_BRICKS);
            for (int x = -4; x <= 4; x++) e.set(x, y, z, st);
            if (i % 6 == 0) {
                for (int sx = -1; sx <= 1; sx += 2) {
                    e.set(sx * 4, y + 1, z, BLACKSTONE_WALL);
                    e.set(sx * 4, y + 2, z, SOUL_LANTERN);
                }
            }
        }
        int ze = zs + n;
        entranceZ = ze;
        int s = surface;
        e.box(-6, s + 1, ze, 6, s + 14, ze + 5, AIR);
        e.box(-5, s, ze, 5, s, ze + 5, POLISHED_BLACKSTONE_BRICKS);
        for (int sx = -1; sx <= 1; sx += 2) {
            e.box(sx * 6, s + 1, ze, sx * 6, s + 14, ze, POLISHED_BLACKSTONE_BRICKS);
            e.box(sx * 6, s + 1, ze + 1, sx * 6, s + 12, ze + 1, CRYING_OBSIDIAN);
            e.set(sx * 3, s + 1, ze + 2, NETHERITE_BLOCK);
            e.set(sx * 3, s + 2, ze + 2, SOUL_CAMPFIRE);
        }
        e.box(-6, s + 11, ze, 6, s + 14, ze, POLISHED_BLACKSTONE_BRICKS);
        e.box(-3, s + 12, ze, 3, s + 12, ze, GILDED_BLACKSTONE);
        e.set(-6, s + 15, ze, SHROOMLIGHT);
        e.set(6, s + 15, ze, SHROOMLIGHT);
    }

    private BlockFace clockwise(BlockFace f) {
        return switch (f) {
            case NORTH -> BlockFace.EAST;
            case EAST -> BlockFace.SOUTH;
            case SOUTH -> BlockFace.WEST;
            default -> BlockFace.NORTH;
        };
    }

    private void chambers() {
        int f = floor;
        for (int dz = -R; dz <= R; dz++)
            for (int dx = -R; dx <= R; dx++) {
                double r = Math.hypot(dx, dz);
                if (r < 22.5 || r > 46.5) continue;
                double ang = angle(dx, dz);
                int s = sector(ang);
                if (s == 2) continue;
                if (r * Math.sin(Math.toRadians(22.5 - Math.abs(delta(ang, s)))) < 2.5) continue;
                int rp = Math.floorMod(dz, 5);
                int cp = Math.floorMod(dx, 6);
                if (rp == 3 && Math.floorMod(dx, 12) == 5) {
                    e.box(dx, f + 1, dz, dx, f + 3, dz, BLACKSTONE_WALL);
                    e.set(dx, f + 4, dz, SOUL_LANTERN);
                    continue;
                }
                if (rp != 0 && rp != 2) continue;
                BlockFace face = rp == 0 ? BlockFace.SOUTH : BlockFace.NORTH;
                int fz = dz + (rp == 0 ? 1 : -1);
                if (!valid(dx, fz, s)) continue;
                if (cp == 0) {
                    if (!valid(dx + 1, dz, s) || !valid(dx + 1, fz, s) || ((vx + dx) & 15) == 15) continue;
                    boolean cwWest = clockwise(face) == BlockFace.WEST;
                    for (int l = 0; l < levels; l++) {
                        int y = f + 1 + l;
                        e.set(dx, y, dz, chest(face, cwWest ? Chest.Type.RIGHT : Chest.Type.LEFT));
                        e.set(dx + 1, y, dz, chest(face, cwWest ? Chest.Type.LEFT : Chest.Type.RIGHT));
                        final int offset = containers * 7;
                        final Loot.Pool pool = pools[s];
                        final int px = vx + dx;
                        final int pz = vz + dz;
                        e.after(dx, dz, () -> {
                            Block b = w.getBlockAt(px, y, pz);
                            if (b.getState() instanceof org.bukkit.block.Chest c) Loot.fill(c.getInventory(), pool, offset);
                        });
                        containers++;
                    }
                } else if (cp == 3) {
                    for (int l = 0; l <= levels; l++) {
                        int y = f + 1 + l;
                        Barrel bd = (Barrel) BARREL.createBlockData();
                        bd.setFacing(BlockFace.UP);
                        e.set(dx, y, dz, bd);
                        final int offset = containers * 5;
                        final Loot.Pool pool = pools[s];
                        final int px = vx + dx;
                        final int pz = vz + dz;
                        e.after(dx, dz, () -> {
                            Block b = w.getBlockAt(px, y, pz);
                            if (b.getState() instanceof org.bukkit.block.Barrel c) Loot.fill(c.getInventory(), pool, offset);
                        });
                        containers++;
                    }
                }
            }
    }

    // ------------------------------------------------------------------------------------------------
    // Treasury of an ancient Nether empire: layered architecture, giant pillars, statues, treasure
    // displays, an ornamented vault door, crimson lighting and a mezzanine gallery. Added on top of
    // the base build so the original chambers, chests, loot and door mechanics are untouched.
    // ------------------------------------------------------------------------------------------------

    private static int px(double r, double deg) {
        return (int) Math.round(r * Math.cos(Math.toRadians(deg)));
    }

    private static int pz(double r, double deg) {
        return (int) Math.round(r * Math.sin(Math.toRadians(deg)));
    }

    private BlockData litLamp() {
        Lightable l = (Lightable) REDSTONE_LAMP.createBlockData();
        l.setLit(true);
        return l;
    }

    private BlockFace towardCenter(int x, int z) {
        if (Math.abs(x) > Math.abs(z)) return x > 0 ? BlockFace.WEST : BlockFace.EAST;
        return z > 0 ? BlockFace.NORTH : BlockFace.SOUTH;
    }

    private void grandeur(int top) {
        floorInlay();
        ceilingRibs(top);
        giantPillars(top);
        doorOrnament(top);
        hubStatuesAndTreasure();
        mezzanine();
        wallDecor(top);
        antechamberGuardians();
    }

    /** Starburst and ring inlays in the floor of the hub and chambers. */
    private void floorInlay() {
        int f = floor;
        for (int dz = -R; dz <= R; dz++)
            for (int dx = -R; dx <= R; dx++) {
                double r = Math.hypot(dx, dz);
                if (r < 6.5 || r > R - 0.5) continue;
                double ang = angle(dx, dz);
                double spoke = Math.abs(delta(ang, (int) Math.round(ang / 22.5) * 0 + 0));
                double nearest = Math.round(ang / 22.5) * 22.5;
                double dd = Math.abs(ang - nearest);
                Material m = null;
                if (r >= 17.2 && r <= 18.4) m = GILDED_BLACKSTONE;
                else if (r < 17.2 && dd < 2.4 + 18 / Math.max(r, 6) * 0.9) m = (int) (r) % 2 == 0 ? RED_NETHER_BRICKS : GILDED_BLACKSTONE;
                else if (r < 17.2 && (int) Math.round(r) % 5 == 0) m = CRYING_OBSIDIAN;
                else if (r > 18.4 && ((int) Math.round(r) == 24 || (int) Math.round(r) == 34 || (int) Math.round(r) == 44)) m = CHISELED_POLISHED_BLACKSTONE;
                else if (r > 18.4 && dd < 1.0 && ((int) r) % 3 == 0) m = RED_NETHER_BRICKS;
                if (m != null) e.set(dx, f, dz, m);
            }
    }

    /** Radial stone ribs across the ceiling, glowing keystones and a crimson oculus over the hub. */
    private void ceilingRibs(int top) {
        for (int k = 0; k < 16; k++) {
            double deg = 11.25 + 22.5 * k;
            for (int r = 4; r <= 46; r++) {
                int x = px(r, deg), z = pz(r, deg);
                e.set(x, top, z, POLISHED_BLACKSTONE_BRICKS);
                if (r < 34 && r % 2 == 0) e.set(x, top - 1, z, DEEPSLATE_TILES);
                if (r % 8 == 4) {
                    e.set(x, top - 1, z, SHROOMLIGHT);
                    e.set(x, top - 2, z, e.lantern(SOUL_LANTERN, true));
                }
            }
        }
        for (int dz = -16; dz <= 16; dz++)
            for (int dx = -16; dx <= 16; dx++) {
                double r = Math.hypot(dx, dz);
                if (r >= 12.5 && r <= 14.6) {
                    e.set(dx, top, dz, CRYING_OBSIDIAN);
                    e.set(dx, top + 1, dz, litLamp());
                } else if (r < 12.5 && r >= 6) {
                    if ((dx + dz) % 3 == 0) e.set(dx, top + 1, dz, litLamp());
                    else e.set(dx, top + 1, dz, POLISHED_BLACKSTONE_BRICKS);
                }
            }
    }

    /** Colossal columns on every sector boundary: base, fluted shaft with glowing bands, gilded capital. */
    private void giantPillars(int top) {
        for (int k = 0; k < 8; k++) {
            double deg = 22.5 + 45 * k;
            for (int r : new int[]{25, 35, 44}) {
                int x = px(r, deg), z = pz(r, deg);
                if (Math.abs(x) <= 9 && z > 17) continue;
                e.box(x - 1, floor + 1, z - 1, x + 1, floor + 2, z + 1, CHISELED_POLISHED_BLACKSTONE);
                for (int y = floor + 3; y <= top - 3; y++) {
                    int rel = y - floor;
                    Material m = (rel % 9 == 0) ? SHROOMLIGHT : (rel % 9 == 1 || rel % 9 == 8) ? GILDED_BLACKSTONE : POLISHED_BLACKSTONE_BRICKS;
                    e.box(x - 1, y, z - 1, x + 1, y, z + 1, m);
                    e.set(x - 1, y, z - 1, DEEPSLATE_BRICKS);
                    e.set(x + 1, y, z + 1, DEEPSLATE_BRICKS);
                }
                e.box(x - 2, top - 2, z - 2, x + 2, top, z + 2, CHISELED_POLISHED_BLACKSTONE);
                e.box(x - 2, top - 1, z - 2, x + 2, top - 1, z + 2, GILDED_BLACKSTONE);
            }
        }
    }

    /** Ornamental frame around the central vault door on both faces: gear teeth, crimson rings, skull crown. */
    private void doorOrnament(int top) {
        int f = floor;
        int cy = f + 8;
        e.box(-13, f + 1, 17, 13, f + 30, 23, DEEPSLATE_TILES);
        for (int z : new int[]{16, 24}) {
            BlockFace face = z == 16 ? BlockFace.NORTH : BlockFace.SOUTH;
            for (int dx = -13; dx <= 13; dx++)
                for (int dy = -8; dy <= 20; dy++) {
                    double r = Math.hypot(dx, dy);
                    double ang = Math.atan2(dy, dx);
                    Material m = null;
                    if (r >= 7.5 && r < 8.8) m = Math.sin(ang * 16) > 0 ? GILDED_BLACKSTONE : CHISELED_POLISHED_BLACKSTONE;
                    else if (r >= 8.8 && r < 10.3) m = Math.sin(ang * 8 + 0.4) > 0.2 ? RED_NETHER_BRICKS : POLISHED_BLACKSTONE_BRICKS;
                    else if (r >= 10.3 && r < 11.1) m = CRYING_OBSIDIAN;
                    else if (r >= 11.1 && r < 12.4 && Math.abs(Math.sin(ang * 4)) < 0.2) m = NETHERITE_BLOCK;
                    if (m == null || f + 8 + dy <= f) continue;
                    e.set(dx, cy + dy, z, m);
                    if (r >= 8.8 && r < 10.3 && Math.sin(ang * 8 + 0.4) > 0.9) e.set(dx, cy + dy, z + (z == 16 ? -1 : 1), litLamp());
                }
            e.set(0, cy + 15, z + (z == 16 ? -1 : 1), e.dir(SKELETON_WALL_SKULL, face));
            e.set(0, cy + 14, z + (z == 16 ? -1 : 1), e.dir(RED_WALL_BANNER, face));
            for (int sx = -1; sx <= 1; sx += 2) {
                e.set(sx * 5, cy + 14, z + (z == 16 ? -1 : 1), e.dir(SKELETON_WALL_SKULL, face));
                e.set(sx * 5, cy + 13, z + (z == 16 ? -1 : 1), e.dir(RED_WALL_BANNER, face));
                for (int y = f + 1; y <= f + 26; y++) e.set(sx * 12, y, z + (z == 16 ? -1 : 1), (y - f) % 7 == 0 ? SHROOMLIGHT : POLISHED_BLACKSTONE_BRICKS);
            }
        }
        // the door shaft must stay clear for the lifting disc
        e.box(-7, f + 1, 19, 7, f + 30, 21, AIR);
        for (int dz = 17; dz <= 23; dz++)
            for (int dy = -7; dy <= 7; dy++)
                for (int dx = -7; dx <= 7; dx++)
                    if (dx * dx + dy * dy <= 56) e.set(dx, f + 8 + dy, dz, AIR);
        e.box(-7, f + 1, 19, 7, f + 30, 21, AIR);
    }

    private void pedestal(int x, int z, int w, Material m) {
        e.box(x - w, floor + 1, z - w, x + w, floor + 1, z + w, CHISELED_POLISHED_BLACKSTONE);
        e.box(x - w + 1, floor + 2, z - w + 1, x + w - 1, floor + 2, z + w - 1, m == null ? POLISHED_BLACKSTONE_BRICKS : m);
    }

    private void treasureMound(int x, int z, Material m, Material cap) {
        e.box(x - 2, floor + 1, z - 2, x + 2, floor + 1, z + 2, m);
        e.box(x - 1, floor + 2, z - 1, x + 1, floor + 3, z + 1, m);
        e.set(x, floor + 4, z, cap);
        e.set(x - 2, floor + 2, z, RAW_GOLD_BLOCK);
        e.set(x + 2, floor + 2, z, RAW_GOLD_BLOCK);
        e.set(x, floor + 2, z - 2, RAW_GOLD_BLOCK);
        e.set(x, floor + 2, z + 2, RAW_GOLD_BLOCK);
        e.set(x - 2, floor + 2, z - 2, SOUL_LANTERN);
        e.set(x + 2, floor + 2, z + 2, SOUL_LANTERN);
    }

    private void figure(int x, int z, BlockFace face, Material body, Material head, Material eye, boolean wither) {
        int f = floor;
        int dz = face.getModZ() >= 0 ? 1 : -1;
        pedestal(x, z, 2, null);
        e.box(x - 1, f + 3, z - 1, x - 1, f + 6, z, BLACKSTONE);
        e.box(x + 1, f + 3, z - 1, x + 1, f + 6, z, BLACKSTONE);
        e.box(x - 1, f + 7, z - 1, x + 1, f + 7, z + 1, POLISHED_BLACKSTONE);
        e.box(x - 1, f + 8, z - 1, x + 1, f + 11, z + 1, body);
        for (int y = f + 9; y <= f + 11; y += 2) e.box(x - 1, y, z + dz * 2, x + 1, y, z + dz * 2, RED_NETHER_BRICKS);
        e.box(x - 2, f + 11, z - 1, x - 2, f + 12, z + 1, GILDED_BLACKSTONE);
        e.box(x + 2, f + 11, z - 1, x + 2, f + 12, z + 1, GILDED_BLACKSTONE);
        e.box(x - 3, f + 7, z, x - 3, f + 11, z, BLACKSTONE_WALL);
        e.box(x + 3, f + 7, z, x + 3, f + 11, z, BLACKSTONE_WALL);
        e.box(x + 3, f + 3, z + dz * 2, x + 3, f + 13, z + dz * 2, IRON_BARS);
        e.set(x + 3, f + 7, z + dz * 2, NETHERITE_BLOCK);
        if (wither) {
            for (int k = -1; k <= 1; k++) e.set(x + k * 2, f + 13, z, WITHER_SKELETON_SKULL);
            e.box(x - 1, f + 12, z - 1, x + 1, f + 12, z + 1, BLACKSTONE);
        } else {
            e.box(x - 1, f + 12, z - 1, x + 1, f + 14, z + 1, head);
            e.set(x - 1, f + 13, z + dz * 2, eye);
            e.set(x + 1, f + 13, z + dz * 2, eye);
            e.set(x - 1, f + 12, z + dz * 2, BONE_BLOCK);
            e.set(x + 1, f + 12, z + dz * 2, BONE_BLOCK);
            e.box(x - 2, f + 14, z, x - 2, f + 17, z, BLACKSTONE_WALL);
            e.box(x + 2, f + 14, z, x + 2, f + 17, z, BLACKSTONE_WALL);
            e.box(x - 1, f + 15, z - 1, x + 1, f + 15, z + 1, GILDED_BLACKSTONE);
        }
    }

    private void ghast(int x, int z, BlockFace face) {
        int f = floor;
        int dz = face.getModZ() >= 0 ? 1 : -1;
        pedestal(x, z, 2, null);
        e.box(x - 2, f + 6, z - 2, x + 2, f + 10, z + 2, WHITE_CONCRETE);
        e.box(x - 1, f + 8, z + dz * 3, x - 1, f + 9, z + dz * 3, BLACK_CONCRETE);
        e.box(x + 1, f + 8, z + dz * 3, x + 1, f + 9, z + dz * 3, BLACK_CONCRETE);
        e.box(x - 1, f + 7, z + dz * 3, x + 1, f + 7, z + dz * 3, GRAY_CONCRETE);
        for (int a = -1; a <= 1; a++)
            for (int b = -1; b <= 1; b++) e.box(x + a * 2, f + 3 + ((a + b) & 1), z + b * 2, x + a * 2, f + 5, z + b * 2, WHITE_WOOL);
    }

    private void blaze(int x, int z, BlockFace face) {
        int f = floor;
        int dz = face.getModZ() >= 0 ? 1 : -1;
        pedestal(x, z, 2, null);
        e.box(x - 1, f + 9, z - 1, x + 1, f + 11, z + 1, YELLOW_CONCRETE);
        e.set(x - 1, f + 10, z + dz * 2, BLACK_CONCRETE);
        e.set(x + 1, f + 10, z + dz * 2, BLACK_CONCRETE);
        e.set(x, f + 9, z + dz * 2, BLACK_CONCRETE);
        for (int k = 0; k < 8; k++) {
            int rx = px(2.2, k * 45), rz = pz(2.2, k * 45);
            e.box(x + rx, f + 3, z + rz, x + rx, f + 6, z + rz, LIGHTNING_ROD);
            int rx2 = px(1.6, k * 45 + 22), rz2 = pz(1.6, k * 45 + 22);
            e.box(x + rx2, f + 6, z + rz2, x + rx2, f + 8, z + rz2, LIGHTNING_ROD);
        }
        e.set(x, f + 7, z, SHROOMLIGHT);
        e.box(x, f + 3, z, x, f + 6, z, ORANGE_TERRACOTTA);
    }

    private void hubStatuesAndTreasure() {
        int f = floor;
        Material[] hoards = {GOLD_BLOCK, DIAMOND_BLOCK, EMERALD_BLOCK, NETHERITE_BLOCK};
        for (int k = 0; k < 8; k++) {
            double deg = 22.5 + 45 * k;
            int x = px(16.3, deg), z = pz(16.3, deg);
            if (z > 12 && Math.abs(x) < 12) continue;
            BlockFace face = towardCenter(x, z);
            if (k % 2 == 0) {
                switch ((k / 2) % 4) {
                    case 0 -> figure(x, z, face, NETHERITE_BLOCK, RED_NETHER_BRICKS, SHROOMLIGHT, true);
                    case 1 -> ghast(x, z, face);
                    case 2 -> blaze(x, z, face);
                    default -> figure(x, z, face, GOLD_BLOCK, PINK_CONCRETE, REDSTONE_BLOCK, false);
                }
            } else {
                treasureMound(x, z, hoards[(k / 2) % 4], k % 4 == 1 ? BEACON : GILDED_BLACKSTONE);
            }
        }
        // the great hoard heaped around the central anchor
        for (int dz = -5; dz <= 5; dz++)
            for (int dx = -5; dx <= 5; dx++) {
                double r = Math.hypot(dx, dz);
                if (r < 2.5 || r > 5) continue;
                int h = (int) Math.round(3.6 - r * 0.55 + ((dx * 7 + dz * 13) & 3) * 0.35);
                for (int y = 0; y < h; y++) {
                    int sel = Math.floorMod(dx * 3 + dz * 5 + y, 5);
                    Material m = sel == 0 ? GOLD_BLOCK : sel == 1 ? RAW_GOLD_BLOCK : sel == 2 ? DIAMOND_BLOCK : sel == 3 ? EMERALD_BLOCK : NETHERITE_BLOCK;
                    e.set(dx, f + 3 + y, dz, m);
                }
            }
        for (int k = 0; k < 4; k++) e.set(px(2.4, k * 90 + 45), f + 4, pz(2.4, k * 90 + 45), SOUL_LANTERN);
        e.set(0, f + 6, 0, RESPAWN_ANCHOR);
        e.set(0, f + 7, 0, GILDED_BLACKSTONE);
    }

    /** A railed gallery ringing the hub, reached by two curving stairways. */
    private void mezzanine() {
        int f = floor;
        int gy = f + 14;
        for (int dz = -18; dz <= 18; dz++)
            for (int dx = -18; dx <= 18; dx++) {
                double r = Math.hypot(dx, dz);
                if (r < 14.6 || r > 17.8) continue;
                if (dz > 12 && Math.abs(dx) < 14) continue;
                e.set(dx, gy, dz, r < 15.4 ? POLISHED_BLACKSTONE_BRICKS : ((dx + dz) & 1) == 0 ? CRIMSON_PLANKS : DARK_OAK_PLANKS);
                e.set(dx, gy - 1, dz, r > 16 ? DEEPSLATE_TILES : AIR);
                if (r < 15.4) {
                    e.set(dx, gy + 1, dz, BLACKSTONE_WALL);
                    if ((dx + dz) % 4 == 0) e.set(dx, gy + 2, dz, SOUL_LANTERN);
                }
            }
        for (int flight = 0; flight < 2; flight++) {
            double start = flight == 0 ? 105 : 285;
            int dir = flight == 0 ? 1 : -1;
            for (int i = 0; i <= 44; i++) {
                double deg = start + dir * i * 3.2;
                int y = f + 1 + (int) Math.floor(i * 13.0 / 44.0);
                for (double rr = 15.8; rr <= 17.4; rr += 0.8) {
                    int x = px(rr, deg), z = pz(rr, deg);
                    if (z > 12 && Math.abs(x) < 14) continue;
                    e.set(x, y, z, POLISHED_BLACKSTONE_BRICKS);
                    if (y - 1 > f) e.set(x, y - 1, z, DEEPSLATE_TILES);
                }
            }
        }
        for (int k = 0; k < 8; k++) {
            double deg = 22.5 + 45 * k;
            int x = px(17, deg), z = pz(17, deg);
            if (z > 12 && Math.abs(x) < 14) continue;
            e.box(x, f + 1, z, x, gy - 1, z, POLISHED_BLACKSTONE_BRICKS);
            e.set(x, gy + 1, z, SHROOMLIGHT);
        }
    }

    /** Banners, skulls and chandeliers inside every chamber. */
    private void wallDecor(int top) {
        for (int s = 0; s < 8; s++) {
            if (s == 2) continue;
            for (double off : new double[]{-11, -4, 4, 11}) {
                double deg = s * 45 + off;
                int x = px(R - 1.2, deg), z = pz(R - 1.2, deg);
                BlockFace face = towardCenter(x, z);
                e.set(x, floor + 12, z, e.dir(SKELETON_WALL_SKULL, face));
                e.set(x, floor + 11, z, e.dir(RED_WALL_BANNER, face));
                e.set(x, floor + 22, z, e.dir(SKELETON_WALL_SKULL, face));
                e.set(x, floor + 21, z, e.dir(RED_WALL_BANNER, face));
            }
            int cxn = px(34, s * 45), czn = pz(34, s * 45);
            e.box(cxn, floor + 22, czn, cxn, top, czn, IRON_BARS);
            e.set(cxn, floor + 21, czn, e.lantern(SOUL_LANTERN, true));
            for (int d = -1; d <= 1; d += 2) {
                e.set(cxn + d, floor + 22, czn, IRON_BARS);
                e.set(cxn, floor + 22, czn + d, IRON_BARS);
                e.set(cxn + d * 2, floor + 21, czn, e.lantern(LANTERN, true));
                e.set(cxn, floor + 21, czn + d * 2, e.lantern(LANTERN, true));
            }
        }
    }

    private void antechamberGuardians() {
        figure(-12, 13, BlockFace.SOUTH, NETHERITE_BLOCK, RED_NETHER_BRICKS, SHROOMLIGHT, false);
        figure(12, 13, BlockFace.SOUTH, NETHERITE_BLOCK, RED_NETHER_BRICKS, SHROOMLIGHT, false);
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int z = 30; z <= 44; z += 6) {
                e.set(sx * 8, floor + 14, z, e.dir(SKELETON_WALL_SKULL, sx > 0 ? BlockFace.WEST : BlockFace.EAST));
                e.set(sx * 8, floor + 13, z, e.dir(RED_WALL_BANNER, sx > 0 ? BlockFace.WEST : BlockFace.EAST));
            }
        }
        for (int z = 28; z <= 46; z += 6) chandelierAnte(z);
    }

    private void chandelierAnte(int z) {
        int top = floor + IH;
        e.box(0, top - 8, z, 0, top, z, IRON_BARS);
        e.set(0, top - 9, z, e.lantern(SOUL_LANTERN, true));
        for (int d = -1; d <= 1; d += 2) {
            e.set(d, top - 8, z, IRON_BARS);
            e.set(d * 2, top - 9, z, e.lantern(LANTERN, true));
        }
    }

    private BlockData chest(BlockFace face, Chest.Type type) {
        Chest c = (Chest) CHEST.createBlockData();
        c.setFacing(face);
        c.setType(type);
        return c;
    }
}
