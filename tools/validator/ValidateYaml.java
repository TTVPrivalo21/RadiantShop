import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Offline checks of the shipped YAML files. Usage: ValidateYaml &lt;resources&gt; &lt;source folder&gt;. */
public final class ValidateYaml {

    private static final String NAME = "RadiantShop";
    private static final List<String> errors = new ArrayList<>();
    private static final List<String> warnings = new ArrayList<>();
    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final Pattern PLACEHOLDER = Pattern.compile("%[a-z_0-9]+%");
    private static final Pattern LITERAL = Pattern.compile("\"([a-z]+(?:-[a-z0-9]+)+)\"");
    private static final Pattern MESSAGE = Pattern.compile("msg\\(\\)\\s*\\.(?:raw|format|broadcast)\\(\"([a-z0-9.-]+)\"|msg\\(\\)\\s*\\.(?:send|sendPlain|actionBar)\\([^\",;]+, \"([a-z0-9.-]+)\"");
    private static final Pattern GUI = Pattern.compile("msg\\(\\)\\s*\\.gui\\(\"([a-z0-9.-]+)\"");
    private static final Pattern BUTTON = Pattern.compile("\\bbutton\\((?:[^\",;]+, )?\"([a-z0-9-]+)\"|\\.(?:decorate|append)\\([^\";]+?, \"([a-z0-9-]+)\"|\\.head\\(\"([a-z0-9-]+)\"");
    private static final Set<String> COMMON_ITEMS = Set.of("previous", "next", "empty", "confirm", "cancel");
    private static int checked;

    private ValidateYaml() {
        throw new AssertionError();
    }

    public static void main(String[] args) throws IOException {
        File dir = new File(args[0]);
        NEWER.addAll(Files.readAllLines(Path.of(args[2])));
        YamlConfiguration plugin = load(dir, "plugin.yml");
        YamlConfiguration config = load(dir, "config.yml");
        YamlConfiguration gui = load(dir, "gui.yml");
        YamlConfiguration es = load(dir, "lang/es.yml");
        YamlConfiguration en = load(dir, "lang/en.yml");
        if (errors.isEmpty()) {
            plugin(plugin);
            updates(config);
            languages(es, en);
            gui(gui, es);
            code(Path.of(args[1]), es, gui, all(dir));
            specific(dir, config, gui, es, plugin);
        }
        warnings.forEach(line -> System.out.println("AVISO  " + line));
        errors.forEach(line -> System.out.println("ERROR  " + line));
        System.out.println((errors.isEmpty() ? "YAML OK" : "YAML CON ERRORES") + " (" + checked + " comprobaciones, "
                + errors.size() + " errores, " + warnings.size() + " avisos)");
        System.exit(errors.isEmpty() ? 0 : 1);
    }

    // ── common ──

    private static void plugin(YamlConfiguration plugin) {
        check(NAME.equals(plugin.getString("name")), "plugin.yml: name debe ser " + NAME);
        check("${project.version}".equals(plugin.getString("version")), "plugin.yml: version debe ser ${project.version}");
        check("1.21".equals(plugin.getString("api-version")), "plugin.yml: api-version debe ser '1.21'");
        check(plugin.isConfigurationSection("commands"), "plugin.yml: faltan los comandos");
        check(plugin.isConfigurationSection("permissions." + NAME.toLowerCase(Locale.ROOT) + ".admin"), "plugin.yml: falta el permiso .admin");
    }

    private static void updates(YamlConfiguration config) {
        check(("TTVPrivalo21/" + NAME).equals(config.getString("update-checker.github-repo")), "config.yml: update-checker.github-repo incorrecto");
        check(config.isInt("update-checker.spigot-resource-id"), "config.yml: update-checker.spigot-resource-id debe ser un entero");
        check(List.of("github", "spigot").contains(config.getString("update-checker.source")), "config.yml: update-checker.source debe ser github o spigot");
        check(config.isBoolean("update-checker.enabled"), "config.yml: falta update-checker.enabled");
    }

    /** Both languages have the same keys, the same placeholders and valid MiniMessage. */
    private static void languages(YamlConfiguration es, YamlConfiguration en) {
        Set<String> keys = new TreeSet<>(es.getKeys(true));
        keys.addAll(en.getKeys(true));
        for (String key : keys) {
            if (es.isConfigurationSection(key) || en.isConfigurationSection(key)) {
                continue;
            }
            if (!es.isSet(key) || !en.isSet(key)) {
                errors.add("lang/" + (es.isSet(key) ? "en" : "es") + ".yml: falta " + key);
                continue;
            }
            String first = text(es, key);
            String second = text(en, key);
            mini("lang/es.yml " + key, first);
            mini("lang/en.yml " + key, second);
            check(placeholders(first).equals(placeholders(second)), "lang: %placeholders% distintos entre es y en en " + key);
        }
    }

