package dev.netherking.shard;

import dev.netherking.NetherKingPlugin;
import dev.netherking.fx.ExplosionMath;
import dev.netherking.fx.FakeBlocks;
import dev.netherking.fx.Fx;
import dev.netherking.fx.MeteorModel;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Light;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.logging.Level;

/**
 * The meteor shower. Meteors are irregular voxel rocks drawn with client-side fake blocks (so Java and Bedrock
 * players see the same 3D rocks) trailed by flame, smoke and ember particles. Each impact is one explosion
 * whose damage follows vanilla explosion maths with the power of a TNT minecart set off by a fully drawn,
 * flaming arrow (4.0 .. 8.5). The caster never takes damage from their own meteors.
 */
final class Meteors {

    private static final class Meteor {
        MeteorModel model;
        double x, y, z;
        double speed;
        Vector dir;
        int tx, ty, tz;
        int age;
        boolean landed;
    }

    private static final class Shock {
        double x, y, z, radius, maxRadius;
        int age;
    }

    private final NetherKingPlugin plugin;
    private final World world;
    private final int cx, cz;
    private final double radius;
    private final UUID caster;
    private final Random rnd = new Random();
    private final List<Meteor> flying = new ArrayList<>();
    private final List<Shock> shocks = new ArrayList<>();
    private final ArrayDeque<int[]> recent = new ArrayDeque<>();
    private final Map<Long, BlockData> decals = new HashMap<>();
    private final Map<Long, int[]> flash = new HashMap<>();   // key -> {expiryTick, material ordinal}
    private final Map<Material, BlockData> bd = new HashMap<>();
    private final List<MeteorModel> pool = new ArrayList<>();
    private final double perSecond;
    private final int durationTicks;
    private final int maxConcurrent;
    private final int maxImpactsPerTick;
    private final double powerMin, powerMax, damageMul, radiusMul;
    private final double viewRadius;
    private final int stepTicks;
    private final int maxDecals;
    private final double fallHeight;
    private final double impactFactor;
    private FakeBlocks fx;
    private BukkitTask task;
    private Runnable done;
    private int tick;
    private double spawnAcc;
    private int impactsThisTick;
    private int totalImpacts;
    private boolean ended;
    private Light light;

    Meteors(NetherKingPlugin plugin, World world, int cx, int cz, int coreRadius, UUID caster) {
        this.plugin = plugin;
        this.world = world;
        this.cx = cx;
        this.cz = cz;
        this.caster = caster;
        var c = plugin.getConfig();
        this.radius = coreRadius;
        this.perSecond = Math.max(0.2, c.getDouble("meteors.per-second", 2.2));
        this.durationTicks = (int) (c.getDouble("meteors.duration-seconds", 25.0) * 20);
        this.maxConcurrent = Math.max(1, c.getInt("meteors.max-concurrent", 7));
        this.maxImpactsPerTick = Math.max(1, c.getInt("meteors.max-impacts-per-tick", 2));
        this.powerMin = c.getDouble("meteors.power-min", ExplosionMath.minecartPowerMin());
        this.powerMax = Math.max(powerMin, c.getDouble("meteors.power-max", ExplosionMath.minecartPowerMax()));
        this.damageMul = c.getDouble("meteors.damage-multiplier", 1.0);
        this.radiusMul = c.getDouble("meteors.radius-multiplier", 1.0);
        this.viewRadius = c.getDouble("wrath.view-radius", 192.0);
        this.stepTicks = Math.max(1, c.getInt("meteors.render-step-ticks", 2));
        this.maxDecals = c.getInt("meteors.max-scorch-marks", 90);
        this.fallHeight = c.getDouble("meteors.fall-height", 130);
        this.impactFactor = c.getDouble("meteors.impact-radius-factor", 0.92);
    }

    private BlockData data(Material m) {
        return bd.computeIfAbsent(m, Material::createBlockData);
    }

