package dev.netherking.cinematic;

import dev.netherking.NetherKingPlugin;
import dev.netherking.fx.FakeBlocks;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The Nether King's welcome. Plays every time a player ARRIVES in a Nether world, however they got there
 * (portal, command, teleport plugin, respawn): it listens for the dimension change itself, not for the portal.
 *
 * Nothing here depends on Java-only features. The "screen" effects are potion effects (darkness, blindness,
 * nausea), the swirling crimson energy and the King's glowing eyes are client-side fake blocks, plus particles,
 * titles and sounds, which Java and Bedrock (Geyser) clients all render.
 */
public final class CinematicManager implements Listener {

    private static final PotionEffectType[] TOUCHED = {
            PotionEffectType.DARKNESS, PotionEffectType.BLINDNESS, PotionEffectType.NAUSEA, PotionEffectType.SLOWNESS,
            PotionEffectType.JUMP_BOOST, PotionEffectType.RESISTANCE, PotionEffectType.FIRE_RESISTANCE
    };

    private static final class Run {
        final Player p;
        final World world;
        final FakeBlocks fx;
        final Map<PotionEffectType, PotionEffect> saved = new HashMap<>();
        final long startedAt = System.currentTimeMillis();
        BukkitTask task;
        Vector look;
        Location eyeCenter;
        boolean vignette;
        boolean force;

        Run(Player p) {
            this.p = p;
            this.world = p.getWorld();
            this.fx = new FakeBlocks(p.getWorld());
        }
    }

    private final NetherKingPlugin plugin;
    private final Map<UUID, Run> active = new HashMap<>();
    private final Map<Material, BlockData> data = new HashMap<>();

    public CinematicManager(NetherKingPlugin plugin) {
        this.plugin = plugin;
    }

    private BlockData bd(Material m) {
        return data.computeIfAbsent(m, Material::createBlockData);
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent ev) {
        Player p = ev.getPlayer();
        if (p.getWorld().getEnvironment() != World.Environment.NETHER) return;
        if (!plugin.getConfig().getBoolean("cinematic.enabled", true)) return;
        play(p);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent ev) {
        end(ev.getPlayer(), true);
    }

    /** Starts the cinematic for a player. Ignored while one is already running for them. */
    public void play(Player p) {
        start(p, false);
    }

    /** Admin test: plays the cinematic wherever the player is standing. */
    public void playTest(Player p) {
        start(p, true);
    }

