package dev.netherking.shard;

import dev.netherking.NetherKingPlugin;
import dev.netherking.fx.FakeBlocks;
import dev.netherking.fx.Fx;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.ExplosionResult;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.HeightMap;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.block.data.BlockData;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

final class Corruption {

    private record Plan(int x, int z, int surf, int top, double dist) {
    }

    private final NetherKingPlugin plugin;
    private final World world;
    private final int cx;
    private final int cz;
    private final int radius;
    private final int waveTicks;
    private final double viewRadius;
    private final Runnable onWave;
    private final Map<Material, BlockData> bd = new HashMap<>();
    private FakeBlocks fx;
    private final int atmosphereTicks;
    private final boolean respect;
    private final Set<Material> natural = EnumSet.noneOf(Material.class);
    private final Set<Material> shielded = EnumSet.noneOf(Material.class);
    private final Random rnd = new Random();
    private final List<int[]> cols = new ArrayList<>();
    private final List<Chunk> held = new ArrayList<>();
    private final Set<UUID> timeSet = new HashSet<>();
    private BlockDisplay source;
    private BukkitTask task;
    private int next;
    private int tick;
    private boolean finished;
    private boolean waveReported;
    private boolean fxCleared;

    Corruption(NetherKingPlugin plugin, World world, int cx, int cz, UUID caster, Runnable onWave) {
        this.onWave = onWave;
        this.plugin = plugin;
        this.world = world;
        this.cx = cx;
        this.cz = cz;
        this.radius = Math.max(8, plugin.getConfig().getInt("corruption.diameter", 100) / 2);
        this.waveTicks = Math.max(20, (int) Math.round(plugin.getConfig().getDouble("corruption.wave-seconds", 5.0) * 20));
        this.viewRadius = plugin.getConfig().getDouble("wrath.view-radius", 192.0);
        this.atmosphereTicks = Math.max(0, plugin.getConfig().getInt("wrath.atmosphere-seconds", 120) * 20);
        this.respect = plugin.getConfig().getBoolean("corruption.respect-protection", true);
        load(plugin.getConfig().getStringList("corruption.replace-natural"), natural);
        load(plugin.getConfig().getStringList("corruption.protected-materials"), shielded);
    }

    private static void load(List<String> names, Set<Material> out) {
        for (String n : names) {
            Material m = Material.matchMaterial(n);
            if (m != null) out.add(m);
        }
    }

