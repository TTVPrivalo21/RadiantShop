package dev.privalo.shop.auction;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.api.ShopTradeEvent;
import dev.privalo.shop.core.Database;
import dev.privalo.shop.core.Durations;
import dev.privalo.shop.core.Text;
import dev.privalo.shop.data.Mailbox;
import dev.privalo.shop.data.Parcel;
import dev.privalo.shop.data.Store;
import dev.privalo.shop.money.Bank;
import dev.privalo.shop.money.Money;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.permissions.PermissionAttachmentInfo;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The auction house. An auction leaves the map before the money moves, so a second click finds nothing to buy; the money,
 * the state of the auction and the item in the mailbox are one transaction. Main thread only.
 */
public final class Auctions {

    private final RadiantShop plugin;
    private final Store store;
    private final Map<Long, Auction> active = new LinkedHashMap<>();
    private long nextId;

    public Auctions(RadiantShop plugin, Store store) {
        this.plugin = plugin;
        this.store = store;
        nextId = store.nextId("auctions");
        store.rows("SELECT * FROM auctions WHERE state = 'ACTIVE' ORDER BY id", row -> {
            byte[] item = Store.item(row);
            if (item == null) {
                plugin.getLogger().severe("La subasta " + row.getLong("id") + " está dañada; se conserva en la base de datos sin publicarla.");
                return;
            }
            Auction auction = new Auction(row.getLong("id"), UUID.fromString(row.getString("seller")), row.getString("seller_name"), item,
                    row.getInt("bidding") == 1, row.getLong("price"), row.getLong("created"), row.getLong("expires"));
            if (row.getString("bidder") != null) {
                auction.bid(UUID.fromString(row.getString("bidder")), row.getString("bidder_name"), row.getLong("bid"), row.getLong("expires"));
            }
            active.put(auction.id(), auction);
        });
        Bukkit.getScheduler().runTaskTimer(plugin, this::expire, 40, 20);
    }

    public Collection<Auction> active() {
        return List.copyOf(active.values());
    }

    public Auction get(long id) {
        return active.get(id);
    }

    public List<Auction> of(UUID seller) {
        return active.values().stream().filter(auction -> auction.seller().equals(seller)).toList();
    }

    /** Highest radiantshop.auctions.&lt;n&gt; of the player, or the default of config.yml. */
    public int limit(Player player) {
        int limit = plugin.getConfig().getInt("auctions.max-per-player", 5);
        if (player.hasPermission("radiantshop.auctions.unlimited")) {
            return Integer.MAX_VALUE;
        }
        for (PermissionAttachmentInfo info : player.getEffectivePermissions()) {
            String name = info.getPermission();
            if (info.getValue() && name.matches("radiantshop\\.auctions\\.\\d{1,6}")) {
                limit = Math.max(limit, Integer.parseInt(name.substring(name.lastIndexOf('.') + 1)));
            }
        }
        return limit;
    }

    public long fee(long price) {
        double percent = plugin.getConfig().getDouble("auctions.listing-fee.percent", 2);
        long fee = Money.percent(price, percent);
        return percent <= 0 ? 0 : Math.max(plugin.cents("auctions.listing-fee.min"), Math.min(plugin.cents("auctions.listing-fee.max"), fee));
    }

    private long tax(long price) {
        return Money.percent(price, Math.max(0, Math.min(100, plugin.getConfig().getDouble("auctions.sale-tax", 5))));
    }

    private boolean refuse(Player player, String key, String... kv) {
        plugin.msg().send(player, key, kv);
        return false;
    }

    private boolean allowed(Player player) {
        if (!plugin.trading()) {
            return refuse(player, "trading-paused");
        }
        return !plugin.getConfig().getStringList("disabled-worlds").contains(player.getWorld().getName()) || refuse(player, "disabled-world");
    }

