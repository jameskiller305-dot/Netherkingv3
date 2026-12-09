package dev.netherking.shard;

import org.bukkit.Bukkit;
import org.bukkit.ExplosionResult;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.event.entity.EntityExplodeEvent;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Lets region-protection plugins veto block changes: candidate blocks are offered through an
 * EntityExplodeEvent exactly as the corruption always did, and only the blocks left in the list are used.
 */
final class Guard implements AutoCloseable {

    private final World world;
    private final BlockDisplay source;

    Guard(World world, Location where) {
        this.world = world;
        this.source = world.spawn(where, BlockDisplay.class, e -> {
            e.setBlock(Material.AIR.createBlockData());
            e.setPersistent(false);
        });
    }

    static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xFFFFFFFFL);
    }

    /** Returns the x/z keys of the blocks that nobody vetoed. */
    Set<Long> allowed(List<Block> blocks, Location centre) {
        Set<Long> out = new HashSet<>();
        if (blocks.isEmpty()) return out;
        EntityExplodeEvent ev = new EntityExplodeEvent(source, centre, blocks, 0f, ExplosionResult.DESTROY);
        Bukkit.getPluginManager().callEvent(ev);
        if (ev.isCancelled()) return out;
        for (Block b : ev.blockList()) out.add(key(b.getX(), b.getZ()));
        return out;
    }

    @Override
    public void close() {
        if (source != null && source.isValid()) source.remove();
    }
}
