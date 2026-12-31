package dev.privalo.shop;

import org.bukkit.command.PluginCommand;
import org.bukkit.command.Command;
import java.util.ArrayList;
import java.util.TreeSet;
import java.util.List;
import dev.privalo.shop.api.RadiantShopApi;
import dev.privalo.shop.auction.Auctions;
import dev.privalo.shop.command.AuctionCommand;
import dev.privalo.shop.command.MainCommand;
import dev.privalo.shop.command.MoneyCommands;
import dev.privalo.shop.command.OrderCommand;
import dev.privalo.shop.command.ShopCommand;
import dev.privalo.shop.core.CustomItems;
import dev.privalo.shop.core.RadiantPlugin;
import dev.privalo.shop.core.Spawners;
import dev.privalo.shop.core.VaultHook;
import dev.privalo.shop.data.Mailbox;
import dev.privalo.shop.data.Store;
import dev.privalo.shop.money.Bank;
import dev.privalo.shop.money.ExternalBank;
import dev.privalo.shop.money.Ledger;
import dev.privalo.shop.money.Money;
import dev.privalo.shop.money.VaultProvider;
import dev.privalo.shop.order.Orders;
import dev.privalo.shop.shop.Demand;
import dev.privalo.shop.shop.Shop;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/** RadiantShop: currency, shop, auction house and buy orders. */
public final class RadiantShop extends RadiantPlugin implements Listener {

    private static final List<String> MONEY_COMMANDS = List.of("balance", "pay", "baltop", "eco");

    private final VaultHook vault = new VaultHook();
    private final Set<UUID> unsaved = new HashSet<>();
    private Store store;
    private Ledger ledger;
    private Bank bank;
    private boolean internal;
    private Mailbox mailbox;
    private Shop shop;
    private Auctions auctions;
    private Orders orders;

    @Override
    protected String[] openSections() {
        return new String[]{"shop.ranks"};
    }

    @Override
    public void onEnable() {
        startCore();
        try {
            store = new Store(getLogger(), new File(getDataFolder(), "data/shop.db"));
        } catch (SQLException ex) {
            getLogger().log(Level.SEVERE, "No se pudo abrir data/shop.db; el plugin se desactiva para no perder dinero ni ítems", ex);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        ledger = new Ledger(store);
        startEconomy();
        configure();
        mailbox = new Mailbox(this, store);
        shop = new Shop(this, new Demand(store));
        shop.load();
        auctions = new Auctions(this, store);
        orders = new Orders(this, store);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(new Spawners(this), this);
        MoneyCommands money = new MoneyCommands(this);
        for (String name : MONEY_COMMANDS) {
            command(name, money);
        }
        ShopCommand shopCommand = new ShopCommand(this);
        command("shop", shopCommand);
        command("sellgui", shopCommand);
        command("ah", new AuctionCommand(this));
        command("orders", new OrderCommand(this));
        command("rshop", new MainCommand(this));
        Bukkit.getOnlinePlayers().forEach(this::register);
        RadiantShopApi.init(this);
        // Everything that depends on plugins that enable later: their economy, items and recipes.
        later(1, () -> {
            if (!internal) {
                vault.setup(getLogger());
            } else if (getConfig().getBoolean("economy.replace-commands", true)) {
                takeCommands();
            }
            shop.audit();
            registerPlaceholders();
        });
        CustomItems.onOraxenReload(this, shop::audit);
        Bukkit.getScheduler().runTaskTimer(this, this::everyMinute, 1200, 1200);
        Bukkit.getScheduler().runTaskTimer(this, store::flush, 200, 200);
        store.purge(getConfig().getInt("economy.log-days", 60));
        getLogger().info("RadiantShop " + getPluginMeta().getVersion() + " activado.");
    }

    /** AUTO keeps the economy the server already uses, so nobody loses their balance by installing the plugin. */
    private void startEconomy() {
        String mode = getConfig().getString("economy.mode", "AUTO").toUpperCase(Locale.ROOT);
        var others = VaultProvider.others(this);
        internal = mode.equals("INTERNAL") || !mode.equals("VAULT") && others.isEmpty();
        if (internal) {
            bank = ledger;
            boolean registered = VaultProvider.register(this, getConfig().getString("economy.vault-priority", "Highest"));
            getLogger().info("Economía propia activa" + (registered ? " y registrada en Vault." : "; sin Vault, otros plugins no pueden usarla."));
            return;
        }
        bank = new ExternalBank(vault, store);
        if (others.isEmpty()) {
            getLogger().warning("economy.mode es VAULT, pero todavía no hay ninguna economía registrada en Vault.");
        } else {
            vault.setup(getLogger());
            getLogger().info("Se usa la economía de " + others.get(0).getPlugin().getName() + ". Para usar la de RadiantShop: economy.mode: INTERNAL, reiniciar y /rshop admin import confirm.");
        }
    }

    /** With our own economy, /balance, /pay, /baltop and /eco of another plugin would move money nobody uses. */
    private void takeCommands() {
        var known = Bukkit.getCommandMap().getKnownCommands();
        Set<String> replaced = new TreeSet<>();
        for (String name : MONEY_COMMANDS) {
            PluginCommand ours = getCommand(name);
            if (ours == null) {
                continue;
            }
            List<String> labels = new ArrayList<>(ours.getAliases());
            labels.add(name);
            for (String label : labels) {
                Command current = known.get(label);
                if (current != null && current != ours) {
                    known.put(label, ours);
                    replaced.add("/" + label);
                }
            }
        }
        if (!replaced.isEmpty()) {
            Bukkit.getOnlinePlayers().forEach(Player::updateCommands);
            getLogger().info("Comandos de dinero de otro plugin sustituidos: " + String.join(", ", replaced) + ".");
        }
    }

    private void configure() {
        Money.style(getConfig().getString("economy.symbol", "$"), getConfig().getBoolean("economy.symbol-before", true));
        ledger.starting(internal ? cents("economy.starting-balance") : 0);
    }

    @Override
    public void onDisable() {
        RadiantShopApi.init(null);
        stopCore();
        savePlayers();
        if (store != null) {
            store.close();
        }
    }

    private void registerPlaceholders() {
        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") == null) {
            return;
        }
        try {
            new dev.privalo.shop.hook.ShopExpansion(this).register();
        } catch (LinkageError ex) {
            getLogger().warning("No se pudo registrar la expansión de PlaceholderAPI: " + ex.getMessage());
        }
    }

