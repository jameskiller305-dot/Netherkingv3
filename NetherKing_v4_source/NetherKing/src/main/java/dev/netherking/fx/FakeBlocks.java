package dev.netherking.fx;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Client-side ("fake") block layer. The server never changes the real world; it only tells nearby players
 * to draw different blocks. Block updates are the one thing that every client, Java and Bedrock (through
 * Geyser), renders the same way, so statues, orbs and beams built from them are seen by everyone at once.
 */
public final class FakeBlocks {

    private final World world;
    private final Map<Long, BlockData> current = new HashMap<>();
    private final Set<UUID> viewers = new HashSet<>();
    private final ArrayDeque<Long> queue = new ArrayDeque<>();
    private final Map<UUID, ArrayDeque<Long>> catchUp = new HashMap<>();
    private long[] refreshKeys = new long[0];
    private int refreshIdx;

    public FakeBlocks(World world) {
        this.world = world;
    }

    public static long pos(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (long) ((y + 64) & 0xFFF);
    }

    public static int px(long p) {
        return (int) (((p >>> 38) & 0x3FFFFFF) << 6) >> 6;
    }

    public static int pz(long p) {
        return (int) (((p >>> 12) & 0x3FFFFFF) << 6) >> 6;
    }

    public static int py(long p) {
        return (int) (p & 0xFFF) - 64;
    }

    public int size() {
        return current.size();
    }

    /** Number of block changes still waiting to be sent; callers skip animation steps while this is high. */
    public int pending() {
        return queue.size();
    }

    /** Players of {@code world} within {@code radius} blocks (horizontally) of x/z. */
    public static List<Player> playersNear(World world, double x, double z, double radius) {
        List<Player> out = new ArrayList<>();
        double r2 = radius * radius;
        for (Player p : world.getPlayers()) {
            double dx = p.getLocation().getX() - x, dz = p.getLocation().getZ() - z;
            if (dx * dx + dz * dz <= r2) out.add(p);
        }
        return out;
    }

    /** Replaces the full set of fake blocks. Only differences are queued for sending. */
    public void apply(Map<Long, BlockData> desired) {
        for (Map.Entry<Long, BlockData> en : desired.entrySet()) {
            BlockData old = current.get(en.getKey());
            if (old == null || !old.equals(en.getValue())) {
                current.put(en.getKey(), en.getValue());
                queue.add(en.getKey());
            }
        }
        List<Long> gone = null;
        for (Long k : current.keySet()) {
            if (!desired.containsKey(k)) {
                if (gone == null) gone = new ArrayList<>();
                gone.add(k);
            }
        }
        if (gone != null) {
            for (Long k : gone) {
                current.remove(k);
                queue.add(k);
            }
        }
    }

    /** Sets who can see the fake blocks. New viewers receive everything; leavers get the real world back. */
    public void setViewers(Collection<? extends Player> now) {
        Set<UUID> next = new HashSet<>();
        for (Player p : now) if (p.isOnline() && p.getWorld().equals(world)) next.add(p.getUniqueId());
        for (UUID id : next) {
            if (viewers.contains(id)) continue;
            ArrayDeque<Long> q = new ArrayDeque<>(current.keySet());
            catchUp.put(id, q);
        }
        for (UUID id : new ArrayList<>(viewers)) {
            if (next.contains(id)) continue;
            Player p = Bukkit.getPlayer(id);
            catchUp.remove(id);
            if (p != null && p.isOnline() && p.getWorld().equals(world)) {
                for (Long k : current.keySet()) sendReal(p, k);
            }
        }
        viewers.clear();
        viewers.addAll(next);
    }

    /** Sends up to {@code budget} queued changes this tick. */
    public void flush(int budget) {
        if (viewers.isEmpty()) {
            queue.clear();
            return;
        }
        List<Player> online = new ArrayList<>();
        for (UUID id : viewers) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline() && p.getWorld().equals(world)) online.add(p);
        }
        int left = budget;
        for (Map.Entry<UUID, ArrayDeque<Long>> en : catchUp.entrySet()) {
            Player p = Bukkit.getPlayer(en.getKey());
            ArrayDeque<Long> q = en.getValue();
            int n = Math.max(200, budget / 2);
            while (p != null && n-- > 0 && !q.isEmpty()) {
                long k = q.poll();
                BlockData d = current.get(k);
                if (d != null) send(p, k, d);
            }
        }
        catchUp.values().removeIf(ArrayDeque::isEmpty);
        while (left-- > 0 && !queue.isEmpty()) {
            long k = queue.poll();
            BlockData d = current.get(k);
            for (Player p : online) {
                if (d != null) send(p, k, d);
                else sendReal(p, k);
            }
        }
    }

    /** Re-sends a slice of the current blocks; keeps them correct when a client reloads a chunk. */
    public void refresh(int count) {
        if (viewers.isEmpty() || current.isEmpty()) return;
        if (refreshIdx >= refreshKeys.length) {
            refreshKeys = new long[current.size()];
            int i = 0;
            for (Long k : current.keySet()) refreshKeys[i++] = k;
            refreshIdx = 0;
        }
        for (int n = 0; n < count && refreshIdx < refreshKeys.length; n++) {
            long k = refreshKeys[refreshIdx++];
            if (!current.containsKey(k)) continue;
            queue.add(k);
        }
    }

    /** Restores the real world for everyone and forgets every fake block. */
    public void clear() {
        List<Player> online = new ArrayList<>();
        for (UUID id : viewers) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline() && p.getWorld().equals(world)) online.add(p);
        }
        for (Long k : current.keySet()) for (Player p : online) sendReal(p, k);
        current.clear();
        queue.clear();
        catchUp.clear();
        viewers.clear();
    }

    private void send(Player p, long k, BlockData d) {
        p.sendBlockChange(new Location(world, px(k), py(k), pz(k)), d);
    }

    private void sendReal(Player p, long k) {
        int x = px(k), y = py(k), z = pz(k);
        if (!world.isChunkLoaded(x >> 4, z >> 4)) return;
        p.sendBlockChange(new Location(world, x, y, z), world.getBlockAt(x, y, z).getBlockData());
    }
}
