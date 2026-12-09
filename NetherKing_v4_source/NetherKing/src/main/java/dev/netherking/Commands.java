package dev.netherking;

import dev.netherking.build.BuildJob;
import dev.netherking.build.CastleGenerator;
import dev.netherking.build.CastleSite;
import dev.netherking.build.DoorManager;
import dev.netherking.build.VaultGenerator;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

final class Commands implements CommandExecutor, TabCompleter {

    private final NetherKingPlugin plugin;
    private final Map<UUID, Object[]> pending = new HashMap<>();

    Commands(NetherKingPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        if (cmd.getName().equalsIgnoreCase("build")) return build(s, a);
        return admin(s, a);
    }

    private boolean build(CommandSender s, String[] a) {
        if (!s.hasPermission("netherking.build")) {
            s.sendMessage("§cYou do not have permission.");
            return true;
        }
        if (a.length == 0) {
            s.sendMessage("§cUsage: /build <netherkingcastle|netherkingvault|confirm|cancel|status>");
            return true;
        }
        String sub = a[0].toLowerCase(Locale.ROOT);
        BuildJob run = plugin.running();
        switch (sub) {
            case "status" -> {
                s.sendMessage(run == null ? "§7No build is running."
                        : "§c" + run.label() + ": " + run.completed() + "/" + run.total() + " chunks");
                return true;
            }
            case "cancel" -> {
                if (run == null) s.sendMessage("§7No build is running.");
                else {
                    run.cancel();
                    plugin.setRunning(null);
                }
                return true;
            }
            case "confirm" -> {
                if (!(s instanceof Player p)) return true;
                Object[] pend = pending.remove(p.getUniqueId());
                if (pend == null || System.currentTimeMillis() > (Long) pend[1]) {
                    s.sendMessage("§cNothing to confirm.");
                    return true;
                }
                launch(p, (String) pend[0]);
                return true;
            }
            case "netherkingcastle", "netherkingvault" -> {
                if (!(s instanceof Player p)) {
                    s.sendMessage("§cThis command must be run by a player standing at the build location.");
                    return true;
                }
                if (run != null) {
                    s.sendMessage("§cA build is already running. Use /build status or /build cancel.");
                    return true;
                }
                CastleSite site = null;
                if (sub.equals("netherkingcastle")) {
                    site = site(p);
                    if (!site.fits()) {
                        s.sendMessage("§c" + site.problem());
                        return true;
                    }
                }
                if (plugin.getConfig().getBoolean("build.confirm-required", true)) {
                    pending.put(p.getUniqueId(), new Object[]{sub, System.currentTimeMillis() + 30_000L});
                    s.sendMessage(sub.equals("netherkingcastle")
                            ? "§cThis will overwrite a 500x500 area centred on you, from Y " + (site.baseY() - CastleSite.BELOW) + " to Y "
                            + (site.baseY() + CastleSite.ABOVE) + " (ground level Y " + site.baseY() + ")" + (site.aboveRoof()
                            ? ", ON TOP of the Nether ceiling. Bedrock (Geyser) players cannot see blocks above Y 127 there by default" : "")
                            + ". Run §f/build confirm§c within 30s to proceed."
                            : "§cThis will excavate a 105-block-wide cylinder beneath you. Run §f/build confirm§c within 30s to proceed.");
                    return true;
                }
                launch(p, sub);
                return true;
            }
            default -> {
                s.sendMessage("§cUnknown subcommand.");
                return true;
            }
        }
    }