    /** Everything except economy.mode, which needs a restart. */
    public long reload() {
        long start = System.currentTimeMillis();
        reloadCore();
        configure();
        if (!internal) {
            vault.setup(getLogger());
        }
        shop.load();
        return System.currentTimeMillis() - start;
    }

    private void everyMinute() {
        if (!internal && !vault.available()) {
            vault.setup(getLogger());
        }
        Bukkit.getOnlinePlayers().forEach(this::remember);
    }

    // ── players ──

    /** Richest first, with the balances of the online players as they are now even if another plugin keeps the money. */
    public List<Ledger.Account> top() {
        Bukkit.getOnlinePlayers().forEach(this::remember);
        if (!internal) {
            ledger.refreshTop();
        }
        return ledger.top();
    }

    private void remember(Player player) {
        if (!internal && bank.available()) {
            ledger.remember(player.getUniqueId(), player.getName(), bank.balance(player.getUniqueId()));
        }
    }

    private void register(Player player) {
        ledger.open(player.getUniqueId(), player.getName());
        remember(player);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        register(player);
        later(60, () -> {
            int waiting = mailbox.of(player.getUniqueId()).size();
            if (player.isOnline() && waiting > 0) {
                msg().send(player, "mailbox-reminder", "count", String.valueOf(waiting));
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        unsaved.remove(event.getPlayer().getUniqueId());
        remember(event.getPlayer());
    }

    /**
     * Writes the player file at the end of the tick: after a crash, the inventory and the money must tell the same story
     * (otherwise sold items would come back).
     */
    public void savePlayer(Player player) {
        if (getConfig().getBoolean("safety.save-player-after-trade", true) && unsaved.add(player.getUniqueId()) && unsaved.size() == 1) {
            sync(this::savePlayers);
        }
    }

    private void savePlayers() {
        for (UUID id : unsaved) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) {
                player.saveData();
            }
        }
        unsaved.clear();
    }

    /** Known player by name, online or not; null when nobody with that name has played. */
    public UUID findPlayer(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return online.getUniqueId();
        }
        UUID known = ledger.find(name);
        if (known != null) {
            return known;
        }
        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
        return cached == null ? null : cached.getUniqueId();
    }

    /** Message for a player if they are online. */
    public void notify(UUID id, String key, String... kv) {
        Player player = Bukkit.getPlayer(id);
        if (player != null) {
            msg().send(player, key, kv);
        }
    }

    // ── shared by shop, auctions and orders ──

    /** False while the disk fails or there is no economy: nothing can be bought or sold. */
    public boolean trading() {
        return store.healthy() && bank.available();
    }

    public long cents(String path) {
        return Math.max(0, Money.cents(getConfig().getDouble(path)));
    }

    /** auctions.blacklist: materials or references of other plugins. */
    public boolean blocked(ItemStack item) {
        String custom = CustomItems.identify(item);
        return getConfig().getStringList("auctions.blacklist").stream().anyMatch(entry -> entry.equalsIgnoreCase(item.getType().name()) || entry.equalsIgnoreCase(custom));
    }

    public Store store() {
        return store;
    }

    public Ledger ledger() {
        return ledger;
    }

    public Bank bank() {
        return bank;
    }

    /** True when the money is ours. */
    public boolean internal() {
        return internal;
    }

    public Mailbox mailbox() {
        return mailbox;
    }

    public Shop shop() {
        return shop;
    }

    public Auctions auctions() {
        return auctions;
    }

    public Orders orders() {
        return orders;
    }
}
