package dev.netherking.shard;

import dev.netherking.NetherKingPlugin;
import dev.netherking.fx.FakeBlocks;
import dev.netherking.fx.Fx;
import dev.netherking.fx.GodModel;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Light;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Wrath of the Fallen God.
 *
 * Everything the players see is made of BLOCKS (client-side fake blocks) and particles, never of
 * Java-only display entities, so Java and Bedrock (Geyser) players see exactly the same thing:
 * the fracturing ground, the antlered skeletal god forcing its way out of the earth, its rushed right-hand
 * thrust, the compressing orb in its palm, the layered beam, and the apocalypse that follows.
 */
final class WrathAbility {

    private static final Material[] BONE_MATS = {
            Material.GRAY_TERRACOTTA, Material.COBBLED_DEEPSLATE, Material.DEEPSLATE_TILES, Material.GRAY_TERRACOTTA,
            Material.BONE_BLOCK, Material.SMOOTH_BASALT, Material.COBBLED_DEEPSLATE, Material.TUFF};

    private final NetherKingPlugin plugin;
    private final ShardManager shard;
    private final Player caster;
    private final UUID casterId;
    private final World world;
    private final Random rnd = new Random();
    private final int chargeTicks;
    private final double kingDistance;
    private final double viewRadius;
    private final int fxBudget;
    private final Set<UUID> vignetted = new HashSet<>();
    private final Set<UUID> struck = new HashSet<>();
    private final Map<Material, BlockData> data = new HashMap<>();
    private final GodModel.Pose pose = new GodModel.Pose();

    private GodModel model;
    private FakeBlocks blocks;
    private double scale;
    private int ax, ay, az;
    private int fwdX, fwdZ, rightX, rightZ;
    private Vector forward;
    private Location anchor;
    private Location orb;
    private Location lastEye;
    private Location impact;
    private Vector beamDir;
    private double beamLen;
    private double orbRadius;
    private double craterMax;
    private int sinkRel = -1;
    private boolean orbLocked;
    private Apocalypse apoc;
    private Light light15;
    private Map<Long, BlockData> godCells = new HashMap<>();
    private List<Long> godKeys = new ArrayList<>();
    private Map<Long, BlockData> craterCells = new HashMap<>();
    private Map<Long, BlockData> orbCells = new HashMap<>();
    private Map<Long, BlockData> beamCells = new HashMap<>();
    private Map<Long, BlockData> blastCells = new HashMap<>();
    private Map<Long, BlockData> debrisCells = new HashMap<>();
    private final List<int[]> crackPath = new ArrayList<>();       // dx, dz, distance*4
    private final Set<Long> crackKeys = new HashSet<>();
    private final List<double[]> debris = new ArrayList<>();       // x, y, z, vy, age, life, material index
    private final List<double[]> auraWaves = new ArrayList<>();    // radius, strength
    private float[] beamAlong, beamQ, beamAng;
    private long[] beamKey;
    private BukkitTask task;
    private int tick;
    private boolean ended;

    WrathAbility(NetherKingPlugin plugin, ShardManager shard, Player caster) {
        this.plugin = plugin;
        this.shard = shard;
        this.caster = caster;
        this.casterId = caster.getUniqueId();
        this.world = caster.getWorld();
        this.chargeTicks = Math.max(100, plugin.getConfig().getInt("wrath.charge-seconds", 20) * 20);
        this.kingDistance = plugin.getConfig().getDouble("wrath.king-distance", 38.0);
        this.viewRadius = plugin.getConfig().getDouble("wrath.view-radius", 192.0);
        this.fxBudget = plugin.getConfig().getInt("wrath.fx-budget-per-tick", 2800);
    }

    float progress() {
        return Math.min(1f, tick / (float) chargeTicks);
    }

    int secondsLeft() {
        return Math.max(0, (chargeTicks - tick + 19) / 20);
    }

    // ------------------------------------------------------------------ setup

