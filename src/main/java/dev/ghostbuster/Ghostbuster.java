package dev.ghostbuster;

import org.bukkit.plugin.java.JavaPlugin;

public class Ghostbuster extends JavaPlugin {

    private static Ghostbuster instance;
    private GhostbusterConfig config;

    @Override
    public void onEnable() {
        instance = this;

        saveDefaultConfig();
        this.config = new GhostbusterConfig(this);

        getServer().getPluginManager().registerEvents(new TotemListener(this), this);

        getLogger().info("Ghostbuster enabled. Totem ghosting: BUSTED.");
    }

    @Override
    public void onDisable() {
        // Cancel any pending death holds on shutdown to avoid memory leaks
        getServer().getScheduler().cancelTasks(this);
        getLogger().info("Ghostbuster disabled.");
    }

    public static Ghostbuster getInstance() {
        return instance;
    }

    public GhostbusterConfig getGhostbusterConfig() {
        return config;
    }
}
