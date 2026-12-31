package dev.privalo.shop.shop;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.api.ShopTradeEvent;
import dev.privalo.shop.core.AtomicFiles;
import dev.privalo.shop.core.CustomItems;
import dev.privalo.shop.core.Durations;
import dev.privalo.shop.core.Inventories;
import dev.privalo.shop.core.ItemSpec;
import dev.privalo.shop.core.Text;
import dev.privalo.shop.money.Money;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.ShulkerBox;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.Damageable;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Consumer;

/** Categories, worth.yml, prices, daily offers and the buy / sell operations. Main thread only. */
public final class Shop {

    /** What {@link #sellAll} found in the inventory. */
    public record Sale(int items, long money) {
    }

    /** What the server pays for the units of one stack: {@code each} already has the rank and the wear of the item. */
    public record Line(ShopItem item, int units, long each) {
    }

    private record Lot(ShopItem item, long each) {
    }

    /** A place in a menu: page from 0 and slot. */
    public record Place(int page, int slot) {
    }

    /** Shipped categories, one per line. */
    private static final String CATALOG = "shop/catalog.txt";

    private final RadiantShop plugin;
    private final Demand demand;
    private final Map<String, Category> categories = new LinkedHashMap<>();
    private final Map<String, ShopItem> worth = new LinkedHashMap<>();
    /** What the server pays for, by reference. */
    private final Map<String, ShopItem> sellable = new HashMap<>();
    private final Map<Material, List<ShopItem>> exact = new HashMap<>();
    /** Highest price paid for items that could be crafted for less (loop guard). */
    private final Map<String, Long> caps = new HashMap<>();
    private final List<String> missing = new ArrayList<>();
    private final Ranks ranks = new Ranks();
    private List<LoopAudit.Loop> loops = List.of();
    private Map<ShopItem, Integer> offers = Map.of();
    private long offersPeriod = -1;

    public Shop(RadiantShop plugin, Demand demand) {
        this.plugin = plugin;
        this.demand = demand;
    }

    // ── loading ──

    private File folder() {
        return new File(plugin.getDataFolder(), "shop/categories");
    }

    private File worthFile() {
        return new File(plugin.getDataFolder(), "shop/worth.yml");
    }

    public void load() {
        if (!folder().isDirectory()) {
            installCatalog();
        }
        if (!worthFile().isFile()) {
            plugin.saveResource("shop/worth.yml", false);
        }
        ConfigurationSection dynamic = plugin.getConfig().getConfigurationSection("shop.dynamic-prices");
        demand.configure(dynamic.getBoolean("enabled"), dynamic.getDouble("min", 0.75), dynamic.getDouble("max", 1.3), Durations.parse(dynamic.getString("half-life", "12h"), 43200));
        ranks.load(plugin.getConfig().getConfigurationSection("shop.ranks"));
        categories.clear();
        worth.clear();
        missing.clear();
        File[] files = folder().listFiles((dir, name) -> name.endsWith(".yml"));
        List<Category> loaded = new ArrayList<>();
        for (File file : files == null ? new File[0] : files) {
            YamlConfiguration yaml = read(file);
            if (yaml != null) {
                loaded.add(category(file.getName().substring(0, file.getName().length() - 4), yaml));
            }
        }
        loaded.sort(Comparator.comparingInt(Category::order).thenComparing(Category::id));
        loaded.forEach(category -> categories.put(category.id(), category));
        for (Category category : loaded) {
            if (!category.parent().isEmpty() && !reachable(category)) {
                plugin.getLogger().warning("shop: " + category.id() + ".yml → parent: '" + category.parent() + "' no existe o da la vuelta; se muestra en el menú principal.");
                categories.put(category.id(), category.withoutParent());
            }
        }
        YamlConfiguration prices = read(worthFile());
        if (prices != null) {
            for (String key : prices.getKeys(false)) {
                ShopItem item = item("", key, prices.isConfigurationSection(key) ? prices.getConfigurationSection(key) : null, prices.get(key));
                if (item != null) {
                    worth.put(key, item);
                }
            }
        }
        index();
        if (!missing.isEmpty()) {
            plugin.getLogger().warning("shop: " + missing.size() + " artículo(s) no existen en esta versión de Minecraft y se omiten: "
                    + String.join(", ", missing.subList(0, Math.min(6, missing.size()))) + (missing.size() > 6 ? "..." : "."));
        }
        plugin.getLogger().info(categories.size() + " categorías y " + (items().size() - worth.size()) + " artículos en la tienda, " + worth.size() + " precios extra en worth.yml.");
    }

