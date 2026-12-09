package dev.netherking;

import dev.netherking.build.BuildJob;
import dev.netherking.build.DoorManager;
import dev.netherking.cinematic.CinematicManager;
import dev.netherking.shard.ShardManager;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public final class NetherKingPlugin extends JavaPlugin {

    private CinematicManager cinematic;
    private ShardManager shards;
    private DoorManager doors;
    private BuildJob running;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        doors = new DoorManager(this);
        shards = new ShardManager(this);
        cinematic = new CinematicManager(this);
        getServer().getPluginManager().registerEvents(doors, this);
        getServer().getPluginManager().registerEvents(shards, this);
        getServer().getPluginManager().registerEvents(cinematic, this);
        getServer().getScheduler().runTask(this, () -> doors.load());
        shards.start();
        Commands commands = new Commands(this);
        for (String name : new String[]{"build", "netherking"}) {
            PluginCommand c = getCommand(name);
            if (c == null) continue;
            c.setExecutor(commands);
            c.setTabCompleter(commands);
        }
    }

    @Override
    public void onDisable() {
        if (running != null) running.cancel();
        if (cinematic != null) cinematic.shutdown();
        dev.netherking.shard.Apocalypse.abortAll();
        if (shards != null) shards.shutdown();
        if (doors != null) doors.shutdown();
    }

    public ShardManager shards() {
        return shards;
    }

    public DoorManager doors() {
        return doors;
    }

    public CinematicManager cinematic() {
        return cinematic;
    }

    public BuildJob running() {
        return running;
    }

    public void setRunning(BuildJob job) {
        this.running = job;
    }
}
