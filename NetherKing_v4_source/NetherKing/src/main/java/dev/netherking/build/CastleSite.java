package dev.netherking.build;

import org.bukkit.Material;
import org.bukkit.World;

/**
 * Chooses the ground level for a castle so the whole structure fits inside the world, and under (or over) a
 * Nether bedrock ceiling without ever cutting into it.
 *
 * @param baseY     ground level of the castle; every structure and decoration is placed relative to this
 * @param lowest    lowest Y the build may touch
 * @param highest   highest Y the build may touch
 * @param nether    true for Nether-type worlds, where terrain is not read from the world's height map
 * @param aboveRoof true when the castle stands on top of the Nether ceiling
 * @param problem   null if the castle fits, otherwise the reason it does not
 */
public record CastleSite(int baseY, int lowest, int highest, boolean nether, boolean aboveRoof, String problem) {

    /** blocks used below ground level: the floor of the lava moat */
    public static final int BELOW = 6;
    /** blocks used above ground level: the lightning rod on the central spire */
    public static final int ABOVE = 131;
    public static final int HEIGHT = BELOW + ABOVE + 1;

    public boolean fits() {
        return problem == null;
    }

    /**
     * @param x      centre of the build
     * @param z      centre of the build
     * @param wanted preferred ground level (the block the player stands on)
     */
    public static CastleSite find(World w, int x, int z, int wanted) {
        int min = w.getMinHeight();
        int max = w.getMaxHeight();
        boolean nether = w.getEnvironment() == World.Environment.NETHER;

        // read the bedrock floor and ceiling from the chunk the player is standing in
        int floorTop = Integer.MIN_VALUE;
        int roofLow = Integer.MAX_VALUE;
        int roofHigh = Integer.MIN_VALUE;
        int roofColumns = 0;
        int x0 = x & ~15;
        int z0 = z & ~15;
        for (int dx = 0; dx < 16; dx++)
            for (int dz = 0; dz < 16; dz++) {
                boolean roofed = false;
                for (int y = min; y < max; y++) {
                    if (w.getBlockAt(x0 + dx, y, z0 + dz).getType() != Material.BEDROCK) continue;
                    if (y < min + 8) {
                        floorTop = Math.max(floorTop, y);
                    } else if (nether && y >= min + 32) {
                        roofed = true;
                        roofLow = Math.min(roofLow, y);
                        roofHigh = Math.max(roofHigh, y);
                    }
                }
                if (roofed) roofColumns++;
            }
        int lowest = floorTop == Integer.MIN_VALUE ? min : floorTop == min ? min + 1 : Math.max(floorTop + 1, min + 5);

        if (roofColumns < 128) {
            CastleSite s = slot(lowest, max - 1, wanted, nether, false);
            if (s != null) return s;
            return none(nether, "This world has room from Y " + lowest + " to " + (max - 1) + " (" + (max - lowest) + " blocks).");
        }

        roofLow = Math.min(roofLow, roofHigh - 4);   // the natural ceiling is five ragged layers thick
        CastleSite under = slot(lowest, roofLow - 1, wanted, true, false);
        CastleSite over = slot(roofHigh + 1, max - 1, wanted, true, true);
        CastleSite pick = wanted > roofHigh ? (over != null ? over : under) : (under != null ? under : over);
        if (pick != null) return pick;
        return none(true, "Under the bedrock ceiling there are " + Math.max(0, roofLow - lowest) + " blocks (Y " + lowest + " to " + (roofLow - 1)
                + "), above it " + Math.max(0, max - 1 - roofHigh) + " (Y " + (roofHigh + 1) + " to " + (max - 1) + ").");
    }

    private static CastleSite slot(int lowest, int highest, int wanted, boolean nether, boolean aboveRoof) {
        if (highest - lowest + 1 < HEIGHT) return null;
        int base = Math.max(lowest + BELOW, Math.min(wanted, highest - ABOVE));
        return new CastleSite(base, lowest, highest, nether, aboveRoof, null);
    }

    private static CastleSite none(boolean nether, String detail) {
        return new CastleSite(0, 0, 0, nether, false,
                "The castle is " + HEIGHT + " blocks tall and does not fit here. " + detail + " Nothing was changed.");
    }
}