    void start() {
        Location loc = caster.getLocation();
        Vector d = loc.getDirection().setY(0);
        if (d.lengthSquared() < 1e-4) d = new Vector(0, 0, 1);
        d.normalize();
        forward = d;
        if (Math.abs(d.getX()) > Math.abs(d.getZ())) {
            fwdX = d.getX() > 0 ? 1 : -1;
            fwdZ = 0;
        } else {
            fwdX = 0;
            fwdZ = d.getZ() > 0 ? 1 : -1;
        }
        rightX = -fwdZ;
        rightZ = fwdX;
        lastEye = caster.getEyeLocation();
        ax = (int) Math.floor(loc.getX() - d.getX() * kingDistance);
        az = (int) Math.floor(loc.getZ() - d.getZ() * kingDistance);
        ay = groundAt(ax, az, loc.getBlockY());
        anchor = new Location(world, ax + 0.5, ay, az + 0.5);
        double maxH = world.getMaxHeight() - ay - 6;
        double cfg = plugin.getConfig().getDouble("wrath.king-scale", 0.8);
        scale = Math.max(0.35, Math.min(cfg, maxH / (GodModel.FULL_H + 12)));
        model = new GodModel(scale);
        craterMax = 32 * scale;
        light15 = (Light) Material.LIGHT.createBlockData();
        light15.setLevel(15);
        double[] oc = model.orbCentre(1);
        orb = modelPoint(oc[0], oc[1], oc[2]);
        buildCracks();
        blocks = new FakeBlocks(world);
        blocks.setViewers(viewers());
        pose.u = 0;
        pose.reach = 0;
        pose.spread = 0;
        pose.leftT = 0;
        pose.ghost = 0;
        pose.frags = 0;
        world.playSound(anchor, Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.HOSTILE, 6f, 0.4f);
        world.playSound(anchor, Sound.ENTITY_WARDEN_EMERGE, SoundCategory.HOSTILE, 6f, 0.5f);
        for (Player p : near(anchor, 90)) {
            p.showTitle(Title.title(Component.text("THE EARTH SPLITS", NamedTextColor.DARK_RED),
                    Component.text("Something ancient forces its way up...", NamedTextColor.RED),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofMillis(2200), Duration.ofMillis(600))));
        }
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::run, 1L, 1L);
    }

    private int groundAt(int x, int z, int fallbackY) {
        if (world.getEnvironment() != World.Environment.NORMAL) return fallbackY;
        int y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1;
        if (Math.abs(y - fallbackY) > 14) return fallbackY;
        return y;
    }

    private BlockData bd(Material m) {
        return data.computeIfAbsent(m, Material::createBlockData);
    }

    /** World location (block centre) of a model cell. */
    private Location cell(int mx, int my, int mz) {
        int wx = ax + mx * rightX + mz * fwdX;
        int wz = az + mx * rightZ + mz * fwdZ;
        return new Location(world, wx + 0.5, ay + my + 0.5, wz + 0.5);
    }

    private Location modelPoint(double mx, double my, double mz) {
        double wx = ax + 0.5 + mx * rightX + mz * fwdX;
        double wz = az + 0.5 + mx * rightZ + mz * fwdZ;
        return new Location(world, wx, ay + my, wz);
    }

    private List<Player> viewers() {
        List<Player> out = new ArrayList<>();
        for (Player p : world.getPlayers()) {
            if (p.getUniqueId().equals(casterId)) {
                out.add(p);
                continue;
            }
            Location l = p.getLocation();
            boolean ok = l.distanceSquared(anchor) <= viewRadius * viewRadius;
            if (!ok && orb != null) ok = l.distanceSquared(orb) <= viewRadius * viewRadius;
            if (!ok && impact != null) ok = l.distanceSquared(impact) <= viewRadius * viewRadius;
            if (ok) out.add(p);
        }
        return out;
    }

    private List<Player> near(Location c, double radius) {
        List<Player> out = new ArrayList<>();
        for (Player p : world.getPlayers()) if (p.getLocation().distanceSquared(c) <= radius * radius) out.add(p);
        return out;
    }

    private static double clamp(double v) {
        return v < 0 ? 0 : (v > 1 ? 1 : v);
    }

    private static double smooth(double t) {
        t = clamp(t);
        return t * t * (3 - 2 * t);
    }

    /** Stuttering ease: n violent lunges separated by short pauses, the way something heaves itself out of rock. */
    private static double lurch(double x, int n) {
        x = clamp(x);
        if (x >= 1) return 1;
        double v = x * n;
        int i = (int) Math.floor(v);
        double f = v - i;
        double s = smooth(Math.min(1, f * 1.7));
        return (i + s) / n;
    }

    // ------------------------------------------------------------------ block sets

    private BlockData boneBlock(int wx, int wy, int wz) {
        int h = Math.floorMod(wx * 7 + wy * 13 + wz * 29 + (wx ^ wz) * 3, BONE_MATS.length);
        return bd(BONE_MATS[h]);
    }

    /**
     * Crimson energy running through the bones: a bright band that travels up the spine and out along the
     * right arm towards the palm, faster and wider as the charge builds.
     */
    private BlockData bone(byte kind, int mx, int my, int mz, int wx, int wy, int wz, double energy) {
        if (energy > 0.02) {
            double phase;
            double width = 1.0 + 2.2 * energy;
            if (kind == GodModel.ARM_R) phase = Math.floorMod((int) Math.round(model.armDistance(mx, my, mz) * 1.1 - tick * (0.5 + 0.9 * energy) * 3), 22) / 1.0;
            else phase = Math.floorMod((int) Math.round(my * 1.0 - tick * (0.5 + 0.5 * energy) * 2), 26) / 1.0;
            if (phase < width) return bd(Material.REDSTONE_BLOCK);
            if (phase < width + 2.0) return bd(Material.NETHER_WART_BLOCK);
        }
        return boneBlock(wx, wy, wz);
    }

    private void updateGod() {
        double energy = clamp((tick - chargeTicks * 0.34) / (chargeTicks * 0.5));
        if (sinkRel >= 0) energy = Math.max(0.3, energy * 0.7);
        Map<Long, Byte> cells = model.build(pose);
        Map<Long, BlockData> out = new HashMap<>(cells.size() * 2);
        List<Long> keys = new ArrayList<>(cells.size() / 3);
        double beat = 0.5 + 0.5 * Math.sin(tick * 0.28);
        for (Map.Entry<Long, Byte> en : cells.entrySet()) {
            int mx = GodModel.kx(en.getKey());
            int my = GodModel.ky(en.getKey());
            int mz = GodModel.kz(en.getKey());
            int wx = ax + mx * rightX + mz * fwdX;
            int wz = az + mx * rightZ + mz * fwdZ;
            int wy = ay + my;
            BlockData b;
            switch (en.getValue()) {
                case GodModel.BONE, GodModel.RIB -> b = bone(en.getValue(), mx, my, mz, wx, wy, wz, energy);
                case GodModel.ARM_R -> b = bone(GodModel.ARM_R, mx, my, mz, wx, wy, wz, energy);
                case GodModel.JOINT -> b = bd((wx + wy + wz) % 5 == 0 ? Material.POLISHED_BLACKSTONE : Material.BLACKSTONE);
                case GodModel.TOOTH -> b = bd(Material.BONE_BLOCK);
                case GodModel.EYE -> b = bd(beat > 0.55 ? Material.REDSTONE_BLOCK : Material.SHROOMLIGHT);
                case GodModel.DARK -> b = bd(Material.BLACK_CONCRETE);
                case GodModel.HORN -> b = bd((wx * 3 + wz) % 7 == 0 ? Material.DEEPSLATE_TILES : Material.POLISHED_BLACKSTONE);
                case GodModel.CORE -> b = bd(beat > 0.5 ? Material.SHROOMLIGHT : Material.MAGMA_BLOCK);
                case GodModel.LIGHT -> b = light15;
                case GodModel.GHOST -> b = bd(Material.RED_STAINED_GLASS);
                case GodModel.WISP -> b = bd(Math.floorMod(wx + wy * 3 + wz, 5) == 0 ? Material.GRAY_STAINED_GLASS : Material.BLACK_STAINED_GLASS);
                case GodModel.FRAG -> b = bd(Math.floorMod(wx + wy + wz, 3) == 0 ? Material.BONE_BLOCK : Material.POLISHED_BLACKSTONE);
                default -> b = bd(Material.GRAY_TERRACOTTA);
            }
            long k = FakeBlocks.pos(wx, wy, wz);
            out.put(k, b);
            if (en.getValue() == GodModel.BONE || en.getValue() == GodModel.JOINT || en.getValue() == GodModel.RIB) keys.add(k);
        }
        godCells = out;
        godKeys = keys;
    }

    /** Pre-computes jagged radial fractures spreading from the spot the god will rise from. */
    private void buildCracks() {
        Random r = new Random(world.getSeed() ^ ((long) ax * 31 + az));
        int cracks = 11;
        double maxLen = craterMax * 1.25;
        List<double[]> heads = new ArrayList<>();   // x, z, angle, remaining
        for (int i = 0; i < cracks; i++) heads.add(new double[]{0, 0, i * 2 * Math.PI / cracks + r.nextDouble() * 0.4, maxLen * (0.7 + r.nextDouble() * 0.5)});
        while (!heads.isEmpty()) {
            double[] h = heads.remove(heads.size() - 1);
            while (h[3] > 0) {
                h[2] += (r.nextDouble() - 0.5) * 0.7;
                h[0] += Math.cos(h[2]);
                h[1] += Math.sin(h[2]);
                h[3] -= 1;
                int dx = (int) Math.round(h[0]), dz = (int) Math.round(h[1]);
                long k = ((long) dx << 32) ^ (dz & 0xFFFFFFFFL);
                if (crackKeys.add(k)) crackPath.add(new int[]{dx, dz, (int) Math.round(Math.sqrt(dx * dx + dz * dz) * 4)});
                if (r.nextDouble() < 0.035 && h[3] > 6) heads.add(new double[]{h[0], h[1], h[2] + (r.nextBoolean() ? 0.8 : -0.8), h[3] * 0.6});
            }
        }
    }

    /** Ground glows crimson, dark energy creeps outward and the earth cracks open. */
    private void updateCrater(double radius) {
        Map<Long, BlockData> out = new HashMap<>();
        if (radius < 1) {
            craterCells = out;
            return;
        }
        int r = (int) Math.ceil(radius);
        double pulse = 0.5 + 0.5 * Math.sin(tick * 0.4);
        for (int dx = -r; dx <= r; dx++)
            for (int dz = -r; dz <= r; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > radius || d < 0.8) continue;
                int wx = ax + dx, wz = az + dz;
                if (!world.isChunkLoaded(wx >> 4, wz >> 4)) continue;
                if (!world.getBlockAt(wx, ay - 1, wz).getType().isSolid()) continue;
                long ck = ((long) dx << 32) ^ (dz & 0xFFFFFFFFL);
                boolean crack = crackKeys.contains(ck);
                double v = Math.floorMod(wx * 31 + wz * 17, 100) / 100.0;
                double edge = (radius - d) / radius;
                Material m;
                if (crack) m = (v < 0.5 + 0.3 * pulse) ? Material.MAGMA_BLOCK : Material.SHROOMLIGHT;
                else if (d < 3 * scale + 1) m = Material.BLACKSTONE;
                else if (edge < 0.12) m = Material.BLACK_CONCRETE_POWDER;             // dark energy at the leading edge
                else m = v < 0.40 ? Material.CRIMSON_NYLIUM : v < 0.62 ? Material.NETHERRACK : v < 0.85 ? Material.COBBLED_DEEPSLATE : Material.BLACKSTONE;
                out.put(FakeBlocks.pos(wx, ay - 1, wz), bd(m));
                boolean near = false;
                if (!crack && v > 0.9 && d > 3 * scale) {
                    for (int ddx = -1; ddx <= 1 && !near; ddx++)
                        for (int ddz = -1; ddz <= 1; ddz++)
                            if (crackKeys.contains(((long) (dx + ddx) << 32) ^ ((dz + ddz) & 0xFFFFFFFFL))) {
                                near = true;
                                break;
                            }
                }
                if (near && pose.u < 0.95) out.put(FakeBlocks.pos(wx, ay, wz), bd(Material.COBBLED_DEEPSLATE));   // heaved slabs beside the fractures
            }
        craterCells = out;
    }

    private void updateOrb(double radius) {
        orbRadius = radius;
        if (!orbLocked) {
            double[] oc = model.orbCentre(radius);
            orb = modelPoint(oc[0], oc[1], oc[2]);
        }
        Map<Long, BlockData> out = new HashMap<>();
        if (radius > 0.4) {
            int ox = orb.getBlockX(), oy = orb.getBlockY(), oz = orb.getBlockZ();
            double squeeze = 1.0 - 0.07 * (1 - ((tick % 18) / 18.0));      // the sphere visibly compresses and rebounds
            double rr = radius * squeeze;
            int r = (int) Math.ceil(rr);
            BlockData glassRed = bd(Material.RED_STAINED_GLASS);
            BlockData glassBlack = bd(Material.BLACK_STAINED_GLASS);
            double spin = tick * 0.22;
            for (int dx = -r; dx <= r; dx++)
                for (int dy = -r; dy <= r; dy++)
                    for (int dz = -r; dz <= r; dz++) {
                        double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                        if (d > rr) continue;
                        double ang = Math.atan2(dz, dx) * 2.5 / Math.PI + dy * 0.18 + spin;
                        int band = Math.floorMod((int) Math.floor(ang + d * 0.25), 4);
                        BlockData b;
                        if (rr < 2.2) b = bd(band < 2 ? Material.SHROOMLIGHT : Material.MAGMA_BLOCK);
                        else if (d < rr * 0.2) b = bd(Material.SHROOMLIGHT);
                        else if (d < rr * 0.5) b = bd(band == 0 ? Material.REDSTONE_BLOCK : band == 1 ? Material.RED_CONCRETE : band == 2 ? Material.MAGMA_BLOCK : Material.NETHER_WART_BLOCK);
                        else if (d > rr - 1.4) b = band == 3 ? glassBlack : band == 0 ? bd(Material.REDSTONE_BLOCK) : glassRed;
                        else b = band == 1 ? glassBlack : glassRed;
                        out.put(FakeBlocks.pos(ox + dx, oy + dy, oz + dz), b);
                    }
            out.put(FakeBlocks.pos(ox, oy, oz), light15);
        }
        orbCells = out;
    }

    /** Pre-computes every cell of the beam cylinder once, with its distance along and around the axis. */
    private void prepareBeam(double maxRadius) {
        Map<Long, float[]> map = new HashMap<>();
        double ox = orb.getX(), oy = orb.getY(), oz = orb.getZ();
        double bx = beamDir.getX(), by = beamDir.getY(), bz = beamDir.getZ();
        Vector up = Math.abs(by) > 0.95 ? new Vector(1, 0, 0) : new Vector(0, 1, 0);
        Vector u = beamDir.clone().crossProduct(up).normalize();
        Vector v = beamDir.clone().crossProduct(u).normalize();
        int r = (int) Math.ceil(maxRadius) + 1;
        for (double t = 0; t <= beamLen; t += 0.8) {
            int cx0 = (int) Math.floor(ox + bx * t), cy0 = (int) Math.floor(oy + by * t), cz0 = (int) Math.floor(oz + bz * t);
            for (int dx = -r; dx <= r; dx++)
                for (int dy = -r; dy <= r; dy++)
                    for (int dz = -r; dz <= r; dz++) {
                        int x = cx0 + dx, y = cy0 + dy, z = cz0 + dz;
                        long k = FakeBlocks.pos(x, y, z);
                        if (map.containsKey(k)) continue;
                        double qx = x + 0.5 - ox, qy = y + 0.5 - oy, qz = z + 0.5 - oz;
                        double along = qx * bx + qy * by + qz * bz;
                        if (along < -0.5 || along > beamLen + 0.5) continue;
                        double px = qx - bx * along, py = qy - by * along, pz = qz - bz * along;
                        double dist = Math.sqrt(px * px + py * py + pz * pz);
                        if (dist > maxRadius) continue;
                        double pu = px * u.getX() + py * u.getY() + pz * u.getZ();
                        double pv = px * v.getX() + py * v.getY() + pz * v.getZ();
                        map.put(k, new float[]{(float) along, (float) (dist / maxRadius), (float) Math.atan2(pv, pu)});
                    }
        }
        int n = map.size();
        beamKey = new long[n];
        beamAlong = new float[n];
        beamQ = new float[n];
        beamAng = new float[n];
        int i = 0;
        for (Map.Entry<Long, float[]> en : map.entrySet()) {
            beamKey[i] = en.getKey();
            beamAlong[i] = en.getValue()[0];
            beamQ[i] = en.getValue()[1];
            beamAng[i] = en.getValue()[2];
            i++;
        }
    }

    /**
     * Beam layers, from the axis outward: a bright crimson core, a swirling red/dark-red body and an outer
     * shell of dark red and black energy ribbons that spiral along the beam.
     *
     * @param grow  fraction of the beam length that has been fired
     * @param pulse overall radius factor (1 = full thickness)
     */
    private void updateBeam(double grow, double pulse) {
        Map<Long, BlockData> out = new HashMap<>();
        if (beamKey != null && pulse > 0.04 && grow > 0) {
            double len = beamLen * grow;
            BlockData core = bd(Material.REDSTONE_BLOCK);
            BlockData coreHot = bd(Material.SHROOMLIGHT);
            BlockData mid1 = bd(Material.RED_CONCRETE), mid2 = bd(Material.NETHER_WART_BLOCK), mid3 = bd(Material.RED_NETHER_BRICKS);
            BlockData glassRed = bd(Material.RED_STAINED_GLASS), glassBlack = bd(Material.BLACK_STAINED_GLASS);
            double t = tick * 0.42;
            for (int i = 0; i < beamKey.length; i++) {
                float along = beamAlong[i];
                if (along > len) continue;
                double q = beamQ[i] / pulse;
                if (q > 1.0) continue;
                BlockData b;
                if (q < 0.26) {
                    b = (q < 0.1 && (Math.floorMod((int) Math.floor(along * 0.7 - tick * 0.9), 5) == 0)) ? coreHot : core;
                } else if (q < 0.34 && Math.floorMod((int) (along), 6) == 0 && beamAng[i] > 0) {
                    b = light15;
                } else if (q < 0.62) {
                    int band = Math.floorMod((int) Math.floor(along * 0.5 - tick * 1.1 + beamAng[i] * 1.9), 4);
                    b = band == 0 ? mid1 : band == 1 ? mid2 : band == 2 ? mid1 : mid3;
                } else {
                    // two counter-rotating ribbons; the gaps between them are left open
                    double a1 = (along * 0.16 + beamAng[i] / (2 * Math.PI) * 2 - t * 0.2) % 1.0;
                    if (a1 < 0) a1 += 1;
                    double a2 = (along * 0.11 - beamAng[i] / (2 * Math.PI) * 3 + t * 0.15) % 1.0;
                    if (a2 < 0) a2 += 1;
                    if (a1 < 0.36) b = glassRed;
                    else if (a2 < 0.3) b = glassBlack;
                    else if (q < 0.74 && a1 < 0.5) b = glassRed;
                    else continue;
                }
                out.put(beamKey[i], b);
            }
        }
        beamCells = out;
    }

    private void updateBlast(double radius) {
        Map<Long, BlockData> out = new HashMap<>();
        if (radius > 0.5 && impact != null) {
            int ix = impact.getBlockX(), iy = impact.getBlockY() + 2, iz = impact.getBlockZ();
            int r = (int) Math.ceil(radius);
            BlockData glass = bd(Material.RED_STAINED_GLASS);
            BlockData hot = bd(Material.REDSTONE_BLOCK);
            BlockData white = bd(Material.SHROOMLIGHT);
            for (int dx = -r; dx <= r; dx++)
                for (int dy = -r; dy <= r; dy++)
                    for (int dz = -r; dz <= r; dz++) {
                        double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                        if (d > radius) continue;
                        if (d < radius * 0.45) {
                            out.put(FakeBlocks.pos(ix + dx, iy + dy, iz + dz), white);       // blinding core: the impact flash
                        } else if (d >= radius - 2.0) {
                            out.put(FakeBlocks.pos(ix + dx, iy + dy, iz + dz), ((dx + dy + dz) & 3) == 0 ? hot : glass);
                        }
                    }
        }
        blastCells = out;
    }

    /** Rock torn from the ground drifts upward towards the gathering energy. */
    private void updateDebris(double p) {
        Map<Long, BlockData> out = new HashMap<>();
        if (p > 0 && tick % 4 == 0 && debris.size() < 10 + 26 * p) {
            double a = rnd.nextDouble() * Math.PI * 2, r = (5 + rnd.nextDouble() * 24) * Math.max(0.5, scale);
            debris.add(new double[]{ax + 0.5 + Math.cos(a) * r, ay + 0.5, az + 0.5 + Math.sin(a) * r, 0.12 + rnd.nextDouble() * 0.25, 0, 50 + rnd.nextInt(60), rnd.nextInt(4)});
        }
        Material[] mats = {Material.COBBLED_DEEPSLATE, Material.NETHERRACK, Material.BLACKSTONE, Material.MAGMA_BLOCK};
        for (int i = debris.size() - 1; i >= 0; i--) {
            double[] d = debris.get(i);
            d[4] += 1;
            d[3] += 0.012;
            d[1] += d[3] * 1.5;
            d[0] += (orb.getX() - d[0]) * 0.012;
            d[2] += (orb.getZ() - d[2]) * 0.012;
            if (d[4] > d[5]) {
                debris.remove(i);
                continue;
            }
            out.put(FakeBlocks.pos((int) Math.floor(d[0]), (int) Math.floor(d[1]), (int) Math.floor(d[2])), bd(mats[(int) d[6]]));
        }
        debrisCells = out;
    }

    private void push() {
        Map<Long, BlockData> all = new HashMap<>(craterCells.size() + godCells.size() + orbCells.size() + beamCells.size() + blastCells.size() + debrisCells.size());
        all.putAll(craterCells);
        all.putAll(debrisCells);
        all.putAll(godCells);
        all.putAll(orbCells);
        all.putAll(beamCells);
        all.putAll(blastCells);
        blocks.apply(all);
    }

    // ------------------------------------------------------------------ main loop

    private void run() {
        try {
            if (ended) return;
            Player online = Bukkit.getPlayer(casterId);
            if (online != null && online.isOnline() && online.getWorld().equals(world)) lastEye = online.getEyeLocation();
            if (tick % 20 == 0) blocks.setViewers(viewers());
            if (tick < chargeTicks) charge();
            else if (tick == chargeTicks) fire();
            else afterFire(tick - chargeTicks);
            blocks.refresh(120);
            blocks.flush(fxBudget);
            tick++;
        } catch (Throwable t) {
            plugin.getLogger().log(Level.SEVERE, "Wrath of the Fallen God failed", t);
            abort();
        }
    }

    // timeline, as fractions of the charge: ground cracks 0-.12, skull .08-.17, torso .17-.29, right hand
    // thrust .28-.34, fingers spread .30-.38, lower body out .33-.46, shroud forms .36-.5, orb .38-1.0
    private void charge() {
        double T = chargeTicks;
        double f = tick / T;
        double u;
        if (f < 0.17) u = 0.32 * lurch((f - 0.08) / 0.09, 3);
        else if (f < 0.33) u = 0.32 + 0.34 * lurch((f - 0.17) / 0.12, 4);
        else u = 0.66 + 0.34 * smooth((f - 0.33) / 0.13);
        pose.u = u;
        double rr = clamp((f - 0.28) / 0.06);
        pose.reach = 1 - (1 - rr) * (1 - rr) * (1 - rr);
        pose.spread = smooth((f - 0.30) / 0.08);
        pose.leftT = smooth((f - 0.40) / 0.10);
        pose.ghost = smooth((f - 0.36) / 0.14);
        pose.frags = smooth((f - 0.42) / 0.13);
        pose.time = tick;
        double orbStart = 0.38, p = clamp((f - orbStart) / (1 - orbStart));
        boolean moving = f < 0.5;
        boolean dirty = false;
        if (f >= 0.08 && ((moving && tick % 2 == 0) || tick % 4 == 0)) {
            updateGod();
            dirty = true;
        }
        if ((moving && tick % 4 == 0) || tick % 8 == 0) {
            double base = craterMax * 0.55 * smooth(tick / (0.12 * T));
            updateCrater(base + craterMax * 0.45 * smooth(p * 1.1));
            dirty = true;
        }
        if (p > 0 && tick % 3 == 0) {
            double maxR = model.maxOrbRadius() * 0.95;
            updateOrb((0.8 + (maxR - 0.8) * Math.pow(p, 1.35)) * (0.98 + 0.03 * Math.sin(tick * 0.6)));
            dirty = true;
        }
        if (tick % 2 == 0 && (p > 0 || !debris.isEmpty())) {
            updateDebris(p);
            dirty = true;
        }
        if (dirty) push();
        phaseEffects(f, u, p);
    }

    private void phaseEffects(double f, double u, double p) {
        double T = chargeTicks;
        Particle.DustOptions dark = new Particle.DustOptions(Color.fromRGB(70, 0, 10), 2.6f);
        Particle.DustOptions red = new Particle.DustOptions(Color.fromRGB(255, 20, 25), 2.2f);
        Particle.DustOptions blackD = new Particle.DustOptions(Color.fromRGB(8, 0, 3), 3.2f);
        double reach = (6 + 26 * Math.max(0.5, scale));
        // 1) ground glows, fractures, rumbles
        if (f < 0.5) {
            if (tick % 10 == 0) world.playSound(anchor, Sound.BLOCK_DEEPSLATE_BREAK, SoundCategory.HOSTILE, 6f, 0.5f);
            if (tick % 24 == 0) world.playSound(anchor, Sound.ENTITY_WARDEN_DIG, SoundCategory.HOSTILE, 6f, 0.5f);
            double spread = craterMax * smooth(Math.max(0.1, f / 0.12)) * 0.9;
            for (int i = 0; i < 16; i++) {
                double a = rnd.nextDouble() * Math.PI * 2, r = rnd.nextDouble() * spread;
                double x = ax + 0.5 + Math.cos(a) * r, z = az + 0.5 + Math.sin(a) * r;
                Fx.p(world, Particle.BLOCK, x, ay + 0.3, z, 4, 0.4, 0.2, 0.4, 0.1, bd(Material.NETHERRACK));
                if (i % 3 == 0) Fx.p(world, Particle.LAVA, x, ay + 0.3, z, 1, 0.3, 0.1, 0.3, 0);
                if (i % 4 == 0) Fx.p(world, Particle.DUST, x, ay + 0.6, z, 2, 0.8, 0.2, 0.8, 0, i % 8 == 0 ? red : blackD);   // glow and creeping dark energy
                if (i % 5 == 0) Fx.p(world, Particle.LARGE_SMOKE, x, ay + 0.4, z, 1, 0.3, 0.5, 0.3, 0.02);
            }
        }
        // 2) heaving, thrust and spread: each stage has its own sound and a hard shake
        if (tick == (int) (0.08 * T)) world.playSound(anchor, Sound.ENTITY_WARDEN_ROAR, SoundCategory.HOSTILE, 7f, 0.5f);
        if (f > 0.08 && f < 0.33 && tick % 12 == 0) {
            world.playSound(anchor, Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.HOSTILE, 6f, 0.45f);
            Fx.p(world, Particle.BLOCK, ax + 0.5, ay + 1, az + 0.5, 70, 8 * scale, 1, 8 * scale, 0.35, bd(Material.COBBLED_DEEPSLATE));
            for (Player pl : near(anchor, 110)) pl.sendHurtAnimation((float) (rnd.nextDouble() * 360));
        }
        if (tick == (int) (0.28 * T)) {
            world.playSound(anchor, Sound.ENTITY_ENDER_DRAGON_GROWL, SoundCategory.HOSTILE, 8f, 0.45f);
            world.playSound(anchor, Sound.ENTITY_WITHER_SHOOT, SoundCategory.HOSTILE, 8f, 0.4f);
        }
        if (tick == (int) (0.31 * T)) {
            world.playSound(anchor, Sound.ENTITY_WARDEN_ROAR, SoundCategory.HOSTILE, 9f, 0.4f);
            for (Player pl : near(anchor, 120)) pl.sendHurtAnimation(0f);
        }
        if (tick == (int) (0.40 * T)) world.playSound(anchor, Sound.ENTITY_GHAST_SCREAM, SoundCategory.HOSTILE, 8f, 0.4f);
        if (tick == (int) (0.46 * T)) {
            world.playSound(anchor, Sound.ENTITY_WITHER_SPAWN, SoundCategory.HOSTILE, 8f, 0.5f);
            for (Player pl : near(anchor, 120)) {
                pl.showTitle(Title.title(Component.text("THE FALLEN NETHER GOD", NamedTextColor.DARK_RED),
                        Component.text("Its hand opens. The sky begins to burn.", NamedTextColor.RED),
                        Title.Times.times(Duration.ofMillis(300), Duration.ofMillis(2600), Duration.ofMillis(800))));
            }
        }
        // 3) the smoke of the ghostly lower body and swirling embers
        if (pose.ghost > 0.05 && tick % 2 == 0) {
            for (int i = 0; i < 8; i++) {
                double a = rnd.nextDouble() * Math.PI * 2, r = (3 + rnd.nextDouble() * 9) * scale;
                double y = ay + (2 + rnd.nextDouble() * 22) * scale;
                Fx.p(world, Particle.LARGE_SMOKE, ax + 0.5 + Math.cos(a) * r, y, az + 0.5 + Math.sin(a) * r, 1, 0.3, 0.3, 0.3, 0.02);
                if (i % 2 == 0) Fx.p(world, Particle.SOUL, ax + 0.5 + Math.cos(a) * r, y, az + 0.5 + Math.sin(a) * r, 1, 0.2, 0.4, 0.2, 0.02);
                if (i % 3 == 0) Fx.p(world, Particle.DUST, ax + 0.5 + Math.cos(a) * r, y, az + 0.5 + Math.sin(a) * r, 2, 0.5, 0.5, 0.5, 0, i % 6 == 0 ? red : dark);
            }
        }
        // 4) dark crimson energy clinging to the bones
        if (!godKeys.isEmpty() && tick % 2 == 0) {
            int n = (int) (8 + 24 * Math.min(1, u));
            for (int i = 0; i < n; i++) {
                long k = godKeys.get(rnd.nextInt(godKeys.size()));
                double x = FakeBlocks.px(k) + 0.5, y = FakeBlocks.py(k) + 0.5, z = FakeBlocks.pz(k) + 0.5;
                Fx.p(world, Particle.DUST, x, y, z, 1, 0.8, 0.8, 0.8, 0, dark);
                if (i % 6 == 0) Fx.p(world, Particle.SOUL_FIRE_FLAME, x, y, z, 1, 0.5, 0.8, 0.5, 0.02);
                if (i % 9 == 0) Fx.p(world, Particle.CRIMSON_SPORE, x, y, z, 2, 1.2, 1.2, 1.2, 0);
            }
        }
        // 5) glowing eyes (the skull rises with u)
        if (u > 0.2 && tick % 2 == 0) {
            double drop = (1 - u) * GodModel.H0 * scale;
            for (int sx = -1; sx <= 1; sx += 2) {
                double[] e = model.eye(sx);
                Location l = modelPoint(e[0], e[1] - drop, e[2]);
                Fx.p(world, Particle.DUST, l.getX(), l.getY(), l.getZ(), 2, 0.25, 0.25, 0.25, 0, red);
                if (tick % 6 == 0) Fx.p(world, Particle.FLAME, l.getX(), l.getY(), l.getZ(), 1, 0.15, 0.15, 0.15, 0.01);
            }
        }
        // 6) massive pulsing spectral aura: a heartbeat sends shells of crimson energy outward from the chest
        if (u > 0.5) {
            int beatEvery = (int) Math.max(14, 34 - 20 * p);
            if (tick % beatEvery == 0) {
                auraWaves.add(new double[]{3 * scale, 0.5 + 0.5 * p});
                world.playSound(anchor, Sound.ENTITY_WARDEN_HEARTBEAT, SoundCategory.HOSTILE, 7f, (float) (0.5 + 0.3 * p));
            }
            double[] h = model.heart();
            double drop = (1 - u) * GodModel.H0 * scale;
            Location hc = modelPoint(h[0], h[1] - drop, h[2]);
            for (int i = auraWaves.size() - 1; i >= 0; i--) {
                double[] w = auraWaves.get(i);
                w[0] += 1.7 * Math.max(0.6, scale);
                if (w[0] > 42 * Math.max(0.6, scale)) {
                    auraWaves.remove(i);
                    continue;
                }
                int pts = (int) (22 + 26 * w[1]);
                for (int k = 0; k < pts; k++) {
                    Vector dir = new Vector(rnd.nextGaussian(), rnd.nextGaussian() * 0.8, rnd.nextGaussian()).normalize();
                    Fx.p(world, Particle.DUST, hc.getX() + dir.getX() * w[0], hc.getY() + dir.getY() * w[0], hc.getZ() + dir.getZ() * w[0], 1, 0, 0, 0, 0, k % 3 == 0 ? red : dark);
                }
            }
            if (tick % 3 == 0) Fx.p(world, Particle.CRIMSON_SPORE, hc.getX(), hc.getY(), hc.getZ(), 16, 12 * scale, 14 * scale, 12 * scale, 0);
            if (tick % 5 == 0) Fx.p(world, Particle.ASH, hc.getX(), hc.getY() + 8 * scale, hc.getZ(), 20, 14 * scale, 16 * scale, 14 * scale, 0);
        }
        // 7) crimson energy runs shoulder -> elbow -> wrist -> palm
        if (pose.reach > 0.9) {
            double[][] j = model.rightArmJoints(1.0);
            double[] palm = model.palm();
            double[][] path = {j[0], j[1], j[2], palm};
            double[] seg = new double[3];
            double total = 0;
            for (int i = 0; i < 3; i++) {
                seg[i] = Math.sqrt(Math.pow(path[i + 1][0] - path[i][0], 2) + Math.pow(path[i + 1][1] - path[i][1], 2) + Math.pow(path[i + 1][2] - path[i][2], 2));
                total += seg[i];
            }
            int dots = 9;
            for (int d = 0; d < dots; d++) {
                double t = ((tick * (0.025 + 0.03 * p)) + d / (double) dots) % 1.0 * total;
                int s = 0;
                while (s < 2 && t > seg[s]) {
                    t -= seg[s];
                    s++;
                }
                double fr = seg[s] <= 0 ? 0 : t / seg[s];
                Location l = modelPoint(path[s][0] + (path[s + 1][0] - path[s][0]) * fr, path[s][1] + (path[s + 1][1] - path[s][1]) * fr, path[s][2] + (path[s + 1][2] - path[s][2]) * fr);
                Fx.p(world, Particle.DUST, l.getX(), l.getY(), l.getZ(), 2, 0.5, 0.5, 0.5, 0, red);
                Fx.p(world, Particle.FLAME, l.getX(), l.getY(), l.getZ(), 1, 0.3, 0.3, 0.3, 0.01);
            }
        }
        // 8) orb: inflow of energy spiralling in, shells compressing, sparks and the environment reacting
        if (p > 0 && orbRadius > 0.5) {
            double radius = orbRadius;
            int inflow = (int) (6 + 26 * p);
            for (int i = 0; i < inflow; i++) {
                Vector d = new Vector(rnd.nextGaussian(), rnd.nextGaussian(), rnd.nextGaussian()).normalize();
                double dist = radius + 5 + rnd.nextDouble() * 22;
                Vector tang = d.clone().crossProduct(new Vector(0, 1, 0)).multiply(0.35);
                Vector vel = d.clone().multiply(-0.55).add(tang);
                Fx.p(world, i % 3 == 0 ? Particle.CRIMSON_SPORE : Particle.FLAME, orb.getX() + d.getX() * dist, orb.getY() + d.getY() * dist, orb.getZ() + d.getZ() * dist, 0, vel.getX(), vel.getY(), vel.getZ(), 0.6);
            }
            if (tick % 2 == 0) {
                double shell = radius * (2.3 - ((tick % 26) / 26.0) * 1.3);
                for (int axis = 0; axis < 3; axis++)
                    for (int k = 0; k < 14; k++) {
                        double a = k * 2 * Math.PI / 14 + tick * 0.15;
                        double c = Math.cos(a) * shell, s = Math.sin(a) * shell;
                        double x = axis == 0 ? 0 : c, y = axis == 0 ? c : (axis == 1 ? s : 0), z = axis == 2 ? s : (axis == 0 ? s : 0);
                        Fx.p(world, Particle.DUST, orb.getX() + x, orb.getY() + y, orb.getZ() + z, 1, 0, 0, 0, 0, red);
                    }
            }
            if (rnd.nextDouble() < p) {
                Vector dir = new Vector(rnd.nextGaussian(), rnd.nextGaussian(), rnd.nextGaussian()).normalize().multiply(radius);
                Fx.p(world, Particle.ELECTRIC_SPARK, orb.getX() + dir.getX(), orb.getY() + dir.getY(), orb.getZ() + dir.getZ(), 4, 0.3, 0.3, 0.3, 0.1);
            }
            // crimson lightning arcs from the orb into the ground
            if (tick % 9 == 0 && rnd.nextDouble() < 0.3 + 0.7 * p) lightning(radius);
            if (tick % 20 == 0) {
                world.playSound(orb, Sound.BLOCK_BEACON_AMBIENT, SoundCategory.HOSTILE, 6f, (float) (0.5 + p));
                world.playSound(orb, Sound.ENTITY_WARDEN_SONIC_CHARGE, SoundCategory.HOSTILE, (float) (3 + 5 * p), (float) (0.5 + 0.6 * p));
                world.playSound(anchor, Sound.AMBIENT_BASALT_DELTAS_LOOP, SoundCategory.AMBIENT, 5f, 0.5f);
            }
            if (tick % 50 == 0) world.playSound(anchor, Sound.ENTITY_ENDER_DRAGON_GROWL, SoundCategory.HOSTILE, (float) (4 + 4 * p), (float) (0.4 + 0.3 * p));
            // grass, leaves and dust are pulled towards the energy
            if (tick % 4 == 0) {
                for (int i = 0; i < 6; i++) {
                    double a = rnd.nextDouble() * Math.PI * 2, r = 6 + rnd.nextDouble() * reach;
                    double x = ax + 0.5 + Math.cos(a) * r, z = az + 0.5 + Math.sin(a) * r;
                    Vector vel = new Vector(orb.getX() - x, orb.getY() - ay, orb.getZ() - z).normalize().multiply(0.25);
                    Fx.p(world, Particle.BLOCK, x, ay + 0.4, z, 0, vel.getX(), vel.getY() + 0.2, vel.getZ(), 1.0, bd(Material.NETHERRACK));
                }
            }
        }
        if (tick == chargeTicks - 60) world.playSound(orb, Sound.ENTITY_WARDEN_SONIC_CHARGE, SoundCategory.HOSTILE, 10f, 0.6f);
        // 9) shaking and vignette for everyone nearby
        double shakeRadius = plugin.getConfig().getDouble("wrath.shake-radius", 80);
        boolean shake = plugin.getConfig().getBoolean("wrath.shake", true);
        double inten = f < 0.5 ? 0.25 + 0.5 * u : 0.5 + 0.5 * p;
        int shakeEvery = (int) Math.max(2, Math.round(14 * (1 - inten)));
        for (Player pl : near(anchor, shakeRadius)) {
            if (shake && tick > 10 && tick % shakeEvery == 0) pl.sendHurtAnimation((float) (rnd.nextDouble() * 360));
            if (tick % 20 == 0) {
                vignette(pl, 0.1 + 0.8 * inten);
                pl.sendActionBar(Component.text("The Nether God rises... " + secondsLeft() + "s", NamedTextColor.DARK_RED));
            }
        }
    }

    private void lightning(double radius) {
        double a = rnd.nextDouble() * Math.PI * 2, r = (8 + rnd.nextDouble() * 34) * Math.max(0.6, scale);
        double gx = ax + 0.5 + Math.cos(a) * r, gz = az + 0.5 + Math.sin(a) * r;
        int gy = world.getHighestBlockYAt((int) Math.floor(gx), (int) Math.floor(gz), HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1;
        Vector from = orb.toVector(), to = new Vector(gx, gy, gz);
        int segs = 18;
        Vector prev = from.clone();
        Particle.DustOptions bolt = new Particle.DustOptions(Color.fromRGB(255, 25, 35), 2.4f);
        for (int i = 1; i <= segs; i++) {
            double t = i / (double) segs;
            Vector p = from.clone().add(to.clone().subtract(from).multiply(t));
            if (i < segs) p.add(new Vector(rnd.nextGaussian(), rnd.nextGaussian(), rnd.nextGaussian()).multiply(2.2 * (1 - t) + 0.6));
            for (int k = 0; k < 4; k++) {
                Vector q = prev.clone().add(p.clone().subtract(prev).multiply(k / 4.0));
                Fx.p(world, Particle.DUST, q.getX(), q.getY(), q.getZ(), 1, 0.05, 0.05, 0.05, 0, bolt);
            }
            prev = p;
        }
        Fx.p(world, Particle.FLAME, gx, gy, gz, 25, 1.2, 0.4, 1.2, 0.15);
        Fx.p(world, Particle.BLOCK, gx, gy, gz, 20, 1.0, 0.3, 1.0, 0.3, bd(Material.COBBLED_DEEPSLATE));
        world.playSound(new Location(world, gx, gy, gz), Sound.ENTITY_LIGHTNING_BOLT_THUNDER, SoundCategory.HOSTILE, 5f, 0.6f);
    }

    private void vignette(Player p, double intensity) {
        WorldBorder b = Bukkit.createWorldBorder();
        Location l = p.getLocation();
        b.setCenter(l.getX(), l.getZ());
        b.setSize(2000);
        b.setWarningDistance((int) Math.min(25_000_000, 1000 / Math.max(0.02, 1.0 - intensity * 0.95)));
        b.setSize(1999.9, 100000);
        p.setWorldBorder(b);
        vignetted.add(p.getUniqueId());
    }

    private void clearVignette() {
        for (UUID id : vignetted) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.setWorldBorder(null);
        }
        vignetted.clear();
    }

    // ------------------------------------------------------------------ the beam

    private void fire() {
        Location eye = lastEye;
        Vector dir = eye.getDirection();
        double range = plugin.getConfig().getDouble("wrath.beam-range", 160);
        RayTraceResult rr = world.rayTraceBlocks(eye, dir, range, FluidCollisionMode.NEVER, true);
        if (rr != null) {
            impact = rr.getHitPosition().toLocation(world);
        } else {
            Location far = eye.clone().add(dir.clone().multiply(range));
            RayTraceResult down = world.rayTraceBlocks(far, new Vector(0, -1, 0), 256, FluidCollisionMode.NEVER, true);
            impact = down != null ? down.getHitPosition().toLocation(world) : far.clone();
        }
        Vector to = impact.toVector().subtract(orb.toVector());
        if (to.length() < 10) {
            impact = orb.clone().add(forward.clone().multiply(14)).subtract(0, 10, 0);
            to = impact.toVector().subtract(orb.toVector());
        }
        orbLocked = true;
        beamLen = to.length();
        beamDir = to.clone().normalize();
        double th = plugin.getConfig().getDouble("wrath.beam-thickness", 7.0) / 2.0;
        prepareBeam(th * 1.12);
        blocks.setViewers(viewers());
        world.playSound(orb, Sound.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.HOSTILE, 10f, 0.5f);
        world.playSound(orb, Sound.ENTITY_ENDER_DRAGON_GROWL, SoundCategory.HOSTILE, 10f, 0.4f);
        world.playSound(orb, Sound.ITEM_TRIDENT_THUNDER, SoundCategory.HOSTILE, 10f, 0.5f);
        for (Player pl : near(anchor, 120)) vignette(pl, 0.95);
    }

    private void afterFire(int rel) {
        double th = plugin.getConfig().getDouble("wrath.beam-thickness", 7.0) / 2.0;
        Particle.DustOptions dust = new Particle.DustOptions(Color.fromRGB(255, 10, 25), 3f);
        Particle.DustOptions dustDark = new Particle.DustOptions(Color.fromRGB(60, 0, 8), 3.4f);
        pose.time = tick;
        // orb collapses into the beam
        if (rel <= 8) updateOrb(Math.max(0, orbRadius * (1 - rel / 8.0)));
        // beam shoots out of the palm, then breathes, then fades
        double pulse = 0;
        if (rel <= 10) {
            pulse = Math.min(1, 0.45 + rel / 6.0);
            if (rel % 2 == 0 || rel < 4) {
                updateBeam(rel / 10.0, pulse);
                push();
            }
        } else if (rel < 100) {
            pulse = 0.92 + 0.08 * Math.sin(rel * 0.7);
            if (rel % 2 == 0) {
                updateBeam(1.0, pulse);
                push();
            }
        } else if (rel < 114) {
            pulse = Math.max(0, 1 - (rel - 100) / 12.0);
            updateBeam(1.0, pulse);
            push();
        } else if (!beamCells.isEmpty()) {
            beamCells = new HashMap<>();
            push();
        }
        if (rel < 108) {
            double len = beamLen * Math.min(1, rel / 10.0);
            // atmospheric distortion: shock rings sliding along the beam, rippling embers and warped air
            for (double d = 0; d < len; d += 6) {
                Location l = orb.clone().add(beamDir.clone().multiply(d));
                Fx.p(world, Particle.DUST, l.getX(), l.getY(), l.getZ(), 1, th * 0.9, th * 0.9, th * 0.9, 0, rel % 2 == 0 ? dust : dustDark);
            }
            Vector up = Math.abs(beamDir.getY()) > 0.95 ? new Vector(1, 0, 0) : new Vector(0, 1, 0);
            Vector u = beamDir.clone().crossProduct(up).normalize();
            Vector v = beamDir.clone().crossProduct(u).normalize();
            for (int ring = 0; ring < 3; ring++) {
                double d = ((rel * 5.5 + ring * len / 3.0) % Math.max(10, len));
                if (d > len) continue;
                double rad = th * (1.5 + 0.9 * ((rel * 0.2 + ring) % 1.0));
                for (int k = 0; k < 18; k++) {
                    double a = k * 2 * Math.PI / 18 + rel * 0.2;
                    Location c = orb.clone().add(beamDir.clone().multiply(d)).add(u.clone().multiply(Math.cos(a) * rad)).add(v.clone().multiply(Math.sin(a) * rad));
                    Fx.p(world, Particle.DUST, c.getX(), c.getY(), c.getZ(), 1, 0, 0, 0, 0, dust);
                }
            }
            if (rel % 2 == 0) {
                for (int k = 0; k < 8; k++) {
                    double d = rnd.nextDouble() * len;
                    Location l = orb.clone().add(beamDir.clone().multiply(d));
                    Fx.p(world, Particle.REVERSE_PORTAL, l.getX(), l.getY(), l.getZ(), 2, th * 1.4, th * 1.4, th * 1.4, 0.1);
                    Fx.p(world, Particle.WHITE_ASH, l.getX(), l.getY(), l.getZ(), 4, th * 1.6, th * 1.6, th * 1.6, 0.02);
                }
            }
            Fx.p(world, Particle.FLAME, impact.getX(), impact.getY(), impact.getZ(), 20, 3, 0.5, 3, 0.1);
            Fx.p(world, Particle.FLAME, orb.getX(), orb.getY(), orb.getZ(), 14, th * 0.8, th * 0.8, th * 0.8, 0.15);
        }
        if (rel == 8) impactBlast();
        if (rel >= 9 && rel < 70) {
            double radius = (rel - 8) * 1.2;
            Particle.DustOptions ring = new Particle.DustOptions(Color.fromRGB(180, 0, 15), 2.5f);
            for (int i = 0; i < 90; i++) {
                double a = i * 2 * Math.PI / 90;
                Fx.p(world, Particle.DUST, impact.getX() + Math.cos(a) * radius, impact.getY() + 0.6, impact.getZ() + Math.sin(a) * radius, 1, 0, 0, 0, 0, ring);
            }
            if (rel % 4 == 0) world.spawnParticle(Particle.EXPLOSION_EMITTER, impact.clone().add(rnd.nextGaussian() * 6, 1, rnd.nextGaussian() * 6), 1);
            Fx.p(world, Particle.LAVA, impact.getX(), impact.getY(), impact.getZ(), 6, 5, 1, 5, 0);
        }
        // blast bubble: blinding flash that swells, then collapses
        if (rel >= 8 && rel <= 44 && rel % 2 == 0) {
            double t = (rel - 8) / 36.0;
            updateBlast(t < 0.5 ? 17 * smooth(t / 0.5) : 17 * (1 - smooth((t - 0.5) / 0.5)));
            push();
        }
        if (rel == 46) {
            blastCells = new HashMap<>();
            push();
        }
        if (rel == 130) clearVignette();
        // after the beam the god stays, hand still outstretched, claw slowly closing, and watches the land change
        int hardCap = 100 + 60 * 20;
        if (rel >= 100 && sinkRel < 0) {
            boolean ready = apoc == null || apoc.mountainsDone();
            if (ready || rel >= hardCap) sinkRel = rel;
        }
        if (rel >= 100 && sinkRel < 0) {
            pose.spread = 1 - 0.65 * smooth((rel - 112) / 40.0);
            pose.u = 1;
            if (rel % 4 == 0) {
                updateGod();
                push();
            }
            if (rel % 3 == 0) godAmbient();
        }
        if (sinkRel >= 0) {
            int s = rel - sinkRel;
            if (s % 2 == 0 && s <= 62) {
                if (s == 0) world.playSound(anchor, Sound.ENTITY_WARDEN_DIG, SoundCategory.HOSTILE, 8f, 0.5f);
                pose.u = 1 - smooth(s / 56.0);
                pose.ghost = pose.u;
                pose.frags = pose.u;
                updateGod();
                if (pose.u < 0.02) godCells = new HashMap<>();
                if (s % 6 == 0) Fx.p(world, Particle.BLOCK, anchor.getX(), anchor.getY() + 0.4, anchor.getZ(), 40, 6, 0.3, 6, 0.1, bd(Material.NETHERRACK));
                push();
            }
            if (s == 64) {
                craterCells = new HashMap<>();
                debrisCells = new HashMap<>();
                push();
            }
            if (s >= 72) end();
        }
    }

    /** Idle menace while the god waits: aura shells, eye glow, smoke from the shroud. */
    private void godAmbient() {
        Particle.DustOptions red = new Particle.DustOptions(Color.fromRGB(255, 20, 25), 2.2f);
        Particle.DustOptions dark = new Particle.DustOptions(Color.fromRGB(70, 0, 10), 2.6f);
        double[] h = model.heart();
        Location hc = modelPoint(h[0], h[1], h[2]);
        for (int k = 0; k < 24; k++) {
            Vector dir = new Vector(rnd.nextGaussian(), rnd.nextGaussian() * 0.8, rnd.nextGaussian()).normalize();
            double rad = (20 + 6 * Math.sin(tick * 0.1)) * Math.max(0.6, scale);
            Fx.p(world, Particle.DUST, hc.getX() + dir.getX() * rad, hc.getY() + dir.getY() * rad, hc.getZ() + dir.getZ() * rad, 1, 0, 0, 0, 0, k % 3 == 0 ? red : dark);
        }
        for (int sx = -1; sx <= 1; sx += 2) {
            double[] e = model.eye(sx);
            Location l = modelPoint(e[0], e[1], e[2]);
            Fx.p(world, Particle.DUST, l.getX(), l.getY(), l.getZ(), 2, 0.25, 0.25, 0.25, 0, red);
        }
        if (tick % 40 < 3) world.playSound(anchor, Sound.ENTITY_WARDEN_HEARTBEAT, SoundCategory.HOSTILE, 6f, 0.5f);
    }

    private void impactBlast() {
        world.spawnParticle(Particle.EXPLOSION_EMITTER, impact, 12, 5, 1, 5, 0);
        Fx.p(world, Particle.LARGE_SMOKE, impact.getX(), impact.getY(), impact.getZ(), 150, 8, 3, 8, 0.1);
        Fx.p(world, Particle.FLAME, impact.getX(), impact.getY(), impact.getZ(), 300, 10, 3, 10, 0.2);
        Fx.p(world, Particle.SOUL_FIRE_FLAME, impact.getX(), impact.getY(), impact.getZ(), 120, 8, 2, 8, 0.15);
        Fx.p(world, Particle.END_ROD, impact.getX(), impact.getY() + 2, impact.getZ(), 60, 4, 4, 4, 0.6);
        world.playSound(impact, Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.HOSTILE, 10f, 0.5f);
        world.playSound(impact, Sound.ENTITY_WITHER_BREAK_BLOCK, SoundCategory.HOSTILE, 10f, 0.5f);
        world.playSound(impact, Sound.ENTITY_ENDER_DRAGON_DEATH, SoundCategory.HOSTILE, 6f, 0.5f);
        applyEffects();
        if (plugin.getConfig().getBoolean("corruption.enabled", true)) {
            apoc = new Apocalypse(plugin, world, impact.getBlockX(), impact.getBlockZ(), casterId);
            apoc.start();
        }
    }

    private boolean nearBeam(Location l) {
        double hit = plugin.getConfig().getDouble("wrath.beam-hit-radius", 6.0);
        Vector a = orb.toVector();
        Vector ab = impact.toVector().subtract(a);
        double len2 = ab.lengthSquared();
        double t = len2 == 0 ? 0 : Math.max(0, Math.min(1, l.toVector().subtract(a).dot(ab) / len2));
        return a.clone().add(ab.multiply(t)).distanceSquared(l.toVector()) <= hit * hit;
    }

    private void applyEffects() {
        double radius = plugin.getConfig().getDouble("wrath.effect-radius", 50);
        double damage = plugin.getConfig().getDouble("wrath.damage", 20.0);
        int fire = plugin.getConfig().getInt("wrath.fire-seconds", 6);
        double pct = plugin.getConfig().getDouble("wrath.armor-durability-percent", 40);
        boolean allowBreak = plugin.getConfig().getBoolean("wrath.allow-armor-break", false);
        ConfigurationSection eff = plugin.getConfig().getConfigurationSection("wrath.effects");
        Player online = Bukkit.getPlayer(casterId);
        for (Player v : world.getPlayers()) {
            if (v.getUniqueId().equals(casterId) || struck.contains(v.getUniqueId())) continue;
            if (v.isDead() || v.getGameMode() == org.bukkit.GameMode.SPECTATOR) continue;
            double dx = v.getLocation().getX() - impact.getX();
            double dz = v.getLocation().getZ() - impact.getZ();
            if (dx * dx + dz * dz > radius * radius && !nearBeam(v.getLocation())) continue;
            struck.add(v.getUniqueId());
            double before = v.getHealth() + v.getAbsorptionAmount();
            if (online != null) v.damage(damage, online);
            else v.damage(damage);
            double after = v.getHealth() + v.getAbsorptionAmount();
            if (!v.isDead() && after >= before) continue;
            if (v.isDead()) continue;
            if (eff != null) {
                for (String name : eff.getKeys(false)) {
                    PotionEffectType type = Registry.EFFECT.get(NamespacedKey.minecraft(name.toLowerCase()));
                    if (type == null) continue;
                    v.addPotionEffect(new PotionEffect(type, eff.getInt(name + ".seconds", 5) * 20, eff.getInt(name + ".amplifier", 0)));
                }
            }
            if (fire > 0) v.setFireTicks(fire * 20);
            damageArmor(v, pct, allowBreak);
        }
    }

    private void damageArmor(Player v, double pct, boolean allowBreak) {
        PlayerInventory inv = v.getInventory();
        ItemStack[] armor = inv.getArmorContents();
        for (int i = 0; i < armor.length; i++) {
            ItemStack it = armor[i];
            if (it == null || it.getType().getMaxDurability() <= 0) continue;
            ItemMeta meta = it.getItemMeta();
            if (!(meta instanceof Damageable d) || meta.isUnbreakable()) continue;
            int max = it.getType().getMaxDurability();
            int nd = d.getDamage() + (int) (max * pct / 100.0);
            if (nd >= max) {
                if (allowBreak) {
                    armor[i] = null;
                    v.playSound(v.getLocation(), Sound.ENTITY_ITEM_BREAK, 1f, 1f);
                    continue;
                }
                nd = max - 1;
            }
            d.setDamage(nd);
            it.setItemMeta(meta);
        }
        inv.setArmorContents(armor);
    }

    private void end() {
        if (ended) return;
        ended = true;
        if (task != null) task.cancel();
        cleanup();
        shard.finished(casterId);
    }

    void abort() {
        if (ended) return;
        ended = true;
        if (task != null) task.cancel();
        cleanup();
        if (apoc != null) apoc.abort();
        shard.finished(casterId);
    }

    private void cleanup() {
        if (blocks != null) blocks.clear();
        clearVignette();
    }
}
