package dev.netherking.shard;

import dev.netherking.NetherKingPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

/**
 * Directs everything that follows the beam as one connected sequence:
 * corruption wave -> crimson mountains rise -> meteor shower.
 * Each phase starts the moment the previous one reports completion; aborting stops whichever is running and
 * releases every chunk ticket, fake block and effect it created.
 */
public final class Apocalypse {

    private static final Set<Apocalypse> RUNNING = new HashSet<>();

    private final NetherKingPlugin plugin;
    private final World world;
    private final int cx, cz;
    private final UUID caster;
    private final List<Chunk> held = new ArrayList<>();
    private Corruption corruption;
    private Mountains mountains;
    private Meteors meteors;
    private boolean skyPhase;
    private boolean ended;

    Apocalypse(NetherKingPlugin plugin, World world, int cx, int cz, UUID caster) {
        this.plugin = plugin;
        this.world = world;
        this.cx = cx;
        this.cz = cz;
        this.caster = caster;
    }

    /**
     * Admin test for the meteor damage benchmark. mode "impact" detonates one meteor-style explosion at the
     * targeted block (nobody is exempt); mode "tntcart" sets off a real TNT minecart with a fully drawn flaming arrow
     * at the same spot. Stand at the same distance for each and compare the damage you take.
     */
    public static String testMeteor(Player p, String mode, double power) {
        RayTraceResult r = p.getWorld().rayTraceBlocks(p.getEyeLocation(), p.getEyeLocation().getDirection(), 80, FluidCollisionMode.NEVER, true);
        if (r == null) return "Look at a block within 80 blocks.";
        Location at = r.getHitPosition().toLocation(p.getWorld()).add(0, 0.1, 0);
        if (mode.equalsIgnoreCase("tntcart")) {
            Meteors.testTntCart(p.getWorld(), at, p.getEyeLocation().getDirection());
            return "TNT minecart and a fully drawn flaming arrow spawned (vanilla power 4.0 - 8.5).";
        }
        Meteors.testImpact(p.getWorld(), at, power);
        return "Meteor explosion at power " + power + " detonated.";
    }

    /** Aborts every running sequence (plugin disable, reload). */
    public static void abortAll() {
        for (Apocalypse a : new ArrayList<>(RUNNING)) a.abort();
        RUNNING.clear();
    }

    /** True once the mountains stand and the meteors are about to fall; the god sinks away then. */
    boolean mountainsDone() {
        return skyPhase || ended;
    }

    void start() {
        RUNNING.add(this);
        int coreRadius = Math.max(8, plugin.getConfig().getInt("corruption.diameter", 100) / 2);
        int reach = coreRadius + plugin.getConfig().getInt("mountains.base-radius-max", 19) + 18;
        List<CompletableFuture<Chunk>> futures = new ArrayList<>();
        for (int x = (cx - reach) >> 4; x <= (cx + reach) >> 4; x++)
            for (int z = (cz - reach) >> 4; z <= (cz + reach) >> 4; z++) {
                futures.add(world.getChunkAtAsync(x, z, true).thenApply(c -> {
                    c.addPluginChunkTicket(plugin);
                    synchronized (held) {
                        held.add(c);
                    }
                    return c;
                }));
            }
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                .thenRun(() -> Bukkit.getScheduler().runTask(plugin, this::wave))
                .exceptionally(ex -> {
                    plugin.getLogger().log(Level.SEVERE, "Could not load the area for the apocalypse", ex);
                    Bukkit.getScheduler().runTask(plugin, this::finish);
                    return null;
                });
    }

    private void announce(String title, String sub) {
        double r2 = Math.pow(plugin.getConfig().getInt("corruption.diameter", 100) / 2.0 + 140, 2);
        for (Player p : world.getPlayers()) {
            double dx = p.getLocation().getX() - cx, dz = p.getLocation().getZ() - cz;
            if (dx * dx + dz * dz > r2) continue;
            p.showTitle(Title.title(Component.text(title, NamedTextColor.DARK_RED), Component.text(sub, NamedTextColor.RED),
                    Title.Times.times(Duration.ofMillis(250), Duration.ofMillis(1800), Duration.ofMillis(600))));
        }
    }

    private void wave() {
        if (ended) return;
        if (!plugin.getConfig().getBoolean("corruption.enabled", true)) {
            mountainsPhase();
            return;
        }
        corruption = new Corruption(plugin, world, cx, cz, caster, () -> Bukkit.getScheduler().runTaskLater(plugin, this::mountainsPhase, 14L));
        corruption.start();
    }

    private void mountainsPhase() {
        if (ended) return;
        if (!plugin.getConfig().getBoolean("mountains.enabled", true)) {
            skyPhase();
            return;
        }
        announce("THE MOUNTAINS AWAKEN", "The land is remade in the god's image.");
        mountains = new Mountains(plugin, world, cx, cz, Math.max(8, plugin.getConfig().getInt("corruption.diameter", 100) / 2));
        mountains.start(this::skyPhase);
    }

    private void skyPhase() {
        if (ended) return;
        skyPhase = true;
        if (!plugin.getConfig().getBoolean("meteors.enabled", true)) {
            finish();
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (ended) return;
            meteors = new Meteors(plugin, world, cx, cz, Math.max(8, plugin.getConfig().getInt("corruption.diameter", 100) / 2), caster);
            meteors.start(this::finish);
        }, 24L);
    }

    private void finish() {
        if (ended) return;
        ended = true;
        RUNNING.remove(this);
        if (mountains != null) mountains.release();
        releaseChunks();
    }

    void abort() {
        if (ended) return;
        ended = true;
        RUNNING.remove(this);
        if (corruption != null) corruption.abort();
        if (mountains != null) mountains.abort();
        if (meteors != null) meteors.abort();
        releaseChunks();
    }

    private void releaseChunks() {
        synchronized (held) {
            for (Chunk c : held) c.removePluginChunkTicket(plugin);
            held.clear();
        }
    }
}
