package dev.netherking.shard;

import dev.netherking.NetherKingPlugin;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemRarity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

public final class ShardManager implements Listener {

    private static final TextColor CRIMSON = TextColor.color(0xB0000F);
    private static final TextColor BRIGHT = TextColor.color(0xFF2038);

    private final NetherKingPlugin plugin;
    private final NamespacedKey key;
    private final File file;
    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private final Map<UUID, WrathAbility> active = new HashMap<>();
    private final Map<UUID, BossBar> bars = new HashMap<>();
    private final Set<Item> droppedShards = new HashSet<>();
    private BukkitTask uiTask;
    private int uiTick;

    public ShardManager(NetherKingPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "fallen_shard");
        this.file = new File(plugin.getDataFolder(), "cooldowns.yml");
    }

    public void start() {
        load();
        uiTask = Bukkit.getScheduler().runTaskTimer(plugin, this::updateUi, 5L, 5L);
    }

    public void shutdown() {
        if (uiTask != null) uiTask.cancel();
        for (WrathAbility a : new ArrayList<>(active.values())) a.abort();
        active.clear();
        for (Map.Entry<UUID, BossBar> en : bars.entrySet()) {
            Player p = Bukkit.getPlayer(en.getKey());
            if (p != null) p.hideBossBar(en.getValue());
        }
        bars.clear();
        save();
    }

    private void load() {
        cooldowns.clear();
        if (!file.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        for (String k : y.getKeys(false)) {
            try {
                cooldowns.put(UUID.fromString(k), y.getLong(k));
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, Long> en : cooldowns.entrySet())
            if (en.getValue() > now) y.set(en.getKey().toString(), en.getValue());
        try {
            plugin.getDataFolder().mkdirs();
            y.save(file);
        } catch (IOException ex) {
            plugin.getLogger().log(Level.SEVERE, "Could not save cooldowns.yml", ex);
        }
    }

    public ItemStack createShard() {
        ItemStack it = new ItemStack(Material.ECHO_SHARD);
        ItemMeta m = it.getItemMeta();
        m.displayName(Component.text("Shard of the Fallen Nether God", CRIMSON, TextDecoration.BOLD)
                .decoration(TextDecoration.ITALIC, false));
        m.lore(List.of(
                Component.text("A splinter of a dead god's crown.", NamedTextColor.DARK_RED).decoration(TextDecoration.ITALIC, true),
                Component.text("It remembers the fire that ended the world.", NamedTextColor.DARK_RED).decoration(TextDecoration.ITALIC, true),
                Component.empty(),
                Component.text("Ability: ", NamedTextColor.GRAY).append(Component.text("Wrath of the Fallen God", BRIGHT, TextDecoration.BOLD))
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("Right-click to summon the Nether King.", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("Cooldown: " + plugin.getConfig().getInt("shard.cooldown-minutes", 30) + " minutes", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false)));
        m.setEnchantmentGlintOverride(true);
        m.setMaxStackSize(1);
        m.setRarity(ItemRarity.EPIC);
        m.setItemModel(new NamespacedKey("netherking", "fallen_shard"));
        m.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        it.setItemMeta(m);
        return it;
    }

    public boolean isShard(ItemStack it) {
        if (it == null || it.getType() != Material.ECHO_SHARD || !it.hasItemMeta()) return false;
        return it.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    public long remainingMillis(UUID id) {
        Long exp = cooldowns.get(id);
        return exp == null ? 0 : Math.max(0, exp - System.currentTimeMillis());
    }

    public void resetCooldown(UUID id) {
        cooldowns.remove(id);
        save();
    }

    public boolean isActive(UUID id) {
        return active.containsKey(id);
    }

    void finished(UUID id) {
        active.remove(id);
    }

    private long cooldownMillis() {
        return plugin.getConfig().getLong("shard.cooldown-minutes", 30) * 60_000L;
    }

    public void activate(Player p) {
        if (!p.hasPermission("netherking.shard.use")) {
            p.sendActionBar(Component.text("You may not wield this artifact.", NamedTextColor.RED));
            return;
        }
        if (plugin.getConfig().getStringList("shard.disabled-worlds").contains(p.getWorld().getName())) {
            p.sendActionBar(Component.text("The shard is silent in this world.", NamedTextColor.RED));
            return;
        }
        if (active.containsKey(p.getUniqueId())) {
            p.sendActionBar(Component.text("The Wrath is already unfolding.", NamedTextColor.RED));
            return;
        }
        long rem = remainingMillis(p.getUniqueId());
        if (rem > 0) {
            p.sendActionBar(Component.text("The shard is dormant: " + format(rem), NamedTextColor.RED));
            return;
        }
        cooldowns.put(p.getUniqueId(), System.currentTimeMillis() + cooldownMillis());
        save();
        WrathAbility a = new WrathAbility(plugin, this, p);
        active.put(p.getUniqueId(), a);
        a.start();
    }

    static String format(long ms) {
        long s = (ms + 999) / 1000;
        return String.format("%02d:%02d", s / 60, s % 60);
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent ev) {
        if (ev.getAction() != Action.RIGHT_CLICK_AIR && ev.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (!isShard(ev.getItem())) return;
        ev.setCancelled(true);
        activate(ev.getPlayer());
    }

    @EventHandler
    public void onSpawn(ItemSpawnEvent ev) {
        if (isShard(ev.getEntity().getItemStack())) droppedShards.add(ev.getEntity());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent ev) {
        BossBar b = bars.remove(ev.getPlayer().getUniqueId());
        if (b != null) ev.getPlayer().hideBossBar(b);
    }

    private boolean holding(Player p) {
        return isShard(p.getInventory().getItemInMainHand()) || isShard(p.getInventory().getItemInOffHand());
    }

    private void updateUi() {
        uiTick++;
        for (Player p : Bukkit.getOnlinePlayers()) {
            boolean holds = holding(p);
            BossBar bar = bars.get(p.getUniqueId());
            if (!holds) {
                if (bar != null) {
                    p.hideBossBar(bar);
                    bars.remove(p.getUniqueId());
                }
                continue;
            }
            WrathAbility a = active.get(p.getUniqueId());
            long rem = remainingMillis(p.getUniqueId());
            float progress;
            Component status;
            if (a != null) {
                progress = a.progress();
                status = Component.text("CHARGING ", BRIGHT, TextDecoration.BOLD).append(Component.text(a.secondsLeft() + "s", NamedTextColor.WHITE));
            } else if (rem > 0) {
                progress = 1f - Math.min(1f, rem / (float) cooldownMillis());
                status = Component.text("COOLDOWN ", NamedTextColor.GRAY, TextDecoration.BOLD).append(Component.text(format(rem), NamedTextColor.WHITE));
            } else {
                progress = 1f;
                status = Component.text("READY", NamedTextColor.GREEN, TextDecoration.BOLD);
            }
            Component title = Component.text("✦ ", NamedTextColor.DARK_RED)
                    .append(Component.text("Shard of the Fallen Nether God", CRIMSON, TextDecoration.BOLD))
                    .append(Component.text(" ✦", NamedTextColor.DARK_RED));
            if (bar == null) {
                bar = BossBar.bossBar(title, progress, BossBar.Color.RED, BossBar.Overlay.NOTCHED_20);
                bars.put(p.getUniqueId(), bar);
                p.showBossBar(bar);
            } else {
                bar.name(title);
                bar.progress(Math.max(0f, Math.min(1f, progress)));
            }
            p.sendActionBar(Component.text("Wrath of the Fallen God ", BRIGHT).append(Component.text("▸ ", NamedTextColor.DARK_RED)).append(status));
            aura(p.getLocation().add(0, 1.0, 0));
        }
        droppedShards.removeIf(i -> !i.isValid());
        for (Item i : droppedShards) aura(i.getLocation().add(0, 0.4, 0));
    }

    private void aura(Location c) {
        // pulsing, orbiting crimson aura (plain particles: visible to Java and Bedrock players alike)
        double pulse = 0.5 + 0.5 * Math.sin(uiTick * 0.35);
        Particle.DustTransition dt = new Particle.DustTransition(Color.fromRGB(230, 0, 25), Color.fromRGB(30, 0, 4), (float) (1.1 + 0.8 * pulse));
        for (int i = 0; i < 6; i++) {
            double a = uiTick * 0.45 + i * Math.PI / 3;
            double y = Math.sin(uiTick * 0.3 + i * 1.3) * 0.7;
            double r = 0.8 + 0.25 * pulse;
            Location l = c.clone().add(Math.cos(a) * r, y, Math.sin(a) * r);
            c.getWorld().spawnParticle(Particle.DUST_COLOR_TRANSITION, l, 1, 0, 0, 0, 0, dt);
        }
        if (uiTick % 4 == 0) {
            Particle.DustOptions ring = new Particle.DustOptions(Color.fromRGB(255, 30, 45), 1.0f);
            for (int i = 0; i < 16; i++) {
                double a = i * Math.PI / 8;
                double r = 0.5 + pulse * 0.9;
                c.getWorld().spawnParticle(Particle.DUST, c.clone().add(Math.cos(a) * r, 0.15, Math.sin(a) * r), 1, 0, 0, 0, 0, ring);
            }
        }
        c.getWorld().spawnParticle(Particle.CRIMSON_SPORE, c, 3, 0.5, 0.6, 0.5, 0);
        c.getWorld().spawnParticle(Particle.FLAME, c, 1, 0.4, 0.5, 0.4, 0.01);
        if (uiTick % 3 == 0) c.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, c, 1, 0.5, 0.6, 0.5, 0.02);
    }
}
