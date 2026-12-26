package fr.chillsmp.banhammer;

import org.bukkit.plugin.java.JavaPlugin;

public class BanHammerPlugin extends JavaPlugin {

    private HammerManager manager;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.manager = new HammerManager(this);
        this.manager.loadData();
        this.manager.registerRecipes();
        this.manager.startTasks();

        getServer().getPluginManager().registerEvents(new HammerListener(this, manager), this);
        HammerCommand cmd = new HammerCommand(manager);
        getCommand("hammer").setExecutor(cmd);
        getCommand("hammer").setTabCompleter(cmd);
    }

    @Override
    public void onDisable() {
        if (manager != null) {
            manager.stopTasks();
            manager.saveData();
        }
    }
}
