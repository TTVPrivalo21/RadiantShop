package dev.privalo.shop.core;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * A YAML file in the data folder, created from the jar copy and backed by the jar copy as defaults, so a key that is
 * missing still answers with the shipped value. New keys of an update are written to disk, except inside the
 * {@code open} sections, which hold the owner's own entries (a deleted entry must not come back).
 */
public final class ConfigFile {

    private final JavaPlugin plugin;
    private final String name;
    private final String resource;
    private final Set<String> open;
    private final File file;
    private YamlConfiguration config = new YamlConfiguration();
    private boolean valid = true;

    public ConfigFile(JavaPlugin plugin, String name, String... open) {
        this(plugin, name, name, Set.of(open));
    }

    public ConfigFile(JavaPlugin plugin, String name, String resource, Set<String> open) {
        this.plugin = plugin;
        this.name = name;
        this.resource = resource;
        this.open = open;
        this.file = new File(plugin.getDataFolder(), name);
    }

    public void load() {
        if (!file.isFile() && plugin.getResource(name) != null) {
            plugin.saveResource(name, false);
        }
        YamlConfiguration loaded = new YamlConfiguration();
        valid = true;
        try {
            if (file.isFile()) {
                loaded.load(file);
            }
        } catch (IOException | InvalidConfigurationException ex) {
            plugin.getLogger().severe(name + " no es un YAML válido (" + ex.getMessage() + "); se usan los valores por defecto.");
            loaded = new YamlConfiguration();
            valid = false;
        }
        YamlConfiguration defaults = null;
        try (InputStream in = plugin.getResource(resource)) {
            if (in != null) {
                defaults = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
                if (valid) {
                    for (String section : open) {
                        // The owner's entries are theirs; a file from before the section existed gets the examples once.
                        if (loaded.isSet(section)) {
                            defaults.set(section, null);
                        }
                    }
                }
                loaded.setDefaults(defaults);
            }
        } catch (IOException ex) {
            plugin.getLogger().warning("No se pudieron leer los valores por defecto de " + name + ": " + ex.getMessage());
        }
        config = loaded;
        if (defaults != null && valid && file.isFile()) {
            addMissingKeys(defaults);
        }
    }

    private void addMissingKeys(YamlConfiguration defaults) {
        int missing = 0;
        List<String> added = new ArrayList<>();
        for (String key : defaults.getKeys(true)) {
            if (config.isSet(key)) {
                continue;
            }
            added.add(key);
            if (!defaults.isConfigurationSection(key)) {
                config.set(key, defaults.get(key));
                missing++;
            }
        }
        added.stream().filter(config::isSet).forEach(key -> {
            config.setComments(key, defaults.getComments(key));
            config.setInlineComments(key, defaults.getInlineComments(key));
        });
        if (missing > 0) {
            save();
            plugin.getLogger().info(name + ": " + missing + " clave(s) nueva(s) añadida(s) desde la versión actual.");
        }
    }

    public YamlConfiguration get() {
        return config;
    }

    /** False when the file on disk could not be parsed (the jar defaults are in use). */
    public boolean valid() {
        return valid;
    }

    /** Writes the file atomically (comments are kept). A broken file is never overwritten. */
    public void save() {
        if (!valid) {
            plugin.getLogger().warning(name + " no se guarda porque el archivo del disco tiene errores: corrígelo y recarga.");
            return;
        }
        try {
            AtomicFiles.write(file.toPath(), config.saveToString());
        } catch (IOException ex) {
            plugin.getLogger().warning("No se pudo guardar " + name + ": " + ex.getMessage());
        }
    }
}