    private void start(Player p, boolean force) {
        Run existing = active.get(p.getUniqueId());
        if (existing != null) return;
        final Run run = new Run(p);
        run.force = force;
        active.put(p.getUniqueId(), run);
        final int total = Math.max(160, plugin.getConfig().getInt("cinematic.duration-ticks", 230));
        final boolean camera = plugin.getConfig().getBoolean("cinematic.camera", true);
        final boolean resist = plugin.getConfig().getBoolean("cinematic.resistance", true);
        final String voice = plugin.getConfig().getString("cinematic.voice-sound", "netherking:king_voice");
        final float vol = (float) plugin.getConfig().getDouble("cinematic.voice-volume", 1.0);
        final int voiceAt = plugin.getConfig().getInt("cinematic.voice-start-tick", 70);
        for (PotionEffectType t : TOUCHED) {
            PotionEffect e = p.getPotionEffect(t);
            if (e != null) run.saved.put(t, e);
        }
        run.task = Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            int tick;

            @Override
            public void run() {
                try {
                    if (!p.isOnline() || (!run.force && p.getWorld().getEnvironment() != World.Environment.NETHER) || !p.getWorld().equals(run.world)) {
                        end(p, true);
                        return;
                    }
                    step(run, tick, total, camera, resist, voice, vol, voiceAt);
                    run.fx.flush(1500);
                    run.fx.refresh(60);
                    if (tick >= total) {
                        end(p, false);
                        return;
                    }
                    tick++;
                } catch (Throwable t) {
                    plugin.getLogger().log(java.util.logging.Level.SEVERE, "Nether cinematic failed", t);
                    end(p, true);
                }
            }
        }, 1L, 1L);
    }

    private void effect(Player p, PotionEffectType t, int ticks, int amp) {
        p.addPotionEffect(new PotionEffect(t, ticks, amp, false, false, false));
    }

    private void step(Run r, int tick, int total, boolean camera, boolean resist, String voice, float vol, int voiceAt) {
        Player p = r.p;
        World w = r.world;
        Location l = p.getLocation();
        Location eye = p.getEyeLocation();
        if (tick == 0) {
            r.fx.setViewers(List.of(p));
            r.look = eye.getDirection().setY(0);
            if (r.look.lengthSquared() < 1e-4) r.look = new Vector(0, 0, 1);
            r.look.normalize();
            effect(p, PotionEffectType.SLOWNESS, total + 10, 6);
            effect(p, PotionEffectType.JUMP_BOOST, total + 10, 128);
            if (resist) {
                effect(p, PotionEffectType.RESISTANCE, total + 40, 4);
                effect(p, PotionEffectType.FIRE_RESISTANCE, total + 40, 0);
            }
            effect(p, PotionEffectType.DARKNESS, Math.max(60, total - 40), 0);
            p.playSound(l, Sound.BLOCK_PORTAL_TRAVEL, SoundCategory.AMBIENT, 1.4f, 0.5f);
            p.playSound(l, Sound.AMBIENT_BASALT_DELTAS_MOOD, SoundCategory.AMBIENT, 2f, 0.5f);
            p.playSound(l, Sound.ENTITY_WARDEN_HEARTBEAT, SoundCategory.AMBIENT, 2f, 0.6f);
            w.strikeLightningEffect(l.clone().add(r.look.clone().multiply(12)));
            vignette(r, 0.3);
        }
        // phase 1 (0-60): portal energy turns crimson and spreads over the ground
        double spread = Math.min(1.0, tick / 70.0);
        // phase 2 (10-150): the world twists
        if (tick == 12) effect(p, PotionEffectType.NAUSEA, 150, 0);
        if (tick == 40) vignette(r, 0.55);
        // phase 3: the King's eyes open in the dark
        if (tick == 48) {
            r.eyeCenter = eye.clone().add(r.look.clone().multiply(30)).add(0, 15, 0);
            p.playSound(l, Sound.ENTITY_ENDERMAN_STARE, SoundCategory.AMBIENT, 1.5f, 0.4f);
            p.playSound(l, Sound.BLOCK_SCULK_SHRIEKER_SHRIEK, SoundCategory.AMBIENT, 1.2f, 0.5f);
        }
        // total black-out while the King speaks
        if (tick == voiceAt - 12) {
            effect(p, PotionEffectType.BLINDNESS, 26, 0);
            vignette(r, 0.85);
        }
        if (tick == voiceAt) {
            p.playSound(l, Sound.ENTITY_WITHER_AMBIENT, SoundCategory.AMBIENT, 1.8f, 0.4f);
            p.playSound(l, Sound.ENTITY_WARDEN_ROAR, SoundCategory.AMBIENT, 0.9f, 0.4f);
            if (voice != null && !voice.isEmpty()) p.playSound(l, voice, SoundCategory.VOICE, vol, 1f);
            title(p, "You do not belong.", "", NamedTextColor.DARK_RED, 2600);
        }
        if (tick == voiceAt + 50) title(p, "Return now...", "", NamedTextColor.RED, 2000);
        if (tick == voiceAt + 90) {
            title(p, "...or seek death.", "", NamedTextColor.DARK_RED, 3000);
            p.playSound(l, Sound.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.AMBIENT, 0.8f, 0.5f);
            p.playSound(l, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, SoundCategory.AMBIENT, 1.2f, 0.5f);
            w.strikeLightningEffect(l.clone().add(r.look.clone().multiply(14)));
            vignette(r, 1.0);
        }
        if (tick >= voiceAt && tick < voiceAt + 110 && tick % 10 == 0) p.sendHurtAnimation((float) (Math.random() * 360));
        // transition out: a crimson flash, then control returns
        if (tick == total - 35) {
            effect(p, PotionEffectType.BLINDNESS, 20, 0);
            p.playSound(l, Sound.ENTITY_WITHER_SPAWN, SoundCategory.AMBIENT, 0.6f, 1.4f);
            p.playSound(l, Sound.BLOCK_END_PORTAL_SPAWN, SoundCategory.AMBIENT, 0.8f, 0.6f);
            p.spawnParticle(Particle.DUST, l.clone().add(0, 1, 0), 160, 2, 1.2, 2, 0, new Particle.DustOptions(Color.fromRGB(255, 20, 30), 3f));
        }
        if (tick == total - 15) {
            p.removePotionEffect(PotionEffectType.DARKNESS);
            vignette(r, 0.3);
            p.playSound(l, Sound.AMBIENT_CRIMSON_FOREST_ADDITIONS, SoundCategory.AMBIENT, 2f, 0.6f);
        }
        // camera: slowly look up toward the King's eyes, then hand the view back
        if (camera && tick >= 30 && tick < total - 30) {
            float targetPitch = (float) (tick < voiceAt + 90 ? -32 : -12);
            float pitch = l.getPitch() + (targetPitch - l.getPitch()) * 0.06f;
            float sway = (float) Math.sin(tick * 0.09) * 0.25f;
            p.setRotation(l.getYaw() + sway, pitch);
        }
        // swirling crimson vortex of blocks around the player, tightening over time
        if (tick % 2 == 0 && tick < total - 20) {
            Map<Long, BlockData> cells = new HashMap<>();
            vortex(r, cells, tick, spread, total);
            ground(r, cells, tick, spread);
            if (r.eyeCenter != null && tick >= 48 && tick < total - 40) eyes(r, cells, tick, voiceAt);
            r.fx.apply(cells);
        } else if (tick >= total - 20 && tick % 2 == 0) {
            r.fx.apply(new HashMap<>());
        }
        particles(r, tick, spread, total);
    }

    private void title(Player p, String main, String sub, NamedTextColor c, int stay) {
        p.showTitle(Title.title(Component.text(main, c, TextDecoration.BOLD), Component.text(sub),
                Title.Times.times(Duration.ofMillis(150), Duration.ofMillis(stay), Duration.ofMillis(500))));
    }

    private void vortex(Run r, Map<Long, BlockData> out, int tick, double spread, int total) {
        Location c = r.p.getLocation();
        int cx = c.getBlockX(), cy = c.getBlockY(), cz = c.getBlockZ();
        double rad0 = 10.5 - 5.5 * Math.min(1.0, tick / 150.0);
        int arms = 6;
        for (int a = 0; a < arms; a++) {
            double base = a * Math.PI * 2 / arms;
            for (double h = -1; h <= 13; h += 0.55) {
                double ang = base + tick * 0.12 + h * 0.42;
                double rr = rad0 * (1 - Math.min(0.55, h / 26.0)) + Math.sin(tick * 0.2 + h) * 0.7;
                int x = cx + (int) Math.round(Math.cos(ang) * rr);
                int z = cz + (int) Math.round(Math.sin(ang) * rr);
                int y = cy + (int) Math.round(h);
                if (Math.abs(x - cx) < 2 && Math.abs(z - cz) < 2) continue;
                double fade = Math.min(1.0, (tick - h * 3) / 40.0);
                if (fade <= 0) continue;
                Material m = ((int) (h * 2) & 3) == 0 ? Material.REDSTONE_BLOCK : (a & 1) == 0 ? Material.RED_STAINED_GLASS : Material.NETHER_WART_BLOCK;
                out.put(FakeBlocks.pos(x, y, z), bd(m));
            }
        }
    }

    private void ground(Run r, Map<Long, BlockData> out, int tick, double spread) {
        Location c = r.p.getLocation();
        int cx = c.getBlockX(), cy = c.getBlockY() - 1, cz = c.getBlockZ();
        double front = 16 * spread;
        int n = (int) Math.ceil(front);
        World w = r.world;
        for (int dx = -n; dx <= n; dx++)
            for (int dz = -n; dz <= n; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > front || d < 2) continue;
                int x = cx + dx, z = cz + dz;
                if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
                if (!w.getBlockAt(x, cy, z).getType().isSolid()) continue;
                boolean ripple = Math.abs(((d - tick * 0.35) % 6.0)) < 0.9;
                double v = Math.floorMod(x * 31 + z * 17, 100) / 100.0;
                Material m = ripple ? Material.MAGMA_BLOCK : v < 0.5 ? Material.RED_NETHER_BRICKS : v < 0.8 ? Material.NETHER_WART_BLOCK : Material.BLACKSTONE;
                out.put(FakeBlocks.pos(x, cy, z), bd(m));
            }
    }

    private void eyes(Run r, Map<Long, BlockData> out, int tick, int voiceAt) {
        Location e = r.eyeCenter;
        Vector look = r.look;
        Vector right = new Vector(-look.getZ(), 0, look.getX());
        boolean bright = tick >= 70;
        boolean blink = tick >= voiceAt + 100 && tick < voiceAt + 108;
        BlockData iris = bd(bright ? Material.REDSTONE_BLOCK : Material.RED_STAINED_GLASS);
        BlockData pupil = bd(Material.BLACK_CONCRETE);
        BlockData brow = bd(Material.BLACKSTONE);
        BlockData flare = bd(Material.MAGMA_BLOCK);
        for (int side = -1; side <= 1; side += 2) {
            int ox = (int) Math.round(e.getX() + right.getX() * side * 9);
            int oz = (int) Math.round(e.getZ() + right.getZ() * side * 9);
            int oy = (int) Math.round(e.getY());
            for (int u = -6; u <= 6; u++)
                for (int v = -3; v <= 3; v++) {
                    double ex = u / 6.0, ey = v / (blink ? 0.7 : 3.0);
                    if (ex * ex + ey * ey > 1.0) continue;
                    int x = ox + (int) Math.round(right.getX() * u);
                    int z = oz + (int) Math.round(right.getZ() * u);
                    BlockData d = Math.abs(u) <= 1 && !blink ? pupil : (u * side > 3 ? flare : iris);
                    out.put(FakeBlocks.pos(x, oy + v, z), d);
                    out.put(FakeBlocks.pos(x + (int) Math.signum(look.getX()), oy + v, z + (int) Math.signum(look.getZ())), d);
                }
            for (int u = -7; u <= 7; u++) {
                int bv = 4 + (int) Math.round(Math.abs(u - side * 2) * 0.35 * (side == 1 ? 1 : 1));
                int x = ox + (int) Math.round(right.getX() * u);
                int z = oz + (int) Math.round(right.getZ() * u);
                out.put(FakeBlocks.pos(x, oy + bv, z), brow);
                out.put(FakeBlocks.pos(x, oy + bv + 1, z), brow);
            }
        }
    }

    private void particles(Run r, int tick, double spread, int total) {
        Player p = r.p;
        Location l = p.getLocation();
        Particle.DustOptions red = new Particle.DustOptions(Color.fromRGB(190, 0, 20), 2.2f);
        Particle.DustOptions dark = new Particle.DustOptions(Color.fromRGB(60, 0, 8), 3f);
        int phase = tick < 70 ? 0 : tick < 160 ? 1 : 2;
        // inward spiral of energy
        double rad = Math.max(1.5, 9 - tick * 0.04);
        for (int i = 0; i < 5; i++) {
            double a = tick * 0.25 + i * Math.PI * 2 / 5;
            double h = (tick * 0.09 + i * 0.6) % 4.0;
            Location s = l.clone().add(Math.cos(a) * rad, h, Math.sin(a) * rad);
            p.spawnParticle(Particle.DUST, s, 2, 0.1, 0.1, 0.1, 0, red);
            p.spawnParticle(Particle.REVERSE_PORTAL, s, 3, 0.2, 0.2, 0.2, 0.05);
        }
        p.spawnParticle(Particle.CRIMSON_SPORE, l.clone().add(0, 2, 0), 12 + phase * 12, 7, 3, 7, 0);
        if (tick % 3 == 0) p.spawnParticle(Particle.DUST, l.clone().add(0, 2, 0), 12, 6, 3, 6, 0, dark);
        if (phase >= 1) {
            p.spawnParticle(Particle.ASH, l.clone().add(0, 2, 0), 40, 9, 4, 9, 0.02);
            p.spawnParticle(Particle.SOUL_FIRE_FLAME, l.clone().add(0, 0.5, 0), 3, 5, 0.2, 5, 0.02);
        }
        if (phase >= 1 && tick % 5 == 0) p.spawnParticle(Particle.LAVA, l.clone().add(0, 1, 0), 3, 5, 1, 5, 0);
        // expanding crimson shock rings
        if (tick % 18 == 0 && tick < total - 25) {
            double ringR = 2;
            for (int i = 0; i < 60; i++) {
                double a = i * Math.PI * 2 / 60;
                p.spawnParticle(Particle.DUST, l.clone().add(Math.cos(a) * ringR, 0.3, Math.sin(a) * ringR), 1, 0, 0, 0, 0, red);
            }
            for (int rr = 4; rr <= 16; rr += 3) {
                for (int i = 0; i < 40; i++) {
                    double a = i * Math.PI * 2 / 40;
                    p.spawnParticle(Particle.DUST, l.clone().add(Math.cos(a) * rr, 0.3, Math.sin(a) * rr), 1, 0, 0, 0, 0, red);
                }
            }
            p.playSound(l, Sound.BLOCK_PORTAL_AMBIENT, SoundCategory.AMBIENT, 1.2f, 0.5f);
        }
    }

    private void vignette(Run r, double intensity) {
        Player p = r.p;
        WorldBorder b = Bukkit.createWorldBorder();
        Location l = p.getLocation();
        b.setCenter(l.getX(), l.getZ());
        b.setSize(2000);
        b.setWarningDistance((int) Math.min(25_000_000, 1000 / Math.max(0.02, 1.0 - intensity * 0.95)));
        b.setSize(1999.9, 100000);
        p.setWorldBorder(b);
        r.vignette = true;
    }

    private void end(Player p, boolean silent) {
        Run r = active.remove(p.getUniqueId());
        if (r == null) return;
        if (r.task != null) r.task.cancel();
        r.fx.clear();
        if (!p.isOnline()) return;
        if (r.vignette) p.setWorldBorder(null);
        for (PotionEffectType t : TOUCHED) p.removePotionEffect(t);
        for (PotionEffect e : r.saved.values()) p.addPotionEffect(e);
        if (silent) p.clearTitle();
    }

    public void shutdown() {
        for (UUID id : new ArrayList<>(active.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) end(p, true);
        }
        active.clear();
    }
}
