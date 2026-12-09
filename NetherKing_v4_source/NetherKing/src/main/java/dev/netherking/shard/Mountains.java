package dev.netherking.shard;

import dev.netherking.NetherKingPlugin;
import dev.netherking.fx.Fx;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Crimson mountain range that erupts from the corrupted ground around the 100 x 100 area.
 *
 * The range is generated off-thread by {@link MountainPlan}, then built with real blocks on a per-tick time
 * budget while every column grows towards its final height on a rolling, staggered schedule. Entities caught
 * in the footprint are carried upwards with the rock instead of being buried.
 */
final class Mountains {

    private static final Material[] MATS = new Material[11];

    static {
        MATS[MountainPlan.BLACKSTONE] = Material.BLACKSTONE;
        MATS[MountainPlan.BASALT] = Material.BASALT;
        MATS[MountainPlan.SMOOTH_BASALT] = Material.SMOOTH_BASALT;
        MATS[MountainPlan.NETHERRACK] = Material.NETHERRACK;
        MATS[MountainPlan.NYLIUM] = Material.CRIMSON_NYLIUM;
        MATS[MountainPlan.MAGMA] = Material.MAGMA_BLOCK;
        MATS[MountainPlan.SHROOMLIGHT] = Material.SHROOMLIGHT;
        MATS[MountainPlan.CRYING] = Material.CRYING_OBSIDIAN;
        MATS[MountainPlan.WART] = Material.NETHER_WART_BLOCK;
        MATS[MountainPlan.DEEPSLATE] = Material.DEEPSLATE;
        MATS[MountainPlan.RED_BRICKS] = Material.RED_NETHER_BRICKS;
    }

    private final NetherKingPlugin plugin;
    private final World world;
    private final int cx, cz, coreRadius;
    private final Random rnd = new Random();
    private final Set<Material> shielded = EnumSet.noneOf(Material.class);
    private final boolean respect;
    private final int riseTicks;
    private final long budgetNanos;
    private final double shakeRadius;
    private final int smokeTicksMax;

    private MountainPlan plan;
    private int n;
    private int[] px, pz, floorY, target, cur, orderIdx;
    private double[] delay;
    private int cursor;
    private int tick;
    private int lastTickCount;
    private boolean placedAll;
    private boolean doneReported;
    private boolean aborted;
    private boolean hasBlocks;
    private int smokeTick;
    private int[] peakTop;
    private double[] peakDelay;
    private boolean[] peakStarted;
    private double startAngle;
    private Runnable done;
    private BukkitTask task;
    private BukkitTask smoke;

    Mountains(NetherKingPlugin plugin, World world, int cx, int cz, int coreRadius) {
        this.plugin = plugin;
        this.world = world;
        this.cx = cx;
        this.cz = cz;
        this.coreRadius = coreRadius;
        this.riseTicks = Math.max(60, (int) Math.round(plugin.getConfig().getDouble("mountains.rise-seconds", 14.0) * 20));
        this.budgetNanos = (long) (plugin.getConfig().getDouble("mountains.budget-ms-per-tick", 14.0) * 1_000_000L);
        this.shakeRadius = plugin.getConfig().getDouble("wrath.shake-radius", 80) + 40;
        this.smokeTicksMax = (int) (plugin.getConfig().getDouble("mountains.smoke-seconds", 70) * 20);
        this.respect = plugin.getConfig().getBoolean("corruption.respect-protection", true);
        for (String s : plugin.getConfig().getStringList("corruption.protected-materials")) {
            Material m = Material.matchMaterial(s);
            if (m != null) shielded.add(m);
        }
    }

