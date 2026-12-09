package dev.netherking.build;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

public final class BuildJob {

    public interface Terrain {
        void column(Chunk chunk, int x, int z);
    }

    private static final int LOOKAHEAD = 4;

    private final JavaPlugin plugin;
    private final String label;
    private final Editor ed;
    private final Terrain terrain;
    private final CommandSender requester;
    private final Runnable onDone;
    private final World world;
    private final long budgetNanos;
    private final List<Long> order = new ArrayList<>();
    private final ArrayDeque<CompletableFuture<Chunk>> pending = new ArrayDeque<>();
    private final ArrayDeque<Long> pendingKeys = new ArrayDeque<>();
    private int next;
    private Chunk cur;
    private long curKey;
    private int stage;
    private int col;
    private int idx;
    private int completed;
    private int errors;
    private int lastReported = -1;
    private long startedAt;
    private BukkitTask task;
    private boolean cancelled;
    private boolean finished;

    public BuildJob(JavaPlugin plugin, String label, Editor ed, Terrain terrain, int[] bounds,
                    CommandSender requester, Runnable onDone) {
        this.plugin = plugin;
        this.label = label;
        this.ed = ed;
        this.terrain = terrain;
        this.requester = requester;
        this.onDone = onDone;
        this.world = ed.world;
        this.budgetNanos = Math.max(1, plugin.getConfig().getInt("build.budget-ms-per-tick", 8)) * 1_000_000L;
        Set<Long> keys = new HashSet<>(ed.ops.keySet());
        keys.addAll(ed.post.keySet());
        if (terrain != null && bounds != null) {
            for (int cx = bounds[0] >> 4; cx <= bounds[2] >> 4; cx++)
                for (int cz = bounds[1] >> 4; cz <= bounds[3] >> 4; cz++)
                    keys.add(Editor.key(cx, cz));
        }
        order.addAll(keys);
        long mx = 0, mz = 0;
        for (long k : order) {
            mx += (int) k;
            mz += (int) (k >> 32);
        }
        final double ccx = order.isEmpty() ? 0 : mx / (double) order.size();
        final double ccz = order.isEmpty() ? 0 : mz / (double) order.size();
        order.sort(Comparator.comparingDouble(k -> {
            double dx = (int) (long) k - ccx;
            double dz = (int) (k >> 32) - ccz;
            return dx * dx + dz * dz;
        }));
    }

    public int total() {
        return order.size();
    }

    public int completed() {
        return completed;
    }

    public String label() {
        return label;
    }

    public void start() {
        startedAt = System.currentTimeMillis();
        plugin.getLogger().info(label + ": " + order.size() + " chunks, " + ed.count() + " block operations queued.");
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    public void cancel() {
        if (finished) return;
        cancelled = true;
        finish(false);
    }

    private void request() {
        while (pending.size() < LOOKAHEAD && next < order.size()) {
            long key = order.get(next++);
            pendingKeys.add(key);
            pending.add(world.getChunkAtAsync((int) key, (int) (key >> 32), true).thenApply(c -> {
                c.addPluginChunkTicket(plugin);
                return c;
            }));
        }
    }

    private void tick() {
        if (finished) return;
        long deadline = System.nanoTime() + budgetNanos;
        try {
            while (System.nanoTime() < deadline) {
                if (cur == null) {
                    request();
                    CompletableFuture<Chunk> f = pending.peek();
                    if (f == null) {
                        finish(true);
                        return;
                    }
                    if (!f.isDone()) return;
                    pending.poll();
                    curKey = pendingKeys.poll();
                    cur = f.join();
                    stage = 0;
                    col = 0;
                    idx = 0;
                }
                if (step(deadline)) {
                    cur.removePluginChunkTicket(plugin);
                    cur = null;
                    completed++;
                    report();
                }
            }
        } catch (Throwable t) {
            errors++;
            plugin.getLogger().log(Level.SEVERE, label + ": error while applying chunk " + (int) curKey + "," + (int) (curKey >> 32), t);
            if (cur != null) {
                cur.removePluginChunkTicket(plugin);
                cur = null;
                completed++;
            }
        }
    }

    private boolean step(long deadline) {
        int cx = (int) curKey;
        int cz = (int) (curKey >> 32);
        if (stage == 0) {
            if (terrain != null) {
                while (col < 256) {
                    terrain.column(cur, (cx << 4) + (col & 15), (cz << 4) + (col >> 4));
                    col++;
                    if ((col & 3) == 0 && System.nanoTime() >= deadline) return false;
                }
            }
            stage = 1;
        }
        if (stage == 1) {
            Editor.Buf b = ed.ops.get(curKey);
            if (b != null) {
                int minY = ed.minY;
                while (idx < b.n) {
                    long v = b.a[idx++];
                    int lz = (int) (v & 15);
                    int lx = (int) ((v >> 4) & 15);
                    int y = (int) ((v >> 8) & 511) + minY;
                    BlockData d = ed.palette.get((int) (v >>> 17));
                    cur.getBlock(lx, y, lz).setBlockData(d, false);
                    if ((idx & 255) == 0 && System.nanoTime() >= deadline) return false;
                }
                ed.ops.remove(curKey);
            }
            stage = 2;
        }
        List<Runnable> p = ed.post.remove(curKey);
        if (p != null) {
            for (Runnable r : p) {
                try {
                    r.run();
                } catch (Throwable t) {
                    errors++;
                    plugin.getLogger().log(Level.WARNING, label + ": post-processing failed", t);
                }
            }
        }
        return true;
    }

    private void report() {
        int pct = order.isEmpty() ? 100 : completed * 100 / order.size();
        if (pct / 10 != lastReported / 10 || lastReported < 0) {
            lastReported = pct;
            String msg = label + ": " + pct + "% (" + completed + "/" + order.size() + " chunks)";
            plugin.getLogger().info(msg);
            if (requester != null && !(requester instanceof org.bukkit.command.ConsoleCommandSender))
                requester.sendMessage("§c" + msg);
        }
    }

    private void finish(boolean success) {
        if (finished) return;
        finished = true;
        if (task != null) task.cancel();
        for (CompletableFuture<Chunk> f : pending) {
            f.thenAccept(c -> c.removePluginChunkTicket(plugin));
        }
        pending.clear();
        if (cur != null) {
            cur.removePluginChunkTicket(plugin);
            cur = null;
        }
        long secs = (System.currentTimeMillis() - startedAt) / 1000;
        String msg;
        if (success && errors == 0) {
            if (plugin.getConfig().getBoolean("build.save-world-on-complete", true)) world.save();
            msg = label + " finished in " + secs + "s. Every chunk was applied without errors.";
            if (onDone != null) onDone.run();
        } else if (success) {
            msg = label + " finished in " + secs + "s with " + errors + " error(s). Check the console log; the structure may be incomplete.";
            if (onDone != null) onDone.run();
        } else {
            msg = label + " was cancelled after " + completed + "/" + order.size() + " chunks. The structure is incomplete.";
        }
        plugin.getLogger().info(msg);
        if (requester != null) requester.sendMessage("§c" + msg);
    }
}