    /** Puts {@code amount} units of the held item up for sale. */
    public boolean create(Player player, long price, int amount, boolean bidding, long seconds) {
        if (!allowed(player)) {
            return false;
        }
        ItemStack held = player.getInventory().getItemInMainHand();
        long min = plugin.cents("auctions.min-price");
        long max = plugin.cents("auctions.max-price");
        if (held.isEmpty() || amount < 1 || amount > held.getAmount()) {
            return refuse(player, "hold-item", "count", String.valueOf(held.getAmount()));
        }
        if (price < min || price > max) {
            return refuse(player, "price-range", "min", Money.format(min), "max", Money.format(max));
        }
        if (plugin.blocked(held)) {
            return refuse(player, "item-blocked");
        }
        int limit = limit(player);
        if (of(player.getUniqueId()).size() >= limit) {
            return refuse(player, "auction-limit", "limit", String.valueOf(limit));
        }
        long longest = Durations.parse(plugin.getConfig().getString("auctions.max-duration", "7d"), 604800);
        long duration = Math.max(60, Math.min(longest, seconds > 0 ? seconds : Durations.parse(plugin.getConfig().getString("auctions.duration", "48h"), 172800)));
        long fee = fee(price);
        if (!plugin.bank().has(player.getUniqueId(), fee)) {
            return refuse(player, "not-enough-money", "money", Money.format(fee), "balance", Money.format(plugin.bank().balance(player.getUniqueId())));
        }
        ItemStack offered = held.asQuantity(amount);
        long now = System.currentTimeMillis();
        Auction auction = new Auction(nextId++, player.getUniqueId(), player.getName(), offered.serializeAsBytes(), bidding, price, now, now + duration * 1000);
        player.getInventory().setItemInMainHand(amount == held.getAmount() ? null : held.asQuantity(held.getAmount() - amount));
        boolean paid = plugin.bank().move("AUCTION_FEE", "#" + auction.id(), connection -> insert(connection, auction),
                List.of(new Bank.Change(player.getUniqueId(), player.getName(), -fee)));
        if (!paid) {
            player.getInventory().addItem(offered);
            return refuse(player, "money-error");
        }
        active.put(auction.id(), auction);
        plugin.savePlayer(player);
        String[] kv = {"item", label(auction), "money", Money.format(price), "fee", Money.format(fee), "time", Text.time(duration), "player", player.getName()};
        plugin.msg().send(player, bidding ? "auction-created-bid" : "auction-created", kv);
        if (plugin.getConfig().getBoolean("auctions.announce") && price >= plugin.cents("auctions.announce-from")) {
            plugin.msg().broadcast("auction-announce", kv);
        }
        return true;
    }

    private static void insert(Connection connection, Auction auction) throws SQLException {
        Database.update(connection, "INSERT INTO auctions (id, seller, seller_name, item, hash, bidding, price, created, expires, state) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE')",
                auction.id(), auction.seller().toString(), auction.sellerName(), auction.bytes(), Store.hash(auction.bytes()), auction.bidding() ? 1 : 0,
                auction.price(), auction.created(), auction.expires());
    }

    public static String label(Auction auction) {
        ItemStack item = auction.item();
        return Text.itemName(item) + (item.getAmount() > 1 ? " x" + item.getAmount() : "");
    }

    /** Buys a fixed-price listing. {@code seen} is the price shown to the player: it must still be the same. */
    public boolean buy(Player player, long id, long seen) {
        if (!allowed(player)) {
            return false;
        }
        Auction auction = active.get(id);
        if (auction == null || auction.bidding() || auction.price() != seen || auction.secondsLeft() <= 0) {
            return refuse(player, "auction-gone");
        }
        if (auction.seller().equals(player.getUniqueId())) {
            return refuse(player, "auction-own");
        }
        if (!plugin.bank().has(player.getUniqueId(), auction.price())) {
            return refuse(player, "not-enough-money", "money", Money.format(auction.price()), "balance", Money.format(plugin.bank().balance(player.getUniqueId())));
        }
        if (!new ShopTradeEvent(player, ShopTradeEvent.Kind.AUCTION_BUY, auction.item().asOne(), auction.amount(), Money.toDouble(auction.price())).callEvent()) {
            return false;
        }
        active.remove(id);
        Parcel parcel = sell(auction, player.getUniqueId(), player.getName(), auction.price(), true);
        if (parcel == null) {
            active.put(id, auction);
            return refuse(player, "money-error");
        }
        plugin.msg().send(player, "auction-bought", "item", label(auction), "money", Money.format(auction.price()), "player", auction.sellerName());
        plugin.mailbox().deliver(player, parcel);
        return true;
    }

    /** Pays the seller and leaves the item in the buyer's mailbox. {@code charge} is false for bids, already paid. Null when the money failed. */
    private Parcel sell(Auction auction, UUID buyer, String buyerName, long price, boolean charge) {
        long tax = tax(price);
        Parcel parcel = plugin.mailbox().create(buyer, auction.item().asOne().serializeAsBytes(), auction.amount(), "auction");
        List<Bank.Change> changes = new ArrayList<>();
        if (charge) {
            changes.add(new Bank.Change(buyer, buyerName, -price));
        }
        changes.add(new Bank.Change(auction.seller(), auction.sellerName(), price - tax));
        int amount = parcel.amount();
        boolean done = plugin.bank().move("AUCTION_SALE", "#" + auction.id() + " " + buyerName + " <- " + auction.sellerName(), connection -> {
            Database.update(connection, "UPDATE auctions SET state = 'SOLD' WHERE id = ?", auction.id());
            Mailbox.insert(connection, parcel, amount);
            Store.trade(connection, new Store.Trade(System.currentTimeMillis(), "AUCTION", auction.bytes(), amount, price, buyer, buyerName, auction.seller(), auction.sellerName()));
        }, changes);
        if (!done) {
            return null;
        }
        plugin.mailbox().add(parcel);
        plugin.notify(auction.seller(), "auction-sold", "item", label(auction), "money", Money.format(price - tax), "tax", Money.format(tax), "player", buyerName);
        return parcel;
    }

    public long minimumBid(Auction auction) {
        return auction.bidder() == null ? auction.price()
                : auction.bid() + Math.max(1, Money.percent(auction.bid(), Math.max(0, plugin.getConfig().getDouble("auctions.bid-increment", 5))));
    }