    void start(Runnable done) {
        this.done = done;
        int count = plugin.getConfig().getInt("mountains.count", 11);
        double ring = plugin.getConfig().getDouble("mountains.ring-factor", 0.92);
        int hMin = plugin.getConfig().getInt("mountains.height-min", 30);
        int hMax = plugin.getConfig().getInt("mountains.height-max", 62);
        int bMin = plugin.getConfig().getInt("mountains.base-radius-min", 11);
        int bMax = plugin.getConfig().getInt("mountains.base-radius-max", 19);
        long seed = rnd.nextLong();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                MountainPlan p = new MountainPlan(seed, cx, cz, coreRadius, count, ring, hMin, hMax, bMin, bMax);
                Bukkit.getScheduler().runTask(plugin, () -> prepare(p));
            } catch (Throwable t) {
                plugin.getLogger().log(Level.SEVERE, "Mountain planning failed", t);
                Bukkit.getScheduler().runTask(plugin, this::finish);
            }
        });
    }

    /** Samples the real terrain (main thread), applies protection vetoes and builds the column tables. */
    private void prepare(MountainPlan p) {
        if (aborted) return;
        try {
            this.plan = p;
            int maxY = world.getMaxHeight() - 3;
            // coarse terrain so that summits follow the broad land, not every tree stump
            int step = 8;
            int gn = p.size / step + 2;
            int[][] coarse = new int[gn][gn];
            for (int gz = 0; gz < gn; gz++)
                for (int gx = 0; gx < gn; gx++) {
                    int x = p.minX + gx * step, z = p.minZ + gz * step;
                    coarse[gz][gx] = world.isChunkLoaded(x >> 4, z >> 4) ? terrain(x, z) : world.getSeaLevel();
                }
            List<int[]> cols = new ArrayList<>();
            List<Block> candidates = new ArrayList<>();
            for (int zi = 0; zi < p.size; zi++)
                for (int xi = 0; xi < p.size; xi++) {
                    int h = p.height[zi * p.size + xi];
                    if (h <= 0) continue;
                    int x = p.minX + xi, z = p.minZ + zi;
                    if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
                    int fl = terrain(x, z);
                    double gxf = xi / (double) step, gzf = zi / (double) step;
                    int gx0 = (int) gxf, gz0 = (int) gzf;
                    double fx = gxf - gx0, fz = gzf - gz0;
                    double ref = coarse[gz0][gx0] * (1 - fx) * (1 - fz) + coarse[gz0][gx0 + 1] * fx * (1 - fz)
                            + coarse[gz0 + 1][gx0] * (1 - fx) * fz + coarse[gz0 + 1][gx0 + 1] * fx * fz;
                    int top = Math.min(maxY, (int) Math.round(ref) + h);
                    if (top <= fl + 1) continue;
                    cols.add(new int[]{x, z, fl, top});
                    candidates.add(world.getBlockAt(x, fl, z));
                }
            Set<Long> allowed = null;
            if (respect && !candidates.isEmpty()) {
                try (Guard g = new Guard(world, new Location(world, cx + 0.5, terrain(cx, cz) + 1, cz + 0.5))) {
                    allowed = g.allowed(candidates, new Location(world, cx, terrain(cx, cz), cz));
                }
            }
            List<int[]> keep = new ArrayList<>();
            for (int[] c : cols) if (allowed == null || allowed.contains(Guard.key(c[0], c[1]))) keep.add(c);
            n = keep.size();
            px = new int[n];
            pz = new int[n];
            floorY = new int[n];
            target = new int[n];
            cur = new int[n];
            delay = new double[n];
            startAngle = plan.peaks.isEmpty() ? 0 : Math.atan2(plan.peaks.get(0).z() - cz, plan.peaks.get(0).x() - cx);
            for (int i = 0; i < n; i++) {
                int[] c = keep.get(i);
                px[i] = c[0];
                pz[i] = c[1];
                floorY[i] = c[2];
                target[i] = c[3];
                cur[i] = c[2];
                delay[i] = delayFor(c[0], c[1]);
            }
            // peaks: smoke sources and sound cues
            int pc = plan.peaks.size();
            peakTop = new int[pc];
            peakDelay = new double[pc];
            peakStarted = new boolean[pc];
            for (int i = 0; i < pc; i++) peakDelay[i] = delayFor(plan.peaks.get(i).x(), plan.peaks.get(i).z());
            hasBlocks = n > 0;
            plugin.getLogger().info("Crimson mountains: " + n + " columns, " + plan.peaks.size() + " summits.");
            for (Player pl : world.getPlayers()) {
                if (pl.getLocation().distanceSquared(new Location(world, cx, pl.getLocation().getY(), cz)) < (coreRadius + 140.0) * (coreRadius + 140.0)) {
                    pl.sendActionBar(net.kyori.adventure.text.Component.text("The earth buckles... the mountains rise.", net.kyori.adventure.text.format.NamedTextColor.DARK_RED));
                }
            }
            world.playSound(new Location(world, cx + 0.5, terrain(cx, cz) + 1, cz + 0.5), Sound.ENTITY_ENDER_DRAGON_GROWL, SoundCategory.HOSTILE, 10f, 0.4f);
            task = Bukkit.getScheduler().runTaskTimer(plugin, this::run, 1L, 1L);
            smoke = Bukkit.getScheduler().runTaskTimer(plugin, this::smokeTick, 2L, 2L);
        } catch (Throwable t) {
            plugin.getLogger().log(Level.SEVERE, "Mountain preparation failed", t);
            finish();
        }
    }

    /** Rolling start: the range wakes up beginning at the first summit and sweeps around the ring. */
    private double delayFor(int x, int z) {
        double a = Math.atan2(z - cz, x - cx) - startAngle;
        a = ((a % (2 * Math.PI)) + 2 * Math.PI) % (2 * Math.PI);
        double jitter = MountainPlan.hash(x / 6, 3, z / 6) * 0.06;
        return Math.min(0.4, (a / (2 * Math.PI)) * 0.34 + jitter);
    }

    private int terrain(int x, int z) {
        int y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        if (world.getBlockAt(x, y, z).isLiquid()) y = world.getHighestBlockYAt(x, z, HeightMap.OCEAN_FLOOR);
        return y;
    }

    private static double smooth(double t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }

    private int nowTop(int i) {
        double f = smooth((tick - delay[i] * riseTicks) / (riseTicks * (1 - 0.4)));
        return floorY[i] + (int) Math.floor((target[i] - floorY[i]) * f + 0.0001);
    }

    private void run() {
        try {
            if (aborted) return;
            tick++;
            long t0 = System.nanoTime();
            int placed = 0;
            int checked = 0;
            boolean pending = false;
            int i = cursor;
            while (checked < n) {
                if (i >= n) i = 0;
                int want = tick > riseTicks * 1.0 + 4 ? target[i] : nowTop(i);
                if (want > cur[i]) {
                    placed += fill(i, want);
                    if (System.nanoTime() - t0 > budgetNanos) {
                        cursor = i;
                        pending = true;
                        break;
                    }
                }
                i++;
                checked++;
            }
            if (!pending) {
                cursor = 0;
                boolean all = true;
                for (int k = 0; k < n; k++) if (cur[k] < target[k]) { all = false; break; }
                if (all && tick > riseTicks) placedAll = true;
            }
            lastTickCount = placed;
            if (tick % 2 == 0) lift();
            effects();
            if ((placedAll || tick > riseTicks + 1200) && !doneReported) {
                doneReported = true;
                if (!placedAll) plugin.getLogger().warning("Mountain rise took too long; finishing early.");
                if (done != null) Bukkit.getScheduler().runTaskLater(plugin, done, 20L);
                if (task != null) task.cancel();
                task = null;
            }
        } catch (Throwable t) {
            plugin.getLogger().log(Level.SEVERE, "Mountains failed", t);
            finish();
        }
    }

    private int fill(int i, int want) {
        int x = px[i], z = pz[i], floor = floorY[i] + 1, top = target[i];
        int placed = 0;
        for (int y = cur[i] + 1; y <= want; y++) {
            Block b = world.getBlockAt(x, y, z);
            Material old = b.getType();
            if (shielded.contains(old)) continue;
            int code = plan.material(x, y, z, top, floor);
            // the very top skin of a finished column is the visible surface; give it the detailed look
            b.setType(MATS[code], false);
            placed++;
        }
        if (cur[i] == floorY[i]) {
            // clear leaves, snow and plants that would poke out of the rock
            for (int y = top + 1; y <= Math.min(top + 6, world.getMaxHeight() - 1); y++) {
                Block b = world.getBlockAt(x, y, z);
                Material m = b.getType();
                if (m.isAir()) break;
                if (Tag.LEAVES.isTagged(m) || Tag.LOGS.isTagged(m) || Tag.REPLACEABLE.isTagged(m) || Tag.FLOWERS.isTagged(m)) b.setType(Material.AIR, false);
                else break;
            }
        }
        cur[i] = want;
        return placed;
    }

    /** Carries entities upwards with the growing rock instead of burying them. */
    private void lift() {
        if (n == 0) return;
        double ext = plan.size / 2.0;
        Location centre = new Location(world, cx + 0.5, world.getMaxHeight() / 2.0, cz + 0.5);
        Collection<Entity> ents = world.getNearbyEntities(centre, ext, world.getMaxHeight() / 2.0, ext, e -> e instanceof LivingEntity);
        for (Entity e : ents) {
            Location l = e.getLocation();
            int bx = l.getBlockX(), bz = l.getBlockZ();
            int ix = bx - plan.minX, iz = bz - plan.minZ;
            if (ix < 1 || iz < 1 || ix >= plan.size - 1 || iz >= plan.size - 1) continue;
            int best = Integer.MIN_VALUE;
            for (int dx = -1; dx <= 1; dx++)
                for (int dz = -1; dz <= 1; dz++) {
                    int idx = indexOf(bx + dx, bz + dz);
                    if (idx >= 0 && cur[idx] > floorY[idx]) best = Math.max(best, cur[idx]);
                }
            if (best == Integer.MIN_VALUE) continue;
            if (l.getY() < best + 1.0 && l.getY() > best - 40) {
                Location to = l.clone();
                to.setY(best + 1.05);
                e.setFallDistance(0f);
                e.teleport(to);
            }
        }
    }

    private int[] lookup;

    private int indexOf(int x, int z) {
        if (lookup == null) {
            lookup = new int[plan.size * plan.size];
            java.util.Arrays.fill(lookup, -1);
            for (int i = 0; i < n; i++) lookup[(pz[i] - plan.minZ) * plan.size + (px[i] - plan.minX)] = i;
        }
        int xi = x - plan.minX, zi = z - plan.minZ;
        if (xi < 0 || zi < 0 || xi >= plan.size || zi >= plan.size) return -1;
        return lookup[zi * plan.size + xi];
    }

    private void effects() {
        if (!hasBlocks) return;
        Material[] debris = {Material.BLACKSTONE, Material.NETHERRACK, Material.BASALT, Material.MAGMA_BLOCK};
        // dust and falling rock where columns are growing right now
        int samples = Math.min(26, 4 + lastTickCount / 18);
        for (int s = 0; s < samples && n > 0; s++) {
            int i = rnd.nextInt(n);
            if (cur[i] <= floorY[i] || cur[i] >= target[i]) continue;
            Fx.p(world, Particle.BLOCK, px[i] + 0.5, cur[i] + 1.2, pz[i] + 0.5, 4, 0.6, 0.5, 0.6, 0.12, debris[rnd.nextInt(4)].createBlockData());
            if (s % 4 == 0) Fx.p(world, Particle.LARGE_SMOKE, px[i] + 0.5, cur[i] + 1.5, pz[i] + 0.5, 1, 0.6, 0.8, 0.6, 0.03);
            if (s % 7 == 0) Fx.p(world, Particle.LAVA, px[i] + 0.5, cur[i] + 1.5, pz[i] + 0.5, 1, 0.5, 0.5, 0.5, 0);
        }
        // each summit announces itself when its turn comes
        for (int k = 0; k < peakDelay.length; k++) {
            MountainPlan.Peak pk = plan.peaks.get(k);
            if (!peakStarted[k] && tick >= peakDelay[k] * riseTicks) {
                peakStarted[k] = true;
                Location l = new Location(world, pk.x() + 0.5, terrain(pk.x(), pk.z()) + 2, pk.z() + 0.5);
                world.playSound(l, Sound.ENTITY_WARDEN_EMERGE, SoundCategory.HOSTILE, 8f, 0.5f);
                world.playSound(l, Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.HOSTILE, 6f, 0.5f);
                world.playSound(l, Sound.ENTITY_WITHER_BREAK_BLOCK, SoundCategory.HOSTILE, 6f, 0.5f);
                Fx.p(world, Particle.EXPLOSION_EMITTER, l.getX(), l.getY(), l.getZ(), 1, 0, 0, 0, 0);
            }
        }
        if (tick % 6 == 0 && !plan.peaks.isEmpty()) {
            MountainPlan.Peak pk = plan.peaks.get(rnd.nextInt(plan.peaks.size()));
            Location l = new Location(world, pk.x() + 0.5, terrain(pk.x(), pk.z()) + 2, pk.z() + 0.5);
            world.playSound(l, rnd.nextBoolean() ? Sound.BLOCK_DEEPSLATE_BREAK : Sound.ENTITY_WARDEN_DIG, SoundCategory.HOSTILE, 7f, 0.4f + rnd.nextFloat() * 0.3f);
        }
        // the whole region shudders, harder while many columns are moving
        double inten = Math.min(1.0, 0.35 + lastTickCount / 600.0);
        int every = (int) Math.max(2, Math.round(9 * (1 - inten)));
        if (tick % every == 0) {
            Location c = new Location(world, cx, 0, cz);
            for (Player pl : world.getPlayers()) {
                double dx = pl.getLocation().getX() - cx, dz = pl.getLocation().getZ() - cz;
                if (dx * dx + dz * dz <= (coreRadius + shakeRadius) * (coreRadius + shakeRadius)) pl.sendHurtAnimation((float) (rnd.nextDouble() * 360));
            }
        }
    }

    /** Dark smoke columns rise from every summit for as long as the sequence lasts. */
    private void smokeTick() {
        if (aborted || plan == null || peakTop == null) return;
        smokeTick += 2;
        if (smokeTick > smokeTicksMax) {
            stopSmoke();
            return;
        }
        Particle.DustOptions ember = new Particle.DustOptions(Color.fromRGB(200, 20, 20), 2.2f);
        for (int k = 0; k < plan.peaks.size(); k++) {
            MountainPlan.Peak pk = plan.peaks.get(k);
            int idx = indexOf(pk.x(), pk.z());
            int y = idx >= 0 ? cur[idx] : terrain(pk.x(), pk.z());
            if (y <= 0) continue;
            double grown = idx >= 0 && target[idx] > floorY[idx] ? (cur[idx] - floorY[idx]) / (double) (target[idx] - floorY[idx]) : 1;
            if (grown < 0.25) continue;
            double x = pk.x() + 0.5, z = pk.z() + 0.5;
            Fx.p(world, Particle.CAMPFIRE_SIGNAL_SMOKE, x, y + 1.5, z, 0, 0, 1, 0, 0.12 + rnd.nextDouble() * 0.08);
            Fx.p(world, Particle.LARGE_SMOKE, x, y + 2, z, 3, 1.4, 1.0, 1.4, 0.03);
            if (rnd.nextInt(3) == 0) Fx.p(world, Particle.LAVA, x, y + 1.5, z, 1, 1.0, 0.5, 1.0, 0);
            if (rnd.nextInt(4) == 0) Fx.p(world, Particle.DUST, x, y + 3, z, 3, 1.2, 1.5, 1.2, 0, ember);
            if (rnd.nextInt(4) == 0) Fx.p(world, Particle.ASH, x, y + 6, z, 12, 5, 5, 5, 0);
        }
    }

    private void stopSmoke() {
        if (smoke != null) smoke.cancel();
        smoke = null;
    }

    private void finish() {
        if (doneReported) return;
        doneReported = true;
        if (done != null) done.run();
    }

    /** Stops everything. Blocks already placed stay; unplaced columns are simply not built. */
    void abort() {
        aborted = true;
        if (task != null) task.cancel();
        task = null;
        stopSmoke();
    }

    /** Called when the whole sequence ends: lets the smoke thin out. */
    void release() {
        stopSmoke();
    }
}