    void start() {
        for (int dx = -radius; dx <= radius; dx++)
            for (int dz = -radius; dz <= radius; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 <= radius * radius) cols.add(new int[]{cx + dx, cz + dz, d2});
            }
        cols.sort(Comparator.comparingInt(a -> a[2]));
        List<CompletableFuture<Chunk>> futures = new ArrayList<>();
        for (int x = (cx - radius) >> 4; x <= (cx + radius) >> 4; x++)
            for (int z = (cz - radius) >> 4; z <= (cz + radius) >> 4; z++) {
                futures.add(world.getChunkAtAsync(x, z, true).thenApply(c -> {
                    c.addPluginChunkTicket(plugin);
                    synchronized (held) {
                        held.add(c);
                    }
                    return c;
                }));
            }
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                .thenRun(() -> Bukkit.getScheduler().runTask(plugin, this::begin));
    }

    private void begin() {
        source = world.spawn(new Location(world, cx + 0.5, world.getHighestBlockYAt(cx, cz) + 1, cz + 0.5), BlockDisplay.class, e -> {
            e.setBlock(Material.AIR.createBlockData());
            e.setPersistent(false);
        });
        fx = new FakeBlocks(world);
        fx.setViewers(FakeBlocks.playersNear(world, cx, cz, viewRadius));
        world.playSound(new Location(world, cx + 0.5, world.getHighestBlockYAt(cx, cz) + 1, cz + 0.5), Sound.ENTITY_WARDEN_ROAR, SoundCategory.HOSTILE, 8f, 0.45f);
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::run, 1L, 1L);
    }

    private void run() {
        try {
            tick++;
            if (!finished) spread();
            if (tick % 20 == 1) fx.setViewers(FakeBlocks.playersNear(world, cx, cz, viewRadius));
            if (tick % 2 == 0 && tick <= waveTicks + 24) waveVisuals();
            if (tick == waveTicks + 26 && !fxCleared) {
                fx.clear();
                fxCleared = true;
            }
            fx.flush(1400);
            if (tick % 10 == 0) rim();
            if (tick % 20 == 0) atmosphere();
            if (finished && !waveReported) {
                waveReported = true;
                if (onWave != null) onWave.run();
            }
            if (finished && tick >= waveTicks + atmosphereTicks) end();
        } catch (Throwable t) {
            plugin.getLogger().log(Level.SEVERE, "Corruption failed", t);
            end();
        }
    }

    private double front() {
        double x = Math.min(1.0, tick / (double) waveTicks);
        return radius * x * (2 - x);          // ease-out: the wave launches hard and keeps going
    }

    private BlockData data(Material m) {
        return bd.computeIfAbsent(m, Material::createBlockData);
    }

    private void spread() {
        double r = front();
        double r2 = r * r;
        List<Plan> plans = new ArrayList<>();
        int budget = 1600;
        while (next < cols.size() && cols.get(next)[2] <= r2 && budget-- > 0) {
            int[] c = cols.get(next++);
            Plan p = plan(c[0], c[1], Math.sqrt(c[2]));
            if (p != null) plans.add(p);
        }
        if (!plans.isEmpty()) apply(filter(plans));
        Particle.DustOptions dust = new Particle.DustOptions(Color.fromRGB(170, 0, 20), 3.0f);
        Particle.DustOptions black = new Particle.DustOptions(Color.fromRGB(12, 0, 4), 3.4f);
        int pts = 90;
        for (int i = 0; i < pts; i++) {
            double a = i * 2 * Math.PI / pts + tick * 0.05;
            int x = cx + (int) Math.round(Math.cos(a) * r);
            int z = cz + (int) Math.round(Math.sin(a) * r);
            int gy = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            Fx.p(world, Particle.DUST, x + 0.5, gy + 1.2, z + 0.5, 1, 0.4, 0.8, 0.4, 0, i % 2 == 0 ? dust : black);
            if (i % 6 == 0) Fx.p(world, Particle.LARGE_SMOKE, x + 0.5, gy + 1.5, z + 0.5, 1, 0.5, 1.2, 0.5, 0.02);
            if (i % 10 == 0) Fx.p(world, Particle.LAVA, x + 0.5, gy + 1.5, z + 0.5, 1, 0.5, 0.5, 0.5, 0);
        }
        // the ground heaves as the wave passes
        if (tick % 2 == 0) {
            double a = rnd.nextDouble() * Math.PI * 2;
            Location l = new Location(world, cx + 0.5 + Math.cos(a) * r, world.getHighestBlockYAt((int) (cx + Math.cos(a) * r), (int) (cz + Math.sin(a) * r)) + 1, cz + 0.5 + Math.sin(a) * r);
            world.playSound(l, tick % 4 == 0 ? Sound.ENTITY_GENERIC_EXPLODE : Sound.BLOCK_DEEPSLATE_BREAK, SoundCategory.HOSTILE, 5f, 0.45f + rnd.nextFloat() * 0.3f);
            if (tick % 6 == 0) world.playSound(l, Sound.AMBIENT_CRIMSON_FOREST_MOOD, SoundCategory.HOSTILE, 6f, 0.5f);
        }
        if (tick % 14 == 0) {
            Location c = new Location(world, cx + 0.5, world.getHighestBlockYAt(cx, cz) + 1, cz + 0.5);
            world.playSound(c, Sound.ENTITY_WARDEN_SONIC_CHARGE, SoundCategory.HOSTILE, 10f, 0.5f);
            world.playSound(c, Sound.ENTITY_WITHER_BREAK_BLOCK, SoundCategory.HOSTILE, 8f, 0.4f);
        }
        if (next >= cols.size() && tick >= waveTicks) finished = true;
    }

    /** Client-side wave: a glowing crest at the front plus pulses of energy racing outward over the corrupted ground. */
    private void waveVisuals() {
        Map<Long, BlockData> desired = new HashMap<>();
        double r = finished ? radius : front();
        if (!finished) ring(desired, r + 1.5, 2.2, 0);
        if (tick > 6) {
            for (int i = 0; i < 4; i++) {
                double pr = (tick - i * 12 - 8) * 1.9;
                if (pr > 3 && pr < Math.min(r - 2, radius)) ring(desired, pr, 1.0, i + 1);
            }
        }
        fx.apply(desired);
    }

    private void ring(Map<Long, BlockData> out, double rad, double halfWidth, int kind) {
        int steps = (int) Math.max(24, Math.min(900, 2 * Math.PI * rad * 1.6));
        for (int i = 0; i < steps; i++) {
            double a = i * 2 * Math.PI / steps;
            for (double w = -halfWidth; w <= halfWidth + 0.01; w += 1.0) {
                int x = cx + (int) Math.round(Math.cos(a) * (rad + w));
                int z = cz + (int) Math.round(Math.sin(a) * (rad + w));
                int y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
                if (y <= world.getMinHeight()) continue;
                int h = Math.floorMod(x * 7 + z * 13 + tick / 2, 5);
                Material m;
                if (kind == 0) m = h < 2 ? Material.SHROOMLIGHT : h < 4 ? Material.MAGMA_BLOCK : Material.REDSTONE_BLOCK;
                else m = h < 3 ? Material.CRYING_OBSIDIAN : Material.SHROOMLIGHT;
                out.put(FakeBlocks.pos(x, y, z), data(m));
            }
        }
    }

    private Plan plan(int x, int z, double dist) {
        int surf = world.getHighestBlockYAt(x, z);
        int y = surf;
        int guard = 0;
        while (y > world.getMinHeight() && guard++ < 48) {
            Material m = world.getBlockAt(x, y, z).getType();
            if (m == Material.WATER || m == Material.LAVA || shielded.contains(m)) return null;
            if (m.isAir() || Tag.LEAVES.isTagged(m) || Tag.LOGS.isTagged(m) || Tag.REPLACEABLE.isTagged(m) || Tag.FLOWERS.isTagged(m)) {
                y--;
                continue;
            }
            if (natural.contains(m)) return new Plan(x, z, y, surf, dist);
            return null;
        }
        return null;
    }

    private List<Plan> filter(List<Plan> plans) {
        if (!respect) return plans;
        List<Block> blocks = new ArrayList<>();
        for (Plan p : plans) blocks.add(world.getBlockAt(p.x(), p.surf(), p.z()));
        EntityExplodeEvent ev = new EntityExplodeEvent(source, new Location(world, cx, plans.get(0).surf(), cz), blocks, 0f, ExplosionResult.DESTROY);
        Bukkit.getPluginManager().callEvent(ev);
        if (ev.isCancelled()) return List.of();
        Set<Long> allowed = new HashSet<>();
        for (Block b : ev.blockList()) allowed.add(key(b.getX(), b.getZ()));
        List<Plan> out = new ArrayList<>();
        for (Plan p : plans) if (allowed.contains(key(p.x(), p.z()))) out.add(p);
        return out;
    }

    private static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xFFFFFFFFL);
    }

    private Material surfaceFor(double dist) {
        double q = dist / radius;
        double v = rnd.nextDouble();
        if (q > 0.92 && rnd.nextDouble() < (q - 0.92) / 0.08) return null;
        if (q < 0.12) return v < 0.35 ? Material.MAGMA_BLOCK : v < 0.75 ? Material.BLACKSTONE : Material.CRYING_OBSIDIAN;
        if (((int) (dist / 5)) % 2 == 0)
            return v < 0.7 ? Material.CRIMSON_NYLIUM : v < 0.85 ? Material.NETHERRACK : v < 0.95 ? Material.BLACKSTONE : Material.MAGMA_BLOCK;
        return v < 0.55 ? Material.NETHERRACK : v < 0.8 ? Material.CRIMSON_NYLIUM : v < 0.9 ? Material.NETHER_WART_BLOCK : Material.BLACKSTONE;
    }

    private void apply(List<Plan> plans) {
        for (Plan p : plans) {
            for (int y = p.top(); y > p.surf(); y--) {
                Block b = world.getBlockAt(p.x(), y, p.z());
                Material m = b.getType();
                if (m.isAir()) continue;
                if (Tag.LEAVES.isTagged(m)) b.setType(rnd.nextDouble() < 0.08 ? Material.SHROOMLIGHT : Material.NETHER_WART_BLOCK, false);
                else if (Tag.LOGS.isTagged(m)) b.setType(Material.CRIMSON_STEM, false);
                else b.setType(Material.AIR, false);
            }
            Material sm = surfaceFor(p.dist());
            if (sm == null) continue;
            Block top = world.getBlockAt(p.x(), p.surf(), p.z());
            top.setType(sm, false);
            for (int d = 1; d <= 2; d++) {
                Block under = world.getBlockAt(p.x(), p.surf() - d, p.z());
                if (natural.contains(under.getType())) under.setType(Material.NETHERRACK, false);
            }
            Block above = world.getBlockAt(p.x(), p.surf() + 1, p.z());
            double roll = rnd.nextDouble();
            if (above.getType().isAir()) {
                if (sm == Material.CRIMSON_NYLIUM && roll < 0.07) above.setType(roll < 0.02 ? Material.CRIMSON_FUNGUS : Material.CRIMSON_ROOTS, false);
                else if (roll > 0.994) {
                    int h = 3 + rnd.nextInt(6);
                    for (int i = 1; i <= h; i++) world.getBlockAt(p.x(), p.surf() + i, p.z()).setType(i % 3 == 0 ? Material.BLACKSTONE : Material.BASALT, false);
                }
            }
        }
    }

    private void rim() {
        double r = finished ? radius : front();
        Particle.DustOptions dust = new Particle.DustOptions(Color.fromRGB(190, 0, 25), 3.5f);
        for (int i = 0; i < 24; i++) {
            double a = i * 2 * Math.PI / 24;
            int x = cx + (int) Math.round(Math.cos(a) * r);
            int z = cz + (int) Math.round(Math.sin(a) * r);
            int gy = world.getHighestBlockYAt(x, z);
            for (int h = 0; h < 40; h += 2)
                world.spawnParticle(Particle.DUST, new Location(world, x + 0.5, gy + h, z + 0.5), 1, 0.2, 0, 0.2, 0, dust);
        }
    }

    private void atmosphere() {
        Set<UUID> inside = new HashSet<>();
        for (Player p : world.getPlayers()) {
            double dx = p.getLocation().getX() - cx;
            double dz = p.getLocation().getZ() - cz;
            if (dx * dx + dz * dz > (radius + 10) * (radius + 10)) continue;
            inside.add(p.getUniqueId());
            p.setPlayerTime(18000, false);
            timeSet.add(p.getUniqueId());
            world.spawnParticle(Particle.CRIMSON_SPORE, p.getLocation().add(0, 2, 0), 30, 8, 4, 8, 0);
            world.spawnParticle(Particle.ASH, p.getLocation().add(0, 3, 0), 30, 10, 5, 10, 0);
        }
        for (UUID id : new ArrayList<>(timeSet)) {
            if (inside.contains(id)) continue;
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.resetPlayerTime();
            timeSet.remove(id);
        }
    }

    void abort() {
        end();
    }

    private void end() {
        if (fx != null) fx.clear();
        if (task != null) task.cancel();
        task = null;
        for (UUID id : timeSet) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.resetPlayerTime();
        }
        timeSet.clear();
        if (source != null && source.isValid()) source.remove();
        synchronized (held) {
            for (Chunk c : held) c.removePluginChunkTicket(plugin);
            held.clear();
        }
    }
}
