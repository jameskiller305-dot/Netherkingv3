package dev.netherking.build;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Lightable;
import org.bukkit.block.data.type.Switch;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.BoundingBox;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

public final class DoorManager implements Listener {

    public record Spec(String id, UUID world, int cx, int cy, int cz, int radius, int lift,
                       List<int[]> buttons, List<int[]> lamps) {
    }

    private record P(int x, int y, int z) {
    }

    private static final int STEP_TICKS = 4;
    private static final double TURNS = 1.5;

    private final JavaPlugin plugin;
    private final File file;
    private final Map<String, Door> doors = new LinkedHashMap<>();

    public DoorManager(JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "doors.yml");
    }

    public void load() {
        doors.clear();
        if (!file.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = y.getConfigurationSection("doors");
        if (root == null) return;
        for (String id : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(id);
            if (s == null) continue;
            Spec spec = new Spec(id, UUID.fromString(s.getString("world", "")), s.getInt("cx"), s.getInt("cy"), s.getInt("cz"),
                    s.getInt("radius", 7), s.getInt("lift", 15), parse(s.getStringList("buttons")), parse(s.getStringList("lamps")));
            Door d = new Door(spec);
            d.open = s.getBoolean("open", false);
            doors.put(id, d);
            if (s.contains("pending")) {
                boolean target = s.getBoolean("pending");
                if (Bukkit.getWorld(spec.world()) != null) d.snap(target);
            }
        }
    }

    private static List<int[]> parse(List<String> in) {
        List<int[]> out = new ArrayList<>();
        for (String s : in) {
            String[] p = s.split(",");
            out.add(new int[]{Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim()), Integer.parseInt(p[2].trim())});
        }
        return out;
    }

    private static List<String> format(List<int[]> in) {
        List<String> out = new ArrayList<>();
        for (int[] a : in) out.add(a[0] + "," + a[1] + "," + a[2]);
        return out;
    }

    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (Door d : doors.values()) {
            String p = "doors." + d.spec.id() + ".";
            y.set(p + "world", d.spec.world().toString());
            y.set(p + "cx", d.spec.cx());
            y.set(p + "cy", d.spec.cy());
            y.set(p + "cz", d.spec.cz());
            y.set(p + "radius", d.spec.radius());
            y.set(p + "lift", d.spec.lift());
            y.set(p + "open", d.open);
            if (d.pending != null) y.set(p + "pending", d.pending);
            y.set(p + "buttons", format(d.spec.buttons()));
            y.set(p + "lamps", format(d.spec.lamps()));
        }
        try {
            plugin.getDataFolder().mkdirs();
            y.save(file);
        } catch (IOException ex) {
            plugin.getLogger().log(Level.SEVERE, "Could not save doors.yml", ex);
        }
    }

    public void register(Spec spec) {
        Door d = new Door(spec);
        doors.put(spec.id(), d);
        save();
    }

    public List<String> ids() {
        return new ArrayList<>(doors.keySet());
    }

    public String describe(String id) {
        Door d = doors.get(id);
        if (d == null) return null;
        return id + ": " + (d.busy ? "moving" : d.open ? "open" : "closed") + " at " + d.spec.cx() + "," + d.spec.cy() + "," + d.spec.cz();
    }

    public boolean set(String id, boolean open, Player by) {
        Door d = doors.get(id);
        if (d == null || d.busy || d.open == open) return false;
        d.toggle(by);
        return true;
    }

    public boolean repair(String id) {
        Door d = doors.get(id);
        if (d == null) return false;
        d.cancelAnimation();
        d.restoreControls();
        d.snap(d.open);
        return true;
    }

    public void shutdown() {
        for (Door d : doors.values()) if (d.busy) d.finishNow();
        save();
    }

    @EventHandler(ignoreCancelled = false)
    public void onInteract(PlayerInteractEvent ev) {
        if (ev.getAction() != Action.RIGHT_CLICK_BLOCK || ev.getHand() != EquipmentSlot.HAND) return;
        Block b = ev.getClickedBlock();
        if (b == null || !Tag.BUTTONS.isTagged(b.getType())) return;
        for (Door d : doors.values()) {
            if (!d.spec.world().equals(b.getWorld().getUID())) continue;
            for (int[] p : d.spec.buttons()) {
                if (p[0] == b.getX() && p[1] == b.getY() && p[2] == b.getZ()) {
                    if (!ev.getPlayer().hasPermission("netherking.door.use")) return;
                    if (d.busy) {
                        ev.getPlayer().sendActionBar(net.kyori.adventure.text.Component.text("The vault door is already moving."));
                        return;
                    }
                    d.toggle(ev.getPlayer());
                    return;
                }
            }
        }
    }

    /**
     * The vault door. It is a disc of REAL blocks: the server places and removes the blocks itself every
     * couple of ticks while the disc rises into the wall and the pattern on its face spins. Real blocks are
     * sent to every client the same way, so Java and Bedrock players see the same synchronized, solid,
     * mechanical door (no display entities, no client-side tricks).
     */
    private final class Door {
        final Spec spec;
        boolean open;
        boolean busy;
        Boolean pending;
        private final List<int[]> cells = new ArrayList<>();
        private final Map<Material, BlockData> cache = new java.util.EnumMap<>(Material.class);
        private BukkitTask task;
        private int curK;
        private boolean target;

        Door(Spec spec) {
            this.spec = spec;
            int r = spec.radius();
            double lim = (r + 0.5) * (r + 0.5);
            for (int dz = -1; dz <= 1; dz++)
                for (int dy = -r; dy <= r; dy++)
                    for (int dx = -r; dx <= r; dx++) {
                        if (dx * dx + dy * dy > lim) continue;
                        cells.add(new int[]{dx, dy, dz});
                    }
        }

        private double phi(double k) {
            return 2 * Math.PI * TURNS * k / spec.lift();
        }

        private Material pattern(int dx, int dy, int dz, double phi) {
            if (dz == 0) return Material.BLACKSTONE;
            double c = Math.cos(phi), sn = Math.sin(phi);
            double u = dx * c + dy * sn;
            double v = -dx * sn + dy * c;
            int r2 = dx * dx + dy * dy;
            double ang = Math.atan2(v, u);
            if (r2 > 42) return Math.sin(ang * 12) > 0 ? Material.CHISELED_POLISHED_BLACKSTONE : Material.GILDED_BLACKSTONE;
            if (r2 >= 25) {
                boolean spoke = Math.abs(u) < 0.75 || Math.abs(v) < 0.75 || Math.abs(Math.abs(u) - Math.abs(v)) < 0.8;
                return spoke ? Material.RED_NETHER_BRICKS : Material.POLISHED_BLACKSTONE_BRICKS;
            }
            if (r2 > 6) return Math.sin(ang * 8) > 0 ? Material.CRYING_OBSIDIAN : Material.NETHERITE_BLOCK;
            return ((dx + dy) & 1) == 0 ? Material.GILDED_BLACKSTONE : Material.SHROOMLIGHT;
        }

        private World world() {
            return Bukkit.getWorld(spec.world());
        }

        private Set<P> covered(int k) {
            Set<P> s = new HashSet<>();
            for (int[] c : cells) s.add(new P(spec.cx() + c[0], spec.cy() + c[1] + k, spec.cz() + c[2]));
            return s;
        }

        /** Places the whole disc at lift k with its face rotated to phi. Unchanged blocks send nothing. */
        private void placeReal(World w, int k, double phi) {
            for (int[] c : cells) {
                BlockData d = cache.computeIfAbsent(pattern(c[0], c[1], c[2], phi), Material::createBlockData);
                Block b = w.getBlockAt(spec.cx() + c[0], spec.cy() + c[1] + k, spec.cz() + c[2]);
                if (!b.getBlockData().equals(d)) b.setBlockData(d, false);
            }
        }

        private void clearShaft(World w) {
            int r = spec.radius();
            for (int dz = -1; dz <= 1; dz++)
                for (int dx = -r; dx <= r; dx++)
                    for (int y = spec.cy() - r; y <= spec.cy() + r + spec.lift(); y++)
                        w.getBlockAt(spec.cx() + dx, y, spec.cz() + dz).setType(Material.AIR, false);
        }

        private void lamps(World w, boolean lit) {
            for (int[] p : spec.lamps()) {
                Block b = w.getBlockAt(p[0], p[1], p[2]);
                if (b.getType() != Material.REDSTONE_LAMP) continue;
                Lightable l = (Lightable) b.getBlockData();
                l.setLit(lit);
                b.setBlockData(l, false);
            }
        }

        /** Puts back missing buttons and lamps, including in vaults generated before they were protected. */
        void restoreControls() {
            World w = world();
            if (w == null) return;
            for (int[] p : spec.buttons()) {
                Block b = w.getBlockAt(p[0], p[1], p[2]);
                if (b.getType() == Material.POLISHED_BLACKSTONE_BUTTON) continue;
                Switch s = (Switch) Material.POLISHED_BLACKSTONE_BUTTON.createBlockData();
                s.setFace(Switch.Face.WALL);
                s.setFacing(p[2] > spec.cz() ? BlockFace.SOUTH : BlockFace.NORTH);
                b.setBlockData(s, false);
            }
            for (int[] p : spec.lamps()) {
                // older vaults recorded the lamps one block deep, behind the ornament ring
                if (Math.abs(p[2] - spec.cz()) == 3) p[2] += Integer.signum(p[2] - spec.cz());
                Block b = w.getBlockAt(p[0], p[1], p[2]);
                if (b.getType() != Material.REDSTONE_LAMP) b.setType(Material.REDSTONE_LAMP, false);
            }
        }

        void snap(boolean toOpen) {
            World w = world();
            if (w == null) return;
            clearShaft(w);
            int k = toOpen ? spec.lift() : 0;
            placeReal(w, k, phi(k));
            lamps(w, toOpen);
            open = toOpen;
            pending = null;
            busy = false;
            save();
        }

        void cancelAnimation() {
            if (task != null) task.cancel();
            task = null;
            busy = false;
        }

        void finishNow() {
            if (task != null) task.cancel();
            task = null;
            snap(target);
        }

        void toggle(Player by) {
            World w = world();
            if (w == null || busy) return;
            busy = true;
            target = !open;
            pending = target;
            save();
            final int lift = spec.lift();
            final int k0 = open ? lift : 0;
            final int kt = target ? lift : 0;
            final int dir = target ? 1 : -1;
            final int steps = Math.abs(kt - k0);
            Location center = new Location(w, spec.cx() + 0.5, spec.cy() + 0.5 + lift / 2.0, spec.cz() + 0.5);
            w.playSound(center, Sound.BLOCK_BEACON_ACTIVATE, SoundCategory.BLOCKS, 3f, 0.5f);
            curK = k0;
            task = new BukkitRunnable() {
                int tick;

                @Override
                public void run() {
                    tick++;
                    if (tick < 3) return;
                    int t = tick - 3;
                    int moved = Math.min(steps, t / STEP_TICKS);
                    int nk = k0 + dir * moved;
                    double kf = Math.min(steps, t / (double) STEP_TICKS);
                    double kk = k0 + dir * kf;
                    if (nk != curK) {
                        advance(w, curK, nk, phi(kk));
                        curK = nk;
                        w.playSound(center, Sound.BLOCK_PISTON_EXTEND, SoundCategory.BLOCKS, 3f, 0.6f);
                    } else if (t % 2 == 0) {
                        placeReal(w, curK, phi(kk));
                    }
                    if (t % 6 == 0) w.playSound(center, Sound.BLOCK_GRINDSTONE_USE, SoundCategory.BLOCKS, 2f, 0.5f);
                    if (t >= steps * STEP_TICKS + 4) {
                        cancel();
                        task = null;
                        clearShaft(w);
                        placeReal(w, kt, phi(kt));
                        lamps(w, target);
                        open = target;
                        pending = null;
                        busy = false;
                        save();
                        w.playSound(center, Sound.BLOCK_ANVIL_LAND, SoundCategory.BLOCKS, 3f, 0.5f);
                        w.playSound(center, Sound.BLOCK_BEACON_DEACTIVATE, SoundCategory.BLOCKS, 3f, 0.6f);
                    }
                }
            }.runTaskTimer(plugin, 1L, 1L);
        }

        private void advance(World w, int k, int nk, double phi) {
            Set<P> old = covered(k);
            Set<P> neu = covered(nk);
            List<P> added = new ArrayList<>();
            for (P p : neu) if (!old.contains(p)) added.add(p);
            evict(w, added);
            for (P p : old) if (!neu.contains(p)) w.getBlockAt(p.x(), p.y(), p.z()).setType(Material.AIR, false);
            placeReal(w, nk, phi);
        }

        private void evict(World w, List<P> added) {
            if (added.isEmpty()) return;
            int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
            for (P p : added) {
                minX = Math.min(minX, p.x());
                maxX = Math.max(maxX, p.x());
                minY = Math.min(minY, p.y());
                maxY = Math.max(maxY, p.y());
            }
            BoundingBox area = new BoundingBox(minX - 1, minY - 1, spec.cz() - 2, maxX + 2, maxY + 2, spec.cz() + 3);
            for (Entity en : w.getNearbyEntities(area)) {
                BoundingBox bb = en.getBoundingBox();
                boolean hit = false;
                for (P p : added) {
                    if (bb.overlaps(new BoundingBox(p.x(), p.y(), p.z(), p.x() + 1, p.y() + 1, p.z() + 1))) {
                        hit = true;
                        break;
                    }
                }
                if (!hit) continue;
                Location l = en.getLocation();
                double tz = l.getZ() < spec.cz() + 0.5 ? spec.cz() - 3.5 : spec.cz() + 4.5;
                l.setZ(tz);
                en.teleport(l);
                en.setVelocity(new org.bukkit.util.Vector(0, 0, 0));
            }
        }
    }
}