    void start(Runnable done) {
        this.done = done;
        for (int i = 0; i < 10; i++) {
            double r = 2.0 + rnd.nextDouble() * (plugin.getConfig().getDouble("meteors.size-max", 4.5) - 2.0);
            pool.add(new MeteorModel(rnd.nextLong(), Math.max(1.5, r)));
        }
        light = (Light) Material.LIGHT.createBlockData();
        light.setLevel(15);
        fx = new FakeBlocks(world);
        fx.setViewers(FakeBlocks.playersNear(world, cx, cz, viewRadius));
        for (Player p : world.getPlayers()) {
            double dx = p.getLocation().getX() - cx, dz = p.getLocation().getZ() - cz;
            if (dx * dx + dz * dz <= (radius + 150) * (radius + 150)) {
                p.showTitle(net.kyori.adventure.title.Title.title(
                        net.kyori.adventure.text.Component.text("THE SKY BURNS", net.kyori.adventure.text.format.NamedTextColor.DARK_RED),
                        net.kyori.adventure.text.Component.text("Heaven itself is cast down.", net.kyori.adventure.text.format.NamedTextColor.RED),
                        net.kyori.adventure.title.Title.Times.times(java.time.Duration.ofMillis(300), java.time.Duration.ofMillis(2200), java.time.Duration.ofMillis(700))));
            }
        }
        world.playSound(new Location(world, cx + 0.5, world.getHighestBlockYAt(cx, cz) + 60, cz + 0.5), Sound.ENTITY_WITHER_SPAWN, SoundCategory.HOSTILE, 10f, 0.5f);
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::run, 1L, 1L);
    }

    // ------------------------------------------------------------ main loop

    private void run() {
        try {
            if (ended) return;
            tick++;
            impactsThisTick = 0;
            if (tick % 20 == 1) fx.setViewers(FakeBlocks.playersNear(world, cx, cz, viewRadius));
            // spawn schedule: ramp up, steady, ramp down
            if (tick < durationTicks) {
                double ramp = Math.min(1.0, Math.min(tick / 60.0 + 0.25, (durationTicks - tick) / 80.0 + 0.3));
                spawnAcc += perSecond * ramp / 20.0;
                while (spawnAcc >= 1.0 && flying.size() < maxConcurrent) {
                    spawnAcc -= 1.0;
                    spawn();
                }
                if (spawnAcc > 2.0) spawnAcc = 2.0;
            }
            move();
            if (tick % stepTicks == 0 && fx.pending() < 2500) render();
            for (Iterator<Shock> it = shocks.iterator(); it.hasNext(); ) {
                Shock s = it.next();
                if (!shock(s)) it.remove();
            }
            fx.flush(2200);
            if (tick >= durationTicks && flying.isEmpty() && shocks.isEmpty()) {
                finish();
            }
        } catch (Throwable t) {
            plugin.getLogger().log(Level.SEVERE, "Meteor shower failed", t);
            finish();
        }
    }

    private void spawn() {
        // choose the impact point that is furthest from recent impacts (best of a few random candidates)
        double bestScore = -1;
        int bx = cx, bz = cz;
        for (int i = 0; i < 8; i++) {
            double a = rnd.nextDouble() * Math.PI * 2, r = Math.sqrt(rnd.nextDouble()) * radius * impactFactor;
            int x = (int) Math.round(cx + Math.cos(a) * r), z = (int) Math.round(cz + Math.sin(a) * r);
            if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
            double score = 1e9;
            for (int[] p : recent) score = Math.min(score, (p[0] - x) * (p[0] - x) + (p[1] - z) * (p[1] - z));
            for (Meteor m : flying) score = Math.min(score, (m.tx - x) * (m.tx - x) + (m.tz - z) * (m.tz - z));
            if (score > bestScore) {
                bestScore = score;
                bx = x;
                bz = z;
            }
        }
        recent.addLast(new int[]{bx, bz});
        if (recent.size() > 14) recent.pollFirst();
        Meteor m = new Meteor();
        m.model = pool.get(rnd.nextInt(pool.size()));
        m.tx = bx;
        m.tz = bz;
        m.ty = world.getHighestBlockYAt(bx, bz, HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1;
        double sy = Math.min(world.getMaxHeight() - 8, m.ty + fallHeight);
        double ang = rnd.nextDouble() * Math.PI * 2, off = 25 + rnd.nextDouble() * 35;
        m.x = bx + 0.5 + Math.cos(ang) * off;
        m.z = bz + 0.5 + Math.sin(ang) * off;
        m.y = sy;
        m.dir = new Vector(bx + 0.5 - m.x, m.ty - m.y, bz + 0.5 - m.z).normalize();
        m.speed = 0.7;
        flying.add(m);
        world.playSound(new Location(world, m.x, m.y, m.z), Sound.ITEM_FIRECHARGE_USE, SoundCategory.HOSTILE, 6f, 0.5f);
    }

    private void move() {
        for (Iterator<Meteor> it = flying.iterator(); it.hasNext(); ) {
            Meteor m = it.next();
            m.age++;
            m.speed = Math.min(3.4, m.speed + 0.11);
            if (!m.landed) {
                double remaining = (m.tx + 0.5 - m.x) * m.dir.getX() + (m.ty - m.y) * m.dir.getY() + (m.tz + 0.5 - m.z) * m.dir.getZ();
                if (remaining <= m.speed + m.model.radius() * 0.6) m.landed = true;
                else {
                    m.x += m.dir.getX() * m.speed;
                    m.y += m.dir.getY() * m.speed;
                    m.z += m.dir.getZ() * m.speed;
                }
            }
            trail(m);
            if (m.landed) {
                if (impactsThisTick >= maxImpactsPerTick) continue;       // wait a tick: keeps overlapping blasts cheap
                impactsThisTick++;
                impact(m);
                it.remove();
            }
        }
    }

    private void trail(Meteor m) {
        double r = m.model.radius();
        double heat = Math.min(1.0, m.age / 30.0);
        Fx.p(world, Particle.FLAME, m.x, m.y, m.z, (int) (6 + 10 * heat), r * 0.7, r * 0.7, r * 0.7, 0.04);
        Vector back = m.dir.clone().multiply(-1);
        int len = (int) (5 + m.speed * 5 * heat);
        Particle.DustOptions glow = new Particle.DustOptions(Color.fromRGB(255, 70, 20), (float) (2.2 + r * 0.4));
        Particle.DustOptions blood = new Particle.DustOptions(Color.fromRGB(150, 0, 12), (float) (2.8 + r * 0.4));
        for (int i = 1; i <= len; i += 2) {
            double d = i * 1.6;
            double px = m.x + back.getX() * d, py = m.y + back.getY() * d, pz = m.z + back.getZ() * d;
            Fx.p(world, Particle.DUST, px, py, pz, 1, r * 0.4, r * 0.4, r * 0.4, 0, i % 4 == 1 ? glow : blood);
            if (i % 3 == 1) Fx.p(world, Particle.LARGE_SMOKE, px, py, pz, 1, r * 0.3, r * 0.3, r * 0.3, 0.01);
        }
        Fx.p(world, Particle.CAMPFIRE_COSY_SMOKE, m.x, m.y, m.z, 0, 0, 0.02, 0, 1.0);
        if (m.age % 2 == 0) Fx.p(world, Particle.LAVA, m.x, m.y, m.z, 2, r, r, r, 0);
        if (m.age % 8 == 0) world.playSound(new Location(world, m.x, m.y, m.z), Sound.ENTITY_BLAZE_SHOOT, SoundCategory.HOSTILE, 5f, 0.5f);
    }

    // ------------------------------------------------------------ rendering

    private BlockData materialFor(byte kind, int x, int y, int z) {
        int h = Math.floorMod(x * 7 + y * 13 + z * 5, 4);
        return switch (kind) {
            case MeteorModel.ROCK -> data(h < 2 ? Material.BLACKSTONE : h == 2 ? Material.BASALT : Material.POLISHED_BLACKSTONE);
            case MeteorModel.CRIMSON -> data(h < 2 ? Material.NETHER_WART_BLOCK : Material.RED_NETHER_BRICKS);
            case MeteorModel.MAGMA -> data(h == 0 ? Material.SHROOMLIGHT : Material.MAGMA_BLOCK);
            case MeteorModel.MOLTEN -> data(Material.LAVA);
            case MeteorModel.ASH -> data(h < 2 ? Material.DEEPSLATE : Material.COBBLED_DEEPSLATE);
            case MeteorModel.LIGHT -> light;
            default -> data(Material.BLACKSTONE);
        };
    }

    private void render() {
        Map<Long, BlockData> desired = new HashMap<>(decals);
        for (Meteor m : flying) {
            if (m.landed) continue;
            int mx = (int) Math.floor(m.x), my = (int) Math.floor(m.y), mz = (int) Math.floor(m.z);
            for (MeteorModel.Cell c : m.model.cells()) {
                int x = mx + c.x(), y = my + c.y(), z = mz + c.z();
                if (y < world.getMinHeight() || y >= world.getMaxHeight()) continue;
                desired.put(FakeBlocks.pos(x, y, z), materialFor(c.kind(), x, y, z));
            }
        }
        for (Iterator<Map.Entry<Long, int[]>> it = flash.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Long, int[]> en = it.next();
            if (en.getValue()[0] < tick) {
                it.remove();
                continue;
            }
            desired.put(en.getKey(), data(en.getValue()[1] == 0 ? Material.SHROOMLIGHT : en.getValue()[1] == 1 ? Material.REDSTONE_BLOCK : Material.MAGMA_BLOCK));
        }
        fx.apply(desired);
    }

    // ------------------------------------------------------------ impacts

    private void impact(Meteor m) {
        double power = powerMin + rnd.nextDouble() * (powerMax - powerMin);
        double ix = m.tx + 0.5, iy = m.ty, iz = m.tz + 0.5;
        totalImpacts++;
        explode(world, new Location(world, ix, iy + 0.2, iz), power * radiusMul, caster, damageMul, true);
        // scorch mark and a hot flash, client-side only
        if (decals.size() < maxDecals * 24) {
            for (int dx = -3; dx <= 3; dx++)
                for (int dz = -3; dz <= 3; dz++) {
                    double d = Math.sqrt(dx * dx + dz * dz);
                    if (d > 2.8 + (Math.floorMod(dx * 5 + dz * 3, 3) - 1) * 0.5) continue;
                    int x = m.tx + dx, z = m.tz + dz;
                    int y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
                    if (!world.getBlockAt(x, y, z).getType().isSolid()) continue;
                    decals.put(FakeBlocks.pos(x, y, z), data(d < 1.2 ? Material.MAGMA_BLOCK : Math.floorMod(x + z, 3) == 0 ? Material.BLACKSTONE : Material.BASALT));
                }
        }
        int fr = (int) Math.min(4, 1 + power * 0.45);
        for (int dx = -fr; dx <= fr; dx++)
            for (int dy = 0; dy <= fr * 2; dy++)
                for (int dz = -fr; dz <= fr; dz++) {
                    double d = Math.sqrt(dx * dx + (dy - fr) * (dy - fr) + dz * dz);
                    if (d > fr) continue;
                    flash.put(FakeBlocks.pos(m.tx + dx, m.ty + dy, m.tz + dz), new int[]{tick + 3, ((dx + dy + dz) & 1) == 0 ? 0 : 1});
                }
        Shock s = new Shock();
        s.x = ix;
        s.y = iy + 0.4;
        s.z = iz;
        s.maxRadius = Math.max(8, power * radiusMul * 1.6);
        shocks.add(s);
    }

    /** Draws a ring that races outward from the impact; returns false when it is finished. */
    private boolean shock(Shock s) {
        s.age++;
        s.radius += s.maxRadius / 9.0;
        if (s.radius > s.maxRadius) return false;
        Particle.DustOptions ring = new Particle.DustOptions(Color.fromRGB(200, 10, 20), 2.6f);
        Particle.DustOptions dark = new Particle.DustOptions(Color.fromRGB(25, 0, 6), 3.0f);
        int pts = (int) Math.max(16, Math.min(60, s.radius * 3.5));
        for (int i = 0; i < pts; i++) {
            double a = i * 2 * Math.PI / pts;
            double x = s.x + Math.cos(a) * s.radius, z = s.z + Math.sin(a) * s.radius;
            Fx.p(world, Particle.DUST, x, s.y + (i % 3) * 0.3, z, 1, 0.1, 0.2, 0.1, 0, i % 2 == 0 ? ring : dark);
        }
        return true;
    }

    /**
     * One explosion: particles, sound and vanilla-formula damage to players. Static so that the admin test
     * command can use exactly the same routine.
     */
    static void explode(World world, Location c, double power, UUID caster, double damageMul, boolean fancy) {
        Random rnd = new Random();
        double q = power * 2.0;
        if (fancy) {
            Fx.p(world, Particle.EXPLOSION_EMITTER, c.getX(), c.getY() + 1, c.getZ(), 1, 0, 0, 0, 0);
            Fx.p(world, Particle.FLAME, c.getX(), c.getY() + 1, c.getZ(), 90, q * 0.22, 1.2, q * 0.22, 0.22);
            Fx.p(world, Particle.SOUL_FIRE_FLAME, c.getX(), c.getY() + 1, c.getZ(), 30, q * 0.15, 1, q * 0.15, 0.14);
            Fx.p(world, Particle.LARGE_SMOKE, c.getX(), c.getY() + 2, c.getZ(), 60, q * 0.18, 2.5, q * 0.18, 0.06);
            Fx.p(world, Particle.CAMPFIRE_SIGNAL_SMOKE, c.getX(), c.getY() + 1, c.getZ(), 0, 0, 1, 0, 0.14);
            Fx.p(world, Particle.CAMPFIRE_SIGNAL_SMOKE, c.getX() + 1, c.getY() + 1, c.getZ(), 0, 0, 1, 0, 0.1);
            Fx.p(world, Particle.BLOCK, c.getX(), c.getY() + 1, c.getZ(), 70, q * 0.14, 0.6, q * 0.14, 0.45, Material.BLACKSTONE.createBlockData());
            Fx.p(world, Particle.BLOCK, c.getX(), c.getY() + 1, c.getZ(), 40, q * 0.14, 0.6, q * 0.14, 0.4, Material.MAGMA_BLOCK.createBlockData());
            Fx.p(world, Particle.DUST, c.getX(), c.getY() + 1.5, c.getZ(), 60, q * 0.2, 1.8, q * 0.2, 0, new Particle.DustOptions(Color.fromRGB(215, 12, 22), 3.4f));
            Fx.p(world, Particle.LAVA, c.getX(), c.getY() + 1, c.getZ(), 18, q * 0.15, 0.5, q * 0.15, 0);
            Fx.p(world, Particle.END_ROD, c.getX(), c.getY() + 1.5, c.getZ(), 14, 0.6, 0.6, 0.6, 0.35);
            world.playSound(c, Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.HOSTILE, 8f, 0.55f + rnd.nextFloat() * 0.25f);
            world.playSound(c, Sound.ENTITY_DRAGON_FIREBALL_EXPLODE, SoundCategory.HOSTILE, 6f, 0.6f);
            world.playSound(c, Sound.BLOCK_BASALT_BREAK, SoundCategory.HOSTILE, 6f, 0.5f);
        }
        List<Player> hit = new ArrayList<>();
        for (Player v : world.getPlayers()) {
            if (caster != null && v.getUniqueId().equals(caster)) continue;      // the caster is protected
            if (v.isDead() || v.getGameMode() == GameMode.SPECTATOR) continue;
            if (v.getLocation().distanceSquared(c) > q * q) continue;
            hit.add(v);
        }
        Player causer = caster == null ? null : Bukkit.getPlayer(caster);
        int handled = 0;
        for (Player v : hit) {
            if (handled++ >= 40) break;
            double dist = v.getLocation().distance(c);
            double exposure = exposure(world, c, v);
            if (exposure <= 0) continue;
            double dmg = ExplosionMath.rawDamage(power, dist, exposure) * damageMul;
            if (dmg <= 0) continue;
            DamageSource.Builder b = DamageSource.builder(causer != null ? DamageType.PLAYER_EXPLOSION : DamageType.EXPLOSION).withDamageLocation(c);
            if (causer != null) b.withCausingEntity(causer);
            v.damage(dmg, b.build());
            double kb = Math.min(2.0, ExplosionMath.knockback(power, dist, exposure));
            Vector away = v.getEyeLocation().toVector().subtract(c.toVector());
            if (away.lengthSquared() > 1e-6) v.setVelocity(v.getVelocity().add(away.normalize().multiply(kb)));
        }
    }

    /** Fraction of rays from the player's bounding box to the blast centre that are not blocked (vanilla getSeenPercent). */
    static double exposure(World world, Location c, Entity e) {
        BoundingBox bb = e.getBoundingBox();
        double sx = 1.0 / ((bb.getMaxX() - bb.getMinX()) * 2.0 + 1.0);
        double sy = 1.0 / ((bb.getMaxY() - bb.getMinY()) * 2.0 + 1.0);
        double sz = 1.0 / ((bb.getMaxZ() - bb.getMinZ()) * 2.0 + 1.0);
        double ox = (1.0 - Math.floor(1.0 / sx) * sx) / 2.0, oz = (1.0 - Math.floor(1.0 / sz) * sz) / 2.0;
        int total = 0, seen = 0;
        for (double a = 0; a <= 1.0; a += sx)
            for (double b = 0; b <= 1.0; b += sy)
                for (double d = 0; d <= 1.0; d += sz) {
                    double x = bb.getMinX() + (bb.getMaxX() - bb.getMinX()) * a + ox;
                    double y = bb.getMinY() + (bb.getMaxY() - bb.getMinY()) * b;
                    double z = bb.getMinZ() + (bb.getMaxZ() - bb.getMinZ()) * d + oz;
                    Vector dir = new Vector(c.getX() - x, c.getY() - y, c.getZ() - z);
                    double len = dir.length();
                    total++;
                    if (len < 1e-6) {
                        seen++;
                        continue;
                    }
                    RayTraceResult r = world.rayTraceBlocks(new Location(world, x, y, z), dir.multiply(1.0 / len), len, FluidCollisionMode.NEVER, true);
                    if (r == null) seen++;
                }
        return total == 0 ? 0 : seen / (double) total;
    }

    // ------------------------------------------------------------ admin test helpers

    /** Admin test: one meteor-style explosion at {@code c}; nobody is exempt, so the tester feels it. */
    static void testImpact(World world, Location c, double power) {
        explode(world, c, power, null, 1.0, true);
    }

    /** Admin test: the benchmark itself, a TNT minecart hit by a fully drawn flaming arrow. */
    static void testTntCart(World world, Location c, Vector forward) {
        Vector f = forward.clone().setY(0);
        if (f.lengthSquared() < 1e-6) f = new Vector(1, 0, 0);
        f.normalize();
        Location cart = c.clone();
        world.spawnEntity(cart, EntityType.TNT_MINECART);
        Location from = c.clone().add(f.clone().multiply(-8)).add(0, 0.6, 0);
        Vector dir = c.toVector().add(new Vector(0, 0.4, 0)).subtract(from.toVector()).normalize();
        Arrow arrow = world.spawnArrow(from, dir, 3.0f, 0f);
        arrow.setFireTicks(200);
        arrow.setPickupStatus(Arrow.PickupStatus.DISALLOWED);
    }

    // ------------------------------------------------------------ end

    private void finish() {
        if (ended) return;
        ended = true;
        if (task != null) task.cancel();
        task = null;
        if (fx != null) fx.clear();
        if (done != null) done.run();
    }

    void abort() {
        if (ended) return;
        ended = true;
        if (task != null) task.cancel();
        task = null;
        if (fx != null) fx.clear();
    }

    int impacts() {
        return totalImpacts;
    }
}