    private static String text(YamlConfiguration yaml, String key) {
        return yaml.isList(key) ? String.join("\n", yaml.getStringList(key)) : yaml.getString(key, "");
    }

    private static Set<String> placeholders(String text) {
        Set<String> found = new TreeSet<>();
        Matcher matcher = PLACEHOLDER.matcher(text);
        while (matcher.find()) {
            found.add(matcher.group());
        }
        return found;
    }

    private static void gui(YamlConfiguration gui, YamlConfiguration lang) {
        material("gui.yml filler", gui.getString("filler"));
        material("gui.yml inner-filler", gui.getString("inner-filler"));
        material("gui.yml accent-filler", gui.getString("accent-filler"));
        for (String row : List.of("edge", "second", "middle")) {
            check(gui.getString("frame." + row, "").matches("[ab -]{9}"), "gui.yml: frame." + row + " debe tener nueve letras a, b, - o espacio");
        }
        ConfigurationSection menus = gui.getConfigurationSection("menus");
        for (String menu : menus == null ? Set.<String>of() : menus.getKeys(false)) {
            ConfigurationSection slots = menus.getConfigurationSection(menu + ".slots");
            Set<Integer> used = new HashSet<>();
            for (String key : slots == null ? Set.<String>of() : slots.getKeys(false)) {
                check(gui.isConfigurationSection("items." + key), "gui.yml: menus." + menu + ".slots." + key + " no es ningún botón");
                check(slots.getInt(key) < 0 || used.add(slots.getInt(key)), "gui.yml: menus." + menu + ".slots." + key + " comparte hueco");
            }
        }
        sound("gui.yml click-sound", gui.getString("click-sound"));
        ConfigurationSection items = gui.getConfigurationSection("items");
        ConfigurationSection texts = lang.getConfigurationSection("gui.items");
        if (items == null || texts == null) {
            errors.add("Falta gui.yml → items o lang → gui.items");
            return;
        }
        for (String key : items.getKeys(false)) {
            material("gui.yml items." + key, items.getString(key + ".material"));
            check(texts.isString(key + ".name"), "lang: falta gui.items." + key + ".name");
        }
        for (String key : texts.getKeys(false)) {
            check(items.isConfigurationSection(key), "gui.yml: falta items." + key + " (está en lang)");
        }
        for (String key : COMMON_ITEMS) {
            check(items.isConfigurationSection(key), "gui.yml: falta items." + key);
        }
    }

