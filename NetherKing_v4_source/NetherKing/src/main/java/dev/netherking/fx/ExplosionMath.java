package dev.netherking.fx;

import java.util.Random;

/**
 * Vanilla explosion damage maths (Explosion#explode), kept free of Bukkit so it can be unit tested.
 *
 * Benchmark used for the meteors: a TNT minecart set off by a fully drawn, flaming arrow. Vanilla
 * MinecartTNT#explode(speed^2) uses power = 4.0 + random * 1.5 * min(sqrt(speed^2), 5.0). A fully drawn bow
 * fires at 3.0 blocks/tick, so the power is uniformly 4.0 .. 8.5 (mean 6.25).
 */
public final class ExplosionMath {

    public static final double ARROW_SPEED_FULL_DRAW = 3.0;

    private ExplosionMath() {
    }

    public static double minecartPowerMin() {
        return 4.0;
    }

    public static double minecartPowerMax() {
        return 4.0 + 1.5 * Math.min(ARROW_SPEED_FULL_DRAW, 5.0);
    }

    /** One roll of the TNT-minecart-hit-by-flaming-arrow power. */
    public static double rollMinecartPower(Random rnd) {
        return 4.0 + rnd.nextDouble() * 1.5 * Math.min(ARROW_SPEED_FULL_DRAW, 5.0);
    }

    /** Damage before armour/enchantment reduction for a target {@code distance} blocks from the centre. */
    public static double rawDamage(double power, double distance, double exposure) {
        double q = power * 2.0;
        double d = distance / q;
        if (d > 1.0) return 0;
        double impact = (1.0 - d) * exposure;
        return (int) ((impact * impact + impact) / 2.0 * 7.0 * q + 1.0);
    }

    /** Knockback strength (blocks/tick, before resistance) for the same inputs. */
    public static double knockback(double power, double distance, double exposure) {
        double q = power * 2.0;
        double d = distance / q;
        if (d > 1.0) return 0;
        return (1.0 - d) * exposure;
    }
}
