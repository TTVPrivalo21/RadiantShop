package dev.privalo.shop.core;

import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Shared base: config.yml, gui.yml, language files, menus, chat input, version notice and update checker. */
public abstract class RadiantPlugin extends JavaPlugin {

    private final ConfigFile configFile = new ConfigFile(this, "config.yml", openSections());
    private final ConfigFile guiFile = new ConfigFile(this, "gui.yml");
    private final Lang lang = new Lang(this);
    private MenuManager menus;
    private ChatInput input;
    private UpdateChecker updates;

    /** config.yml sections with the owner's own entries. */
    protected String[] openSections() {
        return new String[0];
    }

    /** First step of onEnable. */
    protected void startCore() {
        checkVersion();
        loadFiles();
        menus = new MenuManager(this);
        input = new ChatInput(this);
        updates = new UpdateChecker(this);
        getServer().getPluginManager().registerEvents(menus, this);
        getServer().getPluginManager().registerEvents(input, this);
        getServer().getPluginManager().registerEvents(updates, this);
        updates.check();
    }

    protected void stopCore() {
        if (menus != null) {
            menus.closeAll();
        }
    }

    protected void reloadCore() {
        menus.closeAll();
        loadFiles();
        updates.check();
    }

    private void loadFiles() {
        configFile.load();
        guiFile.load();
        lang.load(configFile.get().getString("language", "es"));
    }

    protected void command(String name, TabExecutor executor) {
        PluginCommand command = getCommand(name);
        if (command == null) {
            getLogger().severe("Comando /" + name + " no declarado en plugin.yml");
            return;
        }
        command.setExecutor(executor);
        command.setTabCompleter(executor);
    }

    /** Runs on the main thread while the plugin is enabled. */
    public void sync(Runnable task) {
        if (isEnabled()) {
            Bukkit.getScheduler().runTask(this, task);
        }
    }

    public void later(long ticks, Runnable task) {
        if (isEnabled()) {
            Bukkit.getScheduler().runTaskLater(this, task, Math.max(1, ticks));
        }
    }

    private void checkVersion() {
        String current = getPluginMeta().getVersion();
        File file = new File(getDataFolder(), ".last-version");
        try {
            Files.createDirectories(getDataFolder().toPath());
            if (!file.isFile()) {
                getLogger().info(getName() + " " + current + " instalado por primera vez.");
            } else {
                String previous = Files.readString(file.toPath(), StandardCharsets.UTF_8).trim();
                if (previous.equals(current)) {
                    return;
                }
                String direction = Versions.compare(previous, current) > 0 ? "DOWNGRADE" : "ACTUALIZACIÓN";
                getLogger().warning(getName() + " " + direction + " detectada: " + (previous.isEmpty() ? "desconocida" : previous) + " -> " + current);
            }
            Files.writeString(file.toPath(), current, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            getLogger().warning("No se pudo leer/escribir .last-version: " + ex.getMessage());
        }
    }

    @Override
    public FileConfiguration getConfig() {
        return configFile.get();
    }

    @Override
    public void saveConfig() {
        configFile.save();
    }

    public YamlConfiguration guiConfig() {
        return guiFile.get();
    }

    public Lang msg() {
        return lang;
    }

    public MenuManager menus() {
        return menus;
    }

    public ChatInput input() {
        return input;
    }

    public UpdateChecker updates() {
        return updates;
    }
}