    /** The money of the best bid is held; the previous bidder gets theirs back in the same transaction. */
    public boolean bid(Player player, long id, long cents) {
        if (!allowed(player)) {
            return false;
        }
        Auction auction = active.get(id);
        if (auction == null || !auction.bidding() || auction.secondsLeft() <= 0) {
            return refuse(player, "auction-gone");
        }
        if (auction.seller().equals(player.getUniqueId())) {
            return refuse(player, "auction-own");
        }
        if (player.getUniqueId().equals(auction.bidder())) {
            return refuse(player, "bid-already");
        }
        long minimum = minimumBid(auction);
        if (cents < minimum || cents > plugin.cents("auctions.max-price")) {
            return refuse(player, "bid-low", "money", Money.format(minimum));
        }
        if (!plugin.bank().has(player.getUniqueId(), cents)) {
            return refuse(player, "not-enough-money", "money", Money.format(cents), "balance", Money.format(plugin.bank().balance(player.getUniqueId())));
        }
        if (!new ShopTradeEvent(player, ShopTradeEvent.Kind.AUCTION_BID, auction.item().asOne(), auction.amount(), Money.toDouble(cents)).callEvent()) {
            return false;
        }
        long extension = Durations.parse(plugin.getConfig().getString("auctions.bid-extension", "1m"), 60) * 1000;
        long expires = Math.max(auction.expires(), System.currentTimeMillis() + extension);
        List<Bank.Change> changes = new ArrayList<>(List.of(new Bank.Change(player.getUniqueId(), player.getName(), -cents)));
        UUID previous = auction.bidder();
        if (previous != null) {
            changes.add(new Bank.Change(previous, auction.bidderName(), auction.bid()));
        }
        if (!plugin.bank().move("AUCTION_BID", "#" + id, connection -> Database.update(connection,
                "UPDATE auctions SET bidder = ?, bidder_name = ?, bid = ?, expires = ? WHERE id = ?", player.getUniqueId().toString(), player.getName(), cents, expires, id), changes)) {
            return refuse(player, "money-error");
        }
        if (previous != null) {
            plugin.notify(previous, "bid-outbid", "item", label(auction), "money", Money.format(cents), "player", player.getName());
        }
        auction.bid(player.getUniqueId(), player.getName(), cents, expires);
        plugin.msg().send(player, "bid-placed", "item", label(auction), "money", Money.format(cents));
        plugin.notify(auction.seller(), "bid-received", "item", label(auction), "money", Money.format(cents), "player", player.getName());
        return true;
    }

    /** Back to the seller's mailbox; the best bidder is refunded. */
    public boolean cancel(Auction auction, String reason) {
        if (!store.healthy() || !active.remove(auction.id(), auction)) {
            return false;
        }
        if (!giveBack(auction, reason)) {
            active.put(auction.id(), auction);
            return false;
        }
        return true;
    }

    private boolean giveBack(Auction auction, String reason) {
        Parcel parcel = plugin.mailbox().create(auction.seller(), auction.item().asOne().serializeAsBytes(), auction.amount(), reason);
        int amount = parcel.amount();
        Database.Task task = connection -> {
            Database.update(connection, "UPDATE auctions SET state = 'ENDED' WHERE id = ?", auction.id());
            Mailbox.insert(connection, parcel, amount);
        };
        if (auction.bidder() != null) {
            if (!plugin.bank().move("AUCTION_REFUND", "#" + auction.id(), task, List.of(new Bank.Change(auction.bidder(), auction.bidderName(), auction.bid())))) {
                return false;
            }
            plugin.notify(auction.bidder(), "bid-refunded", "item", label(auction), "money", Money.format(auction.bid()));
        } else {
            store.write(task);
        }
        plugin.mailbox().add(parcel);
        return true;
    }

    private void expire() {
        if (!plugin.trading()) {
            return;
        }
        for (Auction auction : active()) {
            if (auction.secondsLeft() > 0 || !active.remove(auction.id(), auction)) {
                continue;
            }
            if (auction.bidder() != null) {
                if (sell(auction, auction.bidder(), auction.bidderName(), auction.bid(), false) == null) {
                    active.put(auction.id(), auction);
                } else {
                    plugin.notify(auction.bidder(), "auction-won", "item", label(auction), "money", Money.format(auction.bid()));
                }
            } else if (giveBack(auction, "expired")) {
                plugin.notify(auction.seller(), "auction-expired", "item", label(auction));
            } else {
                active.put(auction.id(), auction);
            }
        }
    }

    public List<Auction> search(String text) {
        String wanted = text.toLowerCase(Locale.ROOT);
        return active.values().stream().filter(auction -> auction.sellerName().toLowerCase(Locale.ROOT).contains(wanted)
                || auction.item().getType().name().toLowerCase(Locale.ROOT).replace('_', ' ').contains(wanted.replace('_', ' '))
                || Text.strip(Text.itemName(auction.item())).toLowerCase(Locale.ROOT).contains(wanted)).toList();
    }
}