    /** Every message, text and button named in the code exists. */
    private static void code(Path source, YamlConfiguration lang, YamlConfiguration gui, Set<String> known) throws IOException {
        try (Stream<Path> files = Files.walk(source)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                String code = Files.readString(file, StandardCharsets.UTF_8);
                String name = file.getFileName().toString();
                each(MESSAGE, code, key -> check(lang.isSet("messages." + key), name + ": falta el mensaje " + key));
                each(GUI, code, key -> check(key.endsWith(".") || lang.isSet("gui." + key) || key.endsWith("-") && lang.getKeys(true).stream().anyMatch(other -> other.startsWith("gui." + key)), name + ": falta el texto gui." + key));
                each(BUTTON, code, key -> check(gui.isConfigurationSection("items." + key), name + ": falta el botón " + key));
                each(LITERAL, code, key -> check(known.contains(key) || CODE_ONLY.contains(key), name + ": \"" + key + "\" no existe en ningún YAML"));
            }
        }
    }

    private static void each(Pattern pattern, String code, java.util.function.Consumer<String> action) {
        Matcher matcher = pattern.matcher(code);
        while (matcher.find()) {
            for (int group = 1; group <= matcher.groupCount(); group++) {
                if (matcher.group(group) != null) {
                    action.accept(matcher.group(group));
                }
            }
        }
    }

    /** Last part of every key of every shipped YAML. */
    private static Set<String> all(File dir) throws IOException {
        Set<String> known = new HashSet<>();
        try (Stream<Path> files = Files.walk(dir.toPath())) {
            for (Path file : files.filter(path -> path.toString().endsWith(".yml")).toList()) {
                for (String key : load(dir, dir.toPath().relativize(file).toString()).getKeys(true)) {
                    known.add(key.substring(key.lastIndexOf('.') + 1));
                }
            }
        }
        return known;
    }

    /** Items newer than the API used to compile: the server skips the ones it does not have. */
    private static final Set<String> NEWER = new HashSet<>();

    private static YamlConfiguration load(File dir, String name) {
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(new File(dir, name));
        } catch (IOException | InvalidConfigurationException ex) {
            errors.add(name + ": " + ex.getMessage());
        }
        return yaml;
    }

    private static void check(boolean condition, String error) {
        checked++;
        if (!condition && !errors.contains(error)) {
            errors.add(error);
        }
    }

    private static void material(String where, String name) {
        boolean custom = name != null && name.contains(":") && !name.startsWith("minecraft:");
        check(custom || name != null && Material.matchMaterial(name) != null, where + ": material desconocido '" + name + "'");
    }

    private static void sound(String where, String spec) {
        check(spec != null && (spec.isEmpty() || spec.matches("(minecraft:)?[a-z0-9_.]+(:[0-9.]+){0,2}")), where + ": sonido no válido '" + spec + "'");
    }

    private static void mini(String where, String text) {
        checked++;
        try {
            for (String line : text.split("\n")) {
                MM.deserialize(line);
            }
        } catch (RuntimeException ex) {
            errors.add(where + ": MiniMessage no válido (" + ex.getMessage() + ")");
        }
    }

    private static void number(YamlConfiguration yaml, String file, double min, double max, String... paths) {
        for (String path : paths) {
            boolean ok = yaml.get(path) instanceof Number number && number.doubleValue() >= min && number.doubleValue() <= max;
            check(ok, file + ": " + path + " debe ser un número entre " + min + " y " + max);
        }
    }

    private static void bool(YamlConfiguration yaml, String file, String... paths) {
        for (String path : paths) {
            check(yaml.isBoolean(path), file + ": " + path + " debe ser true o false");
        }
    }

    private static void duration(YamlConfiguration yaml, String file, String... paths) {
        for (String path : paths) {
            check(yaml.getString(path, "").matches("(\\d+[smhdw])+|\\d+"), file + ": " + path + " no es una duración (30s, 5m, 2h, 7d)");
        }
    }

    private static void oneOf(YamlConfiguration yaml, String file, String path, String... allowed) {
        check(List.of(allowed).contains(yaml.getString(path, "")), file + ": " + path + " debe ser " + String.join(", ", allowed));
    }

    // ── RadiantShop ──

    private static final Set<String> CODE_ONLY = Set.of("custom-model-data", "yyyyMMdd-HHmmss", "half-life", "RadiantShop-DB", "min-discount", "max-discount");
    private static final Set<String> PROVIDERS = Set.of("oraxen", "radiantitems", "radiantgens", "itemsadder", "nexo", "snapshot");

    private static void specific(File dir, YamlConfiguration config, YamlConfiguration gui, YamlConfiguration lang, YamlConfiguration plugin) {
        oneOf(config, "config.yml", "economy.mode", "AUTO", "INTERNAL", "VAULT");
        oneOf(config, "config.yml", "economy.vault-priority", "Lowest", "Low", "Normal", "High", "Highest");
        bool(config, "config.yml", "economy.symbol-before", "shop.dynamic-prices.enabled", "shop.offers.enabled", "shop.loop-guard", "auctions.cancel-with-bids",
                "auctions.announce", "safety.save-player-after-trade");
        number(config, "config.yml", 0, 100, "economy.pay-tax", "auctions.sale-tax", "auctions.listing-fee.percent", "orders.fee", "orders.sale-tax",
                "shop.offers.min-discount", "shop.offers.max-discount", "auctions.bid-increment");
        number(config, "config.yml", 0.05, 1, "shop.dynamic-prices.min");
        number(config, "config.yml", 1, 20, "shop.dynamic-prices.max");
        duration(config, "config.yml", "shop.dynamic-prices.half-life", "shop.offers.every", "auctions.duration", "auctions.max-duration", "auctions.bid-extension", "orders.duration");
        config.getStringList("auctions.blacklist").forEach(name -> material("config.yml auctions.blacklist", name));
        File[] files = new File(dir, "shop/categories").listFiles();
        check(files != null && files.length > 0, "Falta shop/categories/");
        java.util.Map<String, String> seen = new java.util.HashMap<>();
        java.util.Map<String, String> places = new java.util.HashMap<>();
        int total = 0;
        Set<String> listed = new TreeSet<>();
        try {
            listed.addAll(Files.readAllLines(new File(dir, "shop/catalog.txt").toPath()));
        } catch (IOException ex) {
            errors.add("Falta shop/catalog.txt");
        }
        Set<String> ids = new TreeSet<>();
        for (File file : files == null ? new File[0] : files) {
            ids.add(file.getName().replace(".yml", ""));
            YamlConfiguration yaml = load(dir, "shop/categories/" + file.getName());
            ConfigurationSection items = yaml.getConfigurationSection("items");
            total += items == null ? 0 : items.getKeys(false).size();
            String parent = yaml.getString("parent", "");
            check(parent.isEmpty() || new File(dir, "shop/categories/" + parent + ".yml").isFile(), file.getName() + ": parent '" + parent + "' no existe");
            if (yaml.isInt("slot") && yaml.getInt("slot") >= 0) {
                String before = places.put(parent + "/" + yaml.getInt("slot"), file.getName());
                check(before == null, file.getName() + ": comparte slot con " + before);
            }
            yaml.getStringList("layout").forEach(row -> check(row.matches("[abx -]{9}"), file.getName() + ": layout debe tener nueve letras por fila"));
        }
        check(ids.equals(listed), "shop/catalog.txt no coincide con shop/categories/");
        System.out.println("Catálogo: " + ids.size() + " categorías, " + total + " artículos");
        for (String key : List.of("left", "right", "shift-left", "shift-right", "drop")) {
            oneOf(config, "config.yml", "shop.clicks." + key, "BUY", "SELL", "BUY-ONE", "BUY-STACK", "SELL-ONE", "SELL-STACK", "SELL-ALL", "NONE");
        }
        bool(config, "config.yml", "shop.selling.shulker-boxes", "shop.selling.damaged.enabled", "shop.spawners.silk-touch", "shop.spawners.change-with-eggs");
        number(config, "config.yml", 0, 1, "shop.selling.damaged.factor");
        for (String rank : config.getConfigurationSection("shop.ranks").getKeys(false)) {
            mini("config.yml shop.ranks." + rank, config.getString("shop.ranks." + rank + ".name", ""));
            number(config, "config.yml", 0, 90, "shop.ranks." + rank + ".discount");
            number(config, "config.yml", 0, 500, "shop.ranks." + rank + ".sell-bonus");
        }
        for (File file : files == null ? new File[0] : files) {
            category(dir, "shop/categories/" + file.getName(), seen);
        }
        YamlConfiguration worth = load(dir, "shop/worth.yml");
        for (String key : worth.getKeys(false)) {
            reference("worth.yml", key);
            check(worth.getDouble(key) > 0 || worth.getDouble(key + ".sell") > 0, "worth.yml: precio de " + key);
            check(!seen.containsKey(key) || !seen.get(key).endsWith("+"), "worth.yml: " + key + " ya se vende en " + seen.get(key));
        }
    }

    private static void category(File dir, String name, java.util.Map<String, String> seen) {
        YamlConfiguration yaml = load(dir, name);
        mini(name + " name", yaml.getString("name", ""));
        yaml.getStringList("description").forEach(line -> mini(name + " description", line));
        reference(name + " icon", yaml.getString("icon"));
        ConfigurationSection items = yaml.getConfigurationSection("items");
        check(items != null, name + ": sin items");
        for (String key : items == null ? Set.<String>of() : items.getKeys(false)) {
            ConfigurationSection item = items.getConfigurationSection(key);
            check(item != null, name + ": " + key + " no es una sección");
            if (item == null) {
                continue;
            }
            double buy = item.getDouble("buy");
            double sell = item.getDouble("sell");
            check(buy > 0 || sell > 0, name + ": " + key + " sin precios");
            check(buy <= 0 || sell <= buy * 0.35, name + ": " + key + " se vende al servidor demasiado caro (" + sell + " de " + buy + ")");
            mini(name + " " + key, item.getString("name", ""));
            if (item.contains("item") || item.contains("commands")) {
                String inner = item.isConfigurationSection("item") ? item.getString("item.item") : item.getString("item");
                if (inner != null) {
                    reference(name + " " + key, inner);
                }
            } else {
                reference(name, key);
                String before = seen.put(key, name + (sell > 0 ? "+" : ""));
                check(before == null || before.equals(name) || !before.endsWith("+") || sell <= 0, name + ": " + key + " también se vende en " + before);
            }
        }
    }

    private static void reference(String where, String text) {
        String name = text == null ? "" : text.replaceAll(" x\\d+$", "");
        int colon = name.indexOf(':');
        if (colon > 0 && !name.startsWith("minecraft:")) {
            check(PROVIDERS.contains(name.substring(0, colon)), where + ": proveedor desconocido en '" + text + "'");
        } else {
            check(Material.matchMaterial(name) != null || NEWER.contains(name), where + ": ítem desconocido '" + text + "'");
        }
    }
}