    private void launch(Player p, String which) {
        if (plugin.running() != null) {
            p.sendMessage("§cA build is already running.");
            return;
        }
        long seedCfg = plugin.getConfig().getLong("build.seed", 0);
        long seed = seedCfg != 0 ? seedCfg : System.nanoTime();
        Location l = p.getLocation();
        try {
            if (which.equals("netherkingcastle")) {
                CastleSite site = site(p);
                if (!site.fits()) {
                    p.sendMessage("§c" + site.problem());
                    return;
                }
                p.sendMessage("§cGenerating castle plan (ground level Y " + site.baseY() + ")...");
                CastleGenerator g = new CastleGenerator(p.getWorld(), l.getBlockX(), l.getBlockZ(), site, seed);
                g.generate();
                if (g.editor().dropped() > 0) {
                    p.sendMessage("§cThe castle plan does not fit between Y " + site.lowest() + " and " + site.highest() + ". Nothing was changed.");
                    return;
                }
                BuildJob job = new BuildJob(plugin, "Castle", g.editor(), g, g.bounds(), p, () -> plugin.setRunning(null));
                plugin.setRunning(job);
                job.start();
            } else {
                int surface = p.getWorld().getHighestBlockYAt(l);
                if (!VaultGenerator.fits(p.getWorld(), surface)) {
                    p.sendMessage("§cThis location is not deep enough for the vault.");
                    return;
                }
                p.sendMessage("§cGenerating vault plan...");
                int levels = plugin.getConfig().getInt("build.vault-chest-levels", 2);
                VaultGenerator g = new VaultGenerator(p.getWorld(), l.getBlockX(), l.getBlockZ(), surface, levels, seed);
                g.generate();
                DoorManager.Spec spec = g.spec();
                Location entrance = g.entrance();
                int containers = g.containers();
                BuildJob job = new BuildJob(plugin, "Vault", g.editor(), null, null, p, () -> {
                    plugin.doors().register(spec);
                    plugin.doors().repair(spec.id());
                    plugin.setRunning(null);
                    String msg = "§cVault complete: " + containers + " storage containers. Entrance at "
                            + entrance.getBlockX() + " " + entrance.getBlockY() + " " + entrance.getBlockZ() + ". Door id: " + spec.id();
                    p.sendMessage(msg);
                    plugin.getLogger().info(msg.replaceAll("§.", ""));
                });
                plugin.setRunning(job);
                job.start();
            }
        } catch (Throwable t) {
            plugin.setRunning(null);
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "Build failed to start", t);
            p.sendMessage("§cBuild failed to start: " + t.getMessage());
        }
    }

    private static CastleSite site(Player p) {
        Location l = p.getLocation();
        return CastleSite.find(p.getWorld(), l.getBlockX(), l.getBlockZ(), l.getBlockY() - 1);
    }

    private boolean admin(CommandSender s, String[] a) {
        if (!s.hasPermission("netherking.admin")) {
            s.sendMessage("§cYou do not have permission.");
            return true;
        }
        if (a.length == 0) {
            s.sendMessage("§cUsage: /netherking <give <player>|cinematic [player]|cooldown <reset|check> <player>|door <list|open|close|repair> [id]|reload>");
            return true;
        }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "reload" -> {
                plugin.reloadConfig();
                s.sendMessage("§cConfiguration reloaded.");
            }
            case "cinematic" -> {
                Player t = a.length > 1 ? Bukkit.getPlayerExact(a[1]) : (s instanceof Player p ? p : null);
                if (t == null) {
                    s.sendMessage("§cPlayer not found.");
                    return true;
                }
                plugin.cinematic().playTest(t);
                s.sendMessage("§cPlaying the Nether entry cinematic for " + t.getName() + ".");
            }
            case "give" -> {
                Player t = a.length > 1 ? Bukkit.getPlayerExact(a[1]) : (s instanceof Player p ? p : null);
                if (t == null) {
                    s.sendMessage("§cPlayer not found.");
                    return true;
                }
                t.getInventory().addItem(plugin.shards().createShard()).values()
                        .forEach(rest -> t.getWorld().dropItemNaturally(t.getLocation(), rest));
                s.sendMessage("§cGave the shard to " + t.getName() + ".");
            }
            case "cooldown" -> {
                if (a.length < 3) {
                    s.sendMessage("§cUsage: /netherking cooldown <reset|check> <player>");
                    return true;
                }
                Player t = Bukkit.getPlayerExact(a[2]);
                if (t == null) {
                    s.sendMessage("§cPlayer must be online.");
                    return true;
                }
                if (a[1].equalsIgnoreCase("reset")) {
                    plugin.shards().resetCooldown(t.getUniqueId());
                    s.sendMessage("§cCooldown reset for " + t.getName() + ".");
                } else {
                    long ms = plugin.shards().remainingMillis(t.getUniqueId());
                    s.sendMessage("§c" + t.getName() + ": " + (ms / 1000) + " seconds remaining.");
                }
            }
            case "meteor" -> {
                if (!(s instanceof Player pl)) {
                    s.sendMessage("§cPlayers only.");
                    return true;
                }
                String mode = a.length > 1 ? a[1] : "impact";
                double power = 6.25;
                if (a.length > 2) {
                    try {
                        power = Double.parseDouble(a[2]);
                    } catch (NumberFormatException ex) {
                        s.sendMessage("§cPower must be a number (the TNT minecart benchmark is 4.0 - 8.5).");
                        return true;
                    }
                }
                s.sendMessage("§c" + dev.netherking.shard.Apocalypse.testMeteor(pl, mode, power));
            }
            case "door" -> {
                if (a.length < 2 || a[1].equalsIgnoreCase("list")) {
                    for (String id : plugin.doors().ids()) s.sendMessage("§c" + plugin.doors().describe(id));
                    return true;
                }
                if (a.length < 3) {
                    s.sendMessage("§cUsage: /netherking door <open|close|repair> <id>");
                    return true;
                }
                String id = a[2];
                switch (a[1].toLowerCase(Locale.ROOT)) {
                    case "open" -> s.sendMessage(plugin.doors().set(id, true, s instanceof Player p ? p : null) ? "§cOpening." : "§cCannot open (unknown id, already open, or moving).");
                    case "close" -> s.sendMessage(plugin.doors().set(id, false, s instanceof Player p ? p : null) ? "§cClosing." : "§cCannot close (unknown id, already closed, or moving).");
                    case "repair" -> s.sendMessage(plugin.doors().repair(id) ? "§cDoor state rebuilt." : "§cUnknown door id.");
                    default -> s.sendMessage("§cUnknown door action.");
                }
            }
            default -> s.sendMessage("§cUnknown subcommand.");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] a) {
        List<String> out = new ArrayList<>();
        if (cmd.getName().equalsIgnoreCase("build")) {
            if (a.length == 1) for (String o : new String[]{"netherkingcastle", "netherkingvault", "confirm", "cancel", "status"}) if (o.startsWith(a[0].toLowerCase(Locale.ROOT))) out.add(o);
            return out;
        }
        if (a.length == 1) {
            for (String o : new String[]{"give", "cinematic", "cooldown", "door", "meteor", "reload"})
                if (o.startsWith(a[0].toLowerCase(Locale.ROOT))) out.add(o);
        } else if (a.length == 2 && a[0].equalsIgnoreCase("door")) {
            out.addAll(List.of("list", "open", "close", "repair"));
        } else if (a.length == 2 && a[0].equalsIgnoreCase("meteor")) {
            out.addAll(List.of("impact", "tntcart"));
        } else if (a.length == 2 && a[0].equalsIgnoreCase("cooldown")) {
            out.addAll(List.of("reset", "check"));
        } else if (a.length == 3 && a[0].equalsIgnoreCase("door")) {
            out.addAll(plugin.doors().ids());
        }
        return out;
    }
}
