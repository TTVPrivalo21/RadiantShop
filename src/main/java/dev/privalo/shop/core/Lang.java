package dev.privalo.shop.core;

import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Every visible text: lang/&lt;language&gt;.yml (es and en are included; any other file falls back to English). */
public final class Lang {

    private final RadiantPlugin plugin;
    private YamlConfiguration texts = new YamlConfiguration();
    private String prefix = "";

    Lang(RadiantPlugin plugin) {
        this.plugin = plugin;
    }

    void load(String language) {
        String id = language == null ? "es" : language.trim().toLowerCase(Locale.ROOT);
        for (String shipped : new String[]{"es", "en"}) {
            if (!new File(plugin.getDataFolder(), "lang/" + shipped + ".yml").isFile()) {
                plugin.saveResource("lang/" + shipped + ".yml", false);
            }
        }
        String name = "lang/" + id + ".yml";
        boolean shipped = id.equals("es") || id.equals("en");
        if (!shipped && !new File(plugin.getDataFolder(), name).isFile()) {
            plugin.getLogger().warning("No existe " + name + "; se usa lang/en.yml.");
            name = "lang/en.yml";
        }
        ConfigFile file = new ConfigFile(plugin, name, shipped ? name : "lang/en.yml", Set.of());
        file.load();
        texts = file.get();
        prefix = texts.getString("prefix", "");
    }

    public String raw(String key) {
        String value = texts.getString("messages." + key);
        return value == null ? key : value;
    }

    /** gui.&lt;path&gt;, or the path itself when missing. */
    public String gui(String path, String... kv) {
        String value = texts.getString("gui." + path);
        return apply(value == null ? path : value, kv);
    }

    public List<String> guiLore(String key) {
        return texts.getStringList("gui.items." + key + ".lore");
    }

    public String format(String key, String... kv) {
        return apply(raw(key), kv);
    }

    public static String apply(String template, String... kv) {
        String out = template;
        for (int i = 0; i + 1 < kv.length; i += 2) {
            out = out.replace("%" + kv[i] + "%", kv[i + 1] == null ? "" : kv[i + 1]);
        }
        return out;
    }

    public void send(CommandSender sender, String key, String... kv) {
        sendTemplate(sender, prefix, raw(key), kv);
    }

    /** Same without the prefix (multi-line panels). */
    public void sendPlain(CommandSender sender, String key, String... kv) {
        sendTemplate(sender, "", raw(key), kv);
    }

    private static void sendTemplate(CommandSender sender, String prefix, String template, String... kv) {
        if (sender == null || template == null || template.isEmpty()) {
            return;
        }
        for (String line : apply(template, kv).split("\n")) {
            sender.sendMessage(Text.parse(prefix + line));
        }
    }

    public void broadcast(String key, String... kv) {
        broadcastTemplate(raw(key), kv);
    }

    public void broadcastTemplate(String template, String... kv) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            sendTemplate(player, prefix, template, kv);
        }
        sendTemplate(Bukkit.getConsoleSender(), prefix, template, kv);
    }

    public void actionBar(Player player, String key, String... kv) {
        String template = raw(key);
        if (!template.isEmpty()) {
            player.sendActionBar(Text.parse(apply(template, kv)));
        }
    }

    public void title(Player player, String title, String subtitle) {
        if (title.isEmpty() && subtitle.isEmpty()) {
            return;
        }
        player.showTitle(Title.title(Text.parse(title), Text.parse(subtitle),
                Title.Times.times(Duration.ofMillis(250), Duration.ofMillis(2200), Duration.ofMillis(500))));
    }
}
