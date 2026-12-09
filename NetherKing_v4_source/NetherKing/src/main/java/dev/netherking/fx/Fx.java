package dev.netherking.fx;

import org.bukkit.Particle;
import org.bukkit.World;

/**
 * Particle helper. Particles sent normally are only drawn within 32 blocks of the viewer; the god, the beam,
 * the mountains and the meteors are far bigger than that, so the large effects are sent with the distance
 * limiter overridden. Counts are kept modest at the call sites.
 */
public final class Fx {

    private Fx() {
    }

    public static <T> void p(World w, Particle part, double x, double y, double z, int count, double ox, double oy, double oz, double extra, T data) {
        w.spawnParticle(part, x, y, z, count, ox, oy, oz, extra, data, true);
    }

    public static void p(World w, Particle part, double x, double y, double z, int count, double ox, double oy, double oz, double extra) {
        w.spawnParticle(part, x, y, z, count, ox, oy, oz, extra, null, true);
    }
}