    /** Its parents exist and end in the main menu. */
    private boolean reachable(Category category) {
        Category current = category;
        for (int depth = 0; depth < 8; depth++) {
            if (current.parent().isEmpty()) {
                return true;
            }
            current = categories.get(current.parent());
            if (current == null) {
                return false;
            }
        }
        return false;
    }

    private void installCatalog() {
        try (var in = plugin.getResource(CATALOG)) {
            for (String id : in == null ? List.<String>of() : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).lines().filter(line -> !line.isBlank()).toList()) {
                plugin.saveResource("shop/categories/" + id.trim() + ".yml", false);
            }
        } catch (IOException ex) {
            plugin.getLogger().severe("No se pudo leer el catálogo del .jar: " + ex.getMessage());
        }
    }

    /** Replaces every category with the shipped ones. The old folder is kept next to it; returns its name, or null. */
    public String replaceCatalog() {
        File old = new File(folder().getParentFile(), "categories-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss").format(new java.util.Date()));
        if (folder().isDirectory() && !folder().renameTo(old)) {
            return null;
        }
        load();
        return old.getName();
    }

    private YamlConfiguration read(File file) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().pathSeparator('\u001F');
        try {
            yaml.load(file);
            return yaml;
        } catch (IOException | InvalidConfigurationException ex) {
            plugin.getLogger().severe("shop: " + file.getName() + " no se puede leer: " + ex.getMessage());
            return null;
        }
    }

    private Category category(String id, YamlConfiguration yaml) {
        List<ShopItem> items = new ArrayList<>();
        ConfigurationSection section = yaml.getConfigurationSection("items");
        for (String key : section == null ? Set.<String>of() : section.getKeys(false)) {
            ShopItem item = item(id, key, section.getConfigurationSection(key), null);
            if (item != null) {
                items.add(item);
            }
        }
        ConfigurationSection rotation = yaml.getConfigurationSection("rotation");
        int rows = yaml.getInt("rows");
        return new Category(id, yaml.getString("name", id), yaml.getString("title", ""), yaml.getString("icon", "CHEST"), yaml.getStringList("description"), yaml.getInt("order", 100),
                yaml.getString("permission", ""), yaml.getBoolean("enabled", true), yaml.isInt("slot") ? Math.max(Category.HIDDEN, yaml.getInt("slot")) : Category.AUTO,
                yaml.getString("parent", ""), rows <= 0 ? 0 : Math.max(3, Math.min(6, rows)), yaml.getString("background"), yaml.getStringList("layout"), rotation == null ? 0 : rotation.getInt("slots"),
                rotation == null ? 86400 : Math.max(60, Durations.parse(rotation.getString("every", "24h"), 86400)), items);
    }

    private static long cents(Object value) {
        return value == null ? 0 : value instanceof Number number ? Math.max(0, Money.cents(number.doubleValue())) : Math.max(0, Money.parse(String.valueOf(value)));
    }

    /** The key is the item itself unless there is an "item" inside. */
    private ShopItem item(String category, String key, ConfigurationSection section, Object price) {
        List<String> commands = section == null ? List.of() : section.getStringList("commands");
        ItemSpec spec = section != null && section.contains("item") ? ItemSpec.read(section, "item") : commands.isEmpty() ? ItemSpec.of(key) : null;
        if (spec != null && !spec.valid()) {
            missing.add((category.isEmpty() ? "worth" : category) + "/" + key);
            return null;
        }
        long buy = section == null ? 0 : cents(section.get("buy"));
        long sell = section == null ? cents(price) : cents(section.get("sell"));
        if (buy > 0 && sell > buy) {
            plugin.getLogger().warning("shop: " + key + " se vende al servidor más caro de lo que cuesta; se baja a su precio de compra.");
            sell = buy;
        }
        double volume = plugin.getConfig().getDouble("shop.dynamic-prices.volume", 2000);
        return new ShopItem(category, key, spec, buy, spec == null ? 0 : sell, section == null || section.getBoolean("dynamic", true),
                Math.max(1, section == null ? volume : section.getDouble("volume", volume)), section == null ? "" : section.getString("permission", ""),
                section == null ? "" : section.getString("name", ""), commands, section == null ? 0 : Math.max(0, section.getInt("page", 1) - 1),
                section == null || !section.isInt("slot") ? Category.AUTO : Math.max(0, section.getInt("slot")));
    }

    private void index() {
        sellable.clear();
        exact.clear();
        caps.clear();
        offersPeriod = -1;
        for (ShopItem item : items()) {
            if (item.sell() <= 0) {
                continue;
            }
            if (special(item)) {
                exact.computeIfAbsent(item.item().unit().getType(), type -> new ArrayList<>()).add(item);
            } else {
                sellable.putIfAbsent(plain(item), item);
            }
        }
        audit();
    }

    /** Snapshots and vanilla items with a name, enchantments... are compared one by one. */
    private static boolean special(ShopItem item) {
        ItemStack unit = item.item().provider().equals("minecraft") || item.item().provider().equals("snapshot") ? item.item().unit() : null;
        return item.item().provider().equals("snapshot") && unit != null || unit != null && !unit.isSimilar(new ItemStack(unit.getType()));
    }

    /** Vanilla name, or provider:id. */
    private static String plain(ShopItem item) {
        return item.item().material() != null && item.item().provider().equals("minecraft") ? item.item().material().name() : item.item().reference();
    }

    /** Recalculates the loops; with the guard on, the price of each one is capped so it stops being profitable. */
    public List<LoopAudit.Loop> audit() {
        double discount = plugin.getConfig().getBoolean("shop.offers.enabled") ? Math.min(95, plugin.getConfig().getDouble("shop.offers.max-discount", 25)) : 0;
        loops = LoopAudit.run(items(), item -> item.buy() <= 0 ? -1 : item.buy() * (item.dynamic() ? demand.lowest() : 1) * (100 - discount) / 100 * (100 - ranks.maxDiscount()) / 100,
                item -> item.sell() * (item.dynamic() ? demand.highest() : 1) * (100 + ranks.maxBonus()) / 100);
        caps.clear();
        if (plugin.getConfig().getBoolean("shop.loop-guard", true)) {
            loops.forEach(loop -> caps.merge(loop.item().id(), (long) Math.floor(loop.cost() * 0.95), Math::min));
        }
        if (!loops.isEmpty()) {
            plugin.getLogger().warning(loops.size() + " artículo(s) podrían dar dinero gratis en el peor caso (demanda, ofertas y rangos al máximo)"
                    + (caps.isEmpty() ? "" : "; solo entonces se limita lo que paga la tienda") + ". Detalle: /rshop admin audit");
        }
        return loops;
    }

    public List<LoopAudit.Loop> loops() {
        return loops;
    }

    // ── queries ──

    public Collection<Category> categories() {
        return Collections.unmodifiableCollection(categories.values());
    }

    public Category category(String id) {
        return categories.get(id);
    }

    public List<ShopItem> items() {
        List<ShopItem> all = new ArrayList<>();
        categories.values().forEach(category -> all.addAll(category.items()));
        all.addAll(worth.values());
        return all;
    }

    public boolean visible(Player player, Category category) {
        Category parent = categories.get(category.parent());
        return category.enabled() && (category.permission().isEmpty() || player.hasPermission(category.permission())) && (parent == null || visible(player, parent));
    }

    /** Categories shown inside another one, or in the main menu when {@code parent} is empty. */
    public List<Category> inside(String parent) {
        return categories.values().stream().filter(category -> category.parent().equals(parent)).toList();
    }

    /** Items of a category and everything inside it. */
    public int count(Category category) {
        return shown(category).size() + inside(category.id()).stream().filter(Category::enabled).mapToInt(this::count).sum();
    }

    public Ranks ranks() {
        return ranks;
    }

    /** What a category shows now: everything, or the draw of this period when it rotates. */
    public List<ShopItem> shown(Category category) {
        if (category.rotationSlots() <= 0 || category.rotationSlots() >= category.items().size()) {
            return category.items();
        }
        List<ShopItem> items = new ArrayList<>(category.items());
        Collections.shuffle(items, new Random(category.id().hashCode() * 31L + period(category.rotationSeconds())));
        List<ShopItem> drawn = items.subList(0, category.rotationSlots());
        return category.items().stream().filter(drawn::contains).toList();
    }

    public static long period(long seconds) {
        return System.currentTimeMillis() / 1000 / seconds;
    }

    public static long left(long seconds) {
        return seconds - System.currentTimeMillis() / 1000 % seconds;
    }

    public long offersEvery() {
        return Math.max(60, Durations.parse(plugin.getConfig().getString("shop.offers.every", "24h"), 86400));
    }

    /** Item → discount (%) of the current period. The same for everybody, and it survives restarts. */
    public Map<ShopItem, Integer> offers() {
        if (!plugin.getConfig().getBoolean("shop.offers.enabled")) {
            return Map.of();
        }
        long period = period(offersEvery());
        if (period != offersPeriod) {
            offersPeriod = period;
            List<ShopItem> candidates = new ArrayList<>(categories.values().stream().filter(category -> category.enabled() && category.permission().isEmpty())
                    .flatMap(category -> shown(category).stream()).filter(item -> item.buy() > 0).toList());
            Random random = new Random(period * 7919);
            Collections.shuffle(candidates, random);
            int min = Math.max(1, plugin.getConfig().getInt("shop.offers.min-discount", 10));
            int max = Math.max(min, Math.min(95, plugin.getConfig().getInt("shop.offers.max-discount", 25)));
            Map<ShopItem, Integer> drawn = new LinkedHashMap<>();
            candidates.stream().limit(Math.max(0, plugin.getConfig().getInt("shop.offers.count", 7))).forEach(item -> drawn.put(item, min + random.nextInt(max - min + 1)));
            offers = drawn;
        }
        return offers;
    }

    public long buyPrice(ShopItem item) {
        return buyPrice(null, item);
    }

    /** Cents per unit now for this player (null = without rank), or 0 when it cannot be bought. */
    public long buyPrice(Player player, ShopItem item) {
        if (item.buy() <= 0) {
            return 0;
        }
        double off = (100 - offers().getOrDefault(item, 0)) / 100.0 * (100 - ranks.discount(player, categories.get(item.category()))) / 100;
        // Rounded first, so 3 × 1.0 does not become 3.0000000001 and one cent more.
        return Math.max(1, (long) Math.ceil(Math.round(item.buy() * demand.factor(item) * off * 1e4) / 1e4));
    }

    public long sellPrice(ShopItem item) {
        return sellPrice(null, item);
    }

    /** Cents per unit now for this player, or 0 when the server does not want it. Never more than buying it right now. */
    public long sellPrice(Player player, ShopItem item) {
        long price = (long) Math.floor(Math.round(item.sell() * demand.factor(item) * (100 + ranks.bonus(player, categories.get(item.category()))) / 100 * 1e4) / 1e4);
        price = Math.min(price, caps.getOrDefault(item.id(), Long.MAX_VALUE));
        return Math.max(0, item.buy() > 0 ? Math.min(price, buyPrice(player, item)) : price);
    }

    public double trend(ShopItem item) {
        return demand.factor(item);
    }

    public void resetDemand() {
        demand.reset();
    }

    /** The entry that pays for this stack, or null. */
    public ShopItem buyer(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        String custom = CustomItems.identify(stack);
        ShopItem found = sellable.get(custom != null ? custom : stack.getType().name());
        if (found != null && found.item().matches(stack)) {
            return found;
        }
        return exact.getOrDefault(stack.getType(), List.of()).stream().filter(item -> item.item().matches(stack)).findFirst().orElse(null);
    }

    /** Item by "category/key", by key or by reference. */
    public ShopItem find(String text) {
        return items().stream().filter(item -> text.equalsIgnoreCase(item.category() + "/" + item.key()) || text.equalsIgnoreCase(item.key()) || text.equalsIgnoreCase(item.id()))
                .findFirst().orElse(null);
    }

    public String name(ShopItem item) {
        if (!item.name().isEmpty()) {
            return item.name();
        }
        ItemStack stack = item.item() == null ? null : item.item().unit();
        return stack == null ? Text.escape(item.key()) : Text.itemName(stack);
    }

    // ── trading ──

    private boolean ready(Player player, ShopItem item) {
        if (!plugin.trading()) {
            plugin.msg().send(player, "trading-paused");
            return false;
        }
        if (!current(item)) {
            plugin.msg().send(player, "item-unavailable");
            return false;
        }
        return true;
    }

    /** False for an entry of before the last reload or edit: a menu left open must not trade at the old prices. */
    private boolean current(ShopItem item) {
        Category category = categories.get(item.category());
        return worth.get(item.key()) == item || category != null && category.items().stream().anyMatch(other -> other == item);
    }

    private String reference(ShopItem item, int amount) {
        return amount + "x " + (item.id().startsWith("snapshot:") ? item.category() + "/" + item.key() : item.id());
    }

    /** Buys up to {@code wanted} units: as many as fit and can be paid. */
    public boolean buy(Player player, ShopItem item, int wanted) {
        long price = buyPrice(player, item);
        if (!ready(player, item) || price <= 0 || wanted <= 0) {
            return false;
        }
        if (!item.permission().isEmpty() && !player.hasPermission(item.permission())) {
            plugin.msg().send(player, "no-permission");
            return false;
        }
        ItemStack unit = item.item() == null ? null : item.item().unit();
        if (unit == null && item.commands().isEmpty()) {
            plugin.msg().send(player, "item-unavailable");
            return false;
        }
        int amount = item.single() ? 1 : wanted;
        amount = unit == null ? amount : Math.min(amount, Inventories.space(player, unit));
        if (amount <= 0) {
            plugin.msg().send(player, "inventory-full");
            return false;
        }
        long total = Money.times(price, amount);
        String label = name(item);
        if (total < 0 || !plugin.bank().has(player.getUniqueId(), total)) {
            plugin.msg().send(player, "not-enough-money", "money", total < 0 ? "-" : Money.format(total), "balance", Money.format(plugin.bank().balance(player.getUniqueId())));
            return false;
        }
        ShopTradeEvent event = new ShopTradeEvent(player, ShopTradeEvent.Kind.SHOP_BUY, unit, amount, Money.toDouble(total));
        if (!event.callEvent()) {
            return false;
        }
        if (!plugin.bank().move("SHOP_BUY", reference(item, amount), player.getUniqueId(), player.getName(), -total)) {
            plugin.msg().send(player, "money-error");
            return false;
        }
        if (unit != null) {
            give(player, item, unit, amount);
        }
        for (String command : item.commands()) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command.replace("%player%", player.getName()).replace("%uuid%", player.getUniqueId().toString())
                    .replace("%amount%", String.valueOf(amount)));
        }
        demand.trade(item, amount);
        plugin.savePlayer(player);
        plugin.msg().send(player, "bought", "amount", String.valueOf(amount), "item", label, "money", Money.format(total));
        return true;
    }

    /** Items that do not stack are created one by one: each copy has its own id. */
    private static void give(Player player, ShopItem item, ItemStack unit, int amount) {
        boolean stacks = unit.getMaxStackSize() > 1;
        for (int i = 0; i < (stacks ? 1 : amount); i++) {
            ItemStack made = stacks ? unit.asQuantity(amount) : item.item().unit();
            Inventories.give(player, made == null ? unit : made)
                    .forEach(rest -> player.getWorld().dropItem(player.getLocation(), rest).setOwner(player.getUniqueId()));
        }
    }

    /** Sells up to {@code wanted} units of one item. */
    public boolean sell(Player player, ShopItem item, int wanted) {
        long price = sellPrice(player, item);
        if (!ready(player, item) || price <= 0 || wanted <= 0) {
            return false;
        }
        ItemStack unit = item.item().unit();
        int amount = Math.min(wanted, Inventories.count(player, item.item()::matches));
        if (amount <= 0 || unit == null) {
            plugin.msg().send(player, "nothing-to-sell");
            return false;
        }
        long total = Money.times(price, amount);
        if (total < 0 || !new ShopTradeEvent(player, ShopTradeEvent.Kind.SHOP_SELL, unit, amount, Money.toDouble(total)).callEvent()
                || !Inventories.take(player, item.item()::matches, amount)) {
            return false;
        }
        if (!plugin.bank().move("SHOP_SELL", reference(item, amount), player.getUniqueId(), player.getName(), total)) {
            Inventories.give(player, unit.asQuantity(amount));
            plugin.msg().send(player, "money-error");
            return false;
        }
        demand.trade(item, -amount);
        plugin.savePlayer(player);
        plugin.msg().send(player, "sold", "amount", String.valueOf(amount), "item", name(item), "money", Money.format(total));
        return true;
    }

    /** What the server pays for a stack as it is, or null. Worn vanilla items are paid by what is left of them. */
    public Line line(Player player, ItemStack stack) {
        ShopItem item = buyer(stack);
        double factor = 1;
        if (item == null && stack != null && !stack.isEmpty() && plugin.getConfig().getBoolean("shop.selling.damaged.enabled", true)
                && stack.getItemMeta() instanceof Damageable meta && meta.hasDamage() && CustomItems.identify(stack) == null) {
            int max = meta.hasMaxDamage() ? meta.getMaxDamage() : stack.getType().getMaxDurability();
            factor = max <= 0 ? 0 : Math.max(0, max - meta.getDamage()) / (double) max * Math.max(0, Math.min(1, plugin.getConfig().getDouble("shop.selling.damaged.factor", 0.8)));
            ItemStack fresh = stack.clone();
            meta.setDamage(0);
            fresh.setItemMeta(meta);
            item = buyer(fresh);
        }
        long each = item == null ? 0 : (long) Math.floor(sellPrice(player, item) * factor);
        return each <= 0 ? null : new Line(item, stack.getAmount(), each);
    }

    private ShulkerBox box(ItemStack stack) {
        return stack != null && stack.getAmount() == 1 && plugin.getConfig().getBoolean("shop.selling.shulker-boxes", true)
                && stack.getType().name().endsWith("SHULKER_BOX") && stack.getItemMeta() instanceof BlockStateMeta meta && meta.hasBlockState()
                && CustomItems.identify(stack) == null && meta.getBlockState() instanceof ShulkerBox box ? box : null;
    }

    /** The stack itself, or what is inside when it is a shulker box (the box is never sold with its content). */
    public List<Line> lines(Player player, ItemStack stack) {
        Line whole = line(player, stack);
        ShulkerBox box = whole == null ? box(stack) : null;
        if (box == null) {
            return whole == null ? List.of() : List.of(whole);
        }
        List<Line> lines = new ArrayList<>();
        for (ItemStack inside : box.getInventory().getContents()) {
            Line line = line(player, inside);
            if (line != null) {
                lines.add(line);
            }
        }
        return lines;
    }

    /** What is left of a stack after selling it, without touching the refused items; the same stack when nothing is sold. */
    private ItemStack rest(Player player, ItemStack stack, Set<Lot> refused) {
        Line whole = line(player, stack);
        if (whole != null) {
            return refused.contains(new Lot(whole.item(), whole.each())) ? stack : null;
        }
        ShulkerBox box = box(stack);
        if (box == null) {
            return stack;
        }
        for (int i = 0; i < box.getInventory().getSize(); i++) {
            Line line = line(player, box.getInventory().getItem(i));
            if (line != null && !refused.contains(new Lot(line.item(), line.each()))) {
                box.getInventory().setItem(i, null);
            }
        }
        ItemStack left = stack.clone();
        BlockStateMeta meta = (BlockStateMeta) left.getItemMeta();
        meta.setBlockState(box);
        left.setItemMeta(meta);
        return left;
    }

    /** Slots that "sell everything" takes: never tools, armour nor boxes, which are only sold on purpose. */
    public List<Integer> bulk(Player player) {
        List<Integer> slots = new ArrayList<>();
        ItemStack[] contents = player.getInventory().getStorageContents();
        for (int slot = 0; slot < contents.length; slot++) {
            if (contents[slot] != null && contents[slot].getType().getMaxDurability() == 0 && line(player, contents[slot]) != null) {
                slots.add(slot);
            }
        }
        return slots;
    }

    public Sale quote(Player player) {
        return quote(player, bulk(player));
    }

    public Sale quote(Player player, Collection<Integer> slots) {
        int items = 0;
        long money = 0;
        for (int slot : slots) {
            for (Line line : lines(player, player.getInventory().getItem(slot))) {
                items += line.units();
                money += line.each() * line.units();
            }
        }
        return new Sale(items, money);
    }

    public void sellAll(Player player) {
        sellSlots(player, bulk(player));
    }

    /** Sells what there is in these storage slots (0-35) in one payment: either everything is taken and paid, or nothing. */
    public boolean sellSlots(Player player, Collection<Integer> slots) {
        if (!plugin.trading()) {
            plugin.msg().send(player, "trading-paused");
            return false;
        }
        ItemStack[] before = copy(player);
        Map<Lot, Integer> lots = new LinkedHashMap<>();
        for (int slot : new java.util.TreeSet<>(slots)) {
            if (slot >= 0 && slot < before.length) {
                lines(player, before[slot]).forEach(line -> lots.merge(new Lot(line.item(), line.each()), line.units(), Integer::sum));
            }
        }
        if (lots.isEmpty()) {
            plugin.msg().send(player, "nothing-to-sell");
            return false;
        }
        Set<Lot> refused = new HashSet<>();
        long total = 0;
        int units = 0;
        for (Map.Entry<Lot, Integer> lot : lots.entrySet()) {
            long money = Money.times(lot.getKey().each(), lot.getValue());
            if (money < 0 || total + money < 0 || !new ShopTradeEvent(player, ShopTradeEvent.Kind.SHOP_SELL, lot.getKey().item().item().unit(), lot.getValue(), Money.toDouble(money)).callEvent()) {
                refused.add(lot.getKey());
            } else {
                total += money;
                units += lot.getValue();
            }
        }
        lots.keySet().removeAll(refused);
        // Another plugin may have changed the inventory while it was asked.
        if (lots.isEmpty() || !java.util.Arrays.equals(before, copy(player))) {
            return false;
        }
        ItemStack[] after = before.clone();
        for (int slot : new HashSet<>(slots)) {
            if (slot >= 0 && slot < after.length && after[slot] != null) {
                after[slot] = rest(player, after[slot], refused);
            }
        }
        player.getInventory().setStorageContents(after);
        String note = String.join(", ", lots.entrySet().stream().limit(8).map(lot -> reference(lot.getKey().item(), lot.getValue())).toList()) + (lots.size() > 8 ? "..." : "");
        if (!plugin.bank().move("SHOP_SELL", note, player.getUniqueId(), player.getName(), total)) {
            player.getInventory().setStorageContents(before);
            plugin.msg().send(player, "money-error");
            return false;
        }
        lots.forEach((lot, amount) -> demand.trade(lot.item(), -amount));
        plugin.savePlayer(player);
        Set<ShopItem> kinds = new HashSet<>();
        lots.keySet().forEach(lot -> kinds.add(lot.item()));
        plugin.msg().send(player, kinds.size() == 1 ? "sold" : "sold-many", "amount", String.valueOf(units), "item", name(kinds.iterator().next()),
                "money", Money.format(total), "kinds", String.valueOf(kinds.size()));
        return true;
    }

    private static ItemStack[] copy(Player player) {
        return java.util.Arrays.stream(player.getInventory().getStorageContents()).map(item -> item == null || item.isEmpty() ? null : item.clone()).toArray(ItemStack[]::new);
    }

    // ── editor ──

    public static boolean validId(String id) {
        return id.matches("[a-z0-9_-]{1,32}");
    }

    /** Changes a category file (comments are kept) and reloads the shop. The path separator of {@code yaml} is \u001F. */
    public boolean edit(String id, Consumer<YamlConfiguration> change) {
        boolean saved = write(id, change);
        if (saved) {
            load();
        }
        return saved;
    }

    private boolean write(String id, Consumer<YamlConfiguration> change) {
        File file = new File(folder(), id + ".yml");
        YamlConfiguration yaml = file.isFile() ? read(file) : new YamlConfiguration();
        if (yaml == null || !validId(id)) {
            return false;
        }
        yaml.options().pathSeparator('\u001F');
        change.accept(yaml);
        try {
            AtomicFiles.write(file.toPath(), yaml.saveToString());
        } catch (IOException ex) {
            plugin.getLogger().severe("No se pudo guardar shop/categories/" + id + ".yml: " + ex.getMessage());
            return false;
        }
        return true;
    }

    /**
     * Saves places in the main menu (empty id) or in a category.
     *
     * @param sections places of the categories, null to go back to automatic
     * @param items    places of the items of the category, by key
     */
    public boolean arrange(String id, Map<String, Place> sections, Map<String, Place> items) {
        boolean saved = true;
        for (Map.Entry<String, Place> section : sections.entrySet()) {
            saved &= write(section.getKey(), yaml -> yaml.set("slot", section.getValue() == null ? null : section.getValue().slot()));
        }
        if (!items.isEmpty()) {
            saved &= write(id, yaml -> items.forEach((key, place) -> {
                ConfigurationSection item = yaml.getConfigurationSection("items").getConfigurationSection(key);
                item.set("page", place == null || place.page() == 0 ? null : place.page() + 1);
                item.set("slot", place == null ? null : place.slot());
            }));
        }
        load();
        return saved;
    }

    public boolean create(String id) {
        return validId(id) && !categories.containsKey(id) && edit(id, yaml -> {
            yaml.set("name", id);
            yaml.set("icon", "CHEST");
            yaml.set("order", 100);
            yaml.set("enabled", false);
            yaml.createSection("items");
        });
    }

    public boolean delete(String id) {
        File file = new File(folder(), id + ".yml");
        boolean moved = validId(id) && file.isFile() && file.renameTo(new File(folder(), id + ".yml.deleted-" + System.currentTimeMillis()));
        if (moved) {
            load();
        }
        return moved;
    }

    /** Adds an item (or changes its prices); vanilla and plugin items are saved by id, anything else as an exact copy. */
    public boolean put(String category, String reference, long buy, long sell) {
        return edit(category, yaml -> {
            ConfigurationSection items = yaml.isConfigurationSection("items") ? yaml.getConfigurationSection("items") : yaml.createSection("items");
            String key = reference;
            if (reference.startsWith("snapshot:")) {
                Set<String> used = new HashSet<>(items.getKeys(false));
                int number = 1;
                while (used.contains("custom_" + number)) {
                    number++;
                }
                key = "custom_" + number;
            }
            ConfigurationSection item = items.isConfigurationSection(key) ? items.getConfigurationSection(key) : items.createSection(key);
            if (!key.equals(reference)) {
                item.set("item", reference);
            }
            price(item, "buy", buy);
            price(item, "sell", sell);
        });
    }

    public boolean price(String category, String key, String field, long cents) {
        return edit(category, yaml -> price(yaml.getConfigurationSection("items").getConfigurationSection(key), field, cents));
    }

    private static void price(ConfigurationSection item, String field, long cents) {
        item.set(field, cents <= 0 ? null : cents % 100 == 0 ? (Object) (cents / 100) : Money.toDouble(cents));
    }

    public boolean remove(String category, String key) {
        return edit(category, yaml -> yaml.getConfigurationSection("items").set(key, null));
    }

    public List<ShopItem> search(Player player, String text) {
        String wanted = text.toLowerCase(Locale.ROOT);
        return categories.values().stream().filter(category -> visible(player, category)).flatMap(category -> shown(category).stream())
                .filter(item -> item.key().toLowerCase(Locale.ROOT).replace('_', ' ').contains(wanted) || item.key().toLowerCase(Locale.ROOT).contains(wanted)
                        || Text.strip(name(item)).toLowerCase(Locale.ROOT).contains(wanted)).toList();
    }
}
