package dev.privalo.shop.order;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.api.ShopTradeEvent;
import dev.privalo.shop.core.Database;
import dev.privalo.shop.core.Durations;
import dev.privalo.shop.core.Inventories;
import dev.privalo.shop.core.ItemSpec;
import dev.privalo.shop.core.Text;
import dev.privalo.shop.data.Mailbox;
import dev.privalo.shop.data.Parcel;
import dev.privalo.shop.data.Store;
import dev.privalo.shop.money.Bank;
import dev.privalo.shop.money.Money;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Buy orders. The whole price is taken when the order is created and stays in it (escrow); each delivery pays the
 * seller out of that money, and what is left goes back to the buyer when it is cancelled or expires. Main thread only.
 */
public final class Orders {

    private final RadiantShop plugin;
    private final Store store;
    private final Map<Long, Order> active = new LinkedHashMap<>();
    private long nextId;

    public Orders(RadiantShop plugin, Store store) {
        this.plugin = plugin;
        this.store = store;
        nextId = store.nextId("orders");
        store.rows("SELECT * FROM orders WHERE state = 'ACTIVE' ORDER BY id", row -> {
            byte[] item = Store.item(row);
            if (item == null) {
                plugin.getLogger().severe("El pedido " + row.getLong("id") + " está dañado; se conserva en la base de datos sin publicarlo.");
                return;
            }
            Order order = new Order(row.getLong("id"), UUID.fromString(row.getString("buyer")), row.getString("buyer_name"), item, ItemSpec.of(row.getString("reference")),
                    row.getLong("price"), row.getInt("total"), row.getInt("filled"), row.getLong("created"), row.getLong("expires"));
            active.put(order.id(), order);
        });
        Bukkit.getScheduler().runTaskTimer(plugin, this::expire, 50, 100);
    }

    public Collection<Order> active() {
        return List.copyOf(active.values());
    }

    public Order get(long id) {
        return active.get(id);
    }

    public List<Order> of(UUID buyer) {
        return active.values().stream().filter(order -> order.buyer().equals(buyer)).toList();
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

    public static String label(Order order) {
        return Text.itemName(order.unit());
    }

    /** {@code reference} is an item reference (see {@link ItemSpec}). */
    public boolean create(Player player, String reference, int amount, long price) {
        if (!allowed(player)) {
            return false;
        }
        ItemSpec spec = ItemSpec.of(reference);
        ItemStack unit = spec.unit();
        int max = plugin.getConfig().getInt("orders.max-amount", 2304);
        long min = plugin.cents("orders.min-price");
        if (unit == null) {
            return refuse(player, "item-unavailable");
        }
        if (plugin.blocked(unit)) {
            return refuse(player, "item-blocked");
        }
        if (amount < 1 || amount > max) {
            return refuse(player, "order-amount", "max", String.valueOf(max));
        }
        if (price < Math.max(1, min) || price > plugin.cents("orders.max-price")) {
            return refuse(player, "price-range", "min", Money.format(Math.max(1, min)), "max", Money.format(plugin.cents("orders.max-price")));
        }
        int limit = plugin.getConfig().getInt("orders.max-per-player", 5);
        if (of(player.getUniqueId()).size() >= limit && !player.hasPermission("radiantshop.orders.unlimited")) {
            return refuse(player, "order-limit", "limit", String.valueOf(limit));
        }
        long total = Money.times(price, amount);
        long fee = total < 0 ? 0 : Money.percent(total, Math.max(0, plugin.getConfig().getDouble("orders.fee", 1)));
        if (total < 0 || !plugin.bank().has(player.getUniqueId(), total + fee)) {
            return refuse(player, "not-enough-money", "money", total < 0 ? "-" : Money.format(total + fee), "balance", Money.format(plugin.bank().balance(player.getUniqueId())));
        }
        long now = System.currentTimeMillis();
        Order order = new Order(nextId++, player.getUniqueId(), player.getName(), unit.serializeAsBytes(), spec, price, amount, 0, now,
                now + Math.max(60, Durations.parse(plugin.getConfig().getString("orders.duration", "7d"), 604800)) * 1000);
        String saved = spec.reference();
        boolean paid = plugin.bank().move("ORDER_ESCROW", "#" + order.id(), connection -> Database.update(connection,
                "INSERT INTO orders (id, buyer, buyer_name, item, hash, reference, price, total, created, expires, state) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE')",
                order.id(), order.buyer().toString(), order.buyerName(), order.bytes(), Store.hash(order.bytes()), saved, price, amount, order.created(), order.expires()),
                List.of(new Bank.Change(player.getUniqueId(), player.getName(), -(total + fee))));
        if (!paid) {
            return refuse(player, "money-error");
        }
        active.put(order.id(), order);
        plugin.msg().send(player, "order-created", "amount", String.valueOf(amount), "item", label(order), "money", Money.format(total), "fee", Money.format(fee));
        return true;
    }

    /** Hands over up to {@code wanted} units and gets paid for them. */
    public boolean fill(Player player, long id, int wanted) {
        if (!allowed(player)) {
            return false;
        }
        Order order = active.get(id);
        if (order == null || order.secondsLeft() <= 0) {
            return refuse(player, "order-gone");
        }
        if (order.buyer().equals(player.getUniqueId())) {
            return refuse(player, "order-own");
        }
        int amount = Math.min(Math.min(wanted, order.left()), Inventories.count(player, order::accepts));
        if (amount <= 0) {
            return refuse(player, "order-no-items", "item", label(order));
        }
        long gross = order.price() * amount;
        long tax = Money.percent(gross, Math.max(0, Math.min(100, plugin.getConfig().getDouble("orders.sale-tax", 5))));
        if (!new ShopTradeEvent(player, ShopTradeEvent.Kind.ORDER_FILL, order.unit(), amount, Money.toDouble(gross - tax)).callEvent()
                || !Inventories.take(player, order::accepts, amount)) {
            return false;
        }
        Parcel parcel = plugin.mailbox().create(order.buyer(), order.bytes(), amount, "order");
        int filled = order.filled() + amount;
        boolean complete = filled >= order.total();
        boolean paid = plugin.bank().move("ORDER_SALE", "#" + id + " " + amount + "x -> " + order.buyerName(), connection -> {
            Database.update(connection, "UPDATE orders SET filled = ?, state = ? WHERE id = ?", filled, complete ? "FILLED" : "ACTIVE", id);
            Mailbox.insert(connection, parcel, amount);
            Store.trade(connection, new Store.Trade(System.currentTimeMillis(), "ORDER", order.bytes(), amount, gross, order.buyer(), order.buyerName(), player.getUniqueId(), player.getName()));
        }, List.of(new Bank.Change(player.getUniqueId(), player.getName(), gross - tax)));
        if (!paid) {
            Inventories.give(player, order.unit().asQuantity(amount));
            return refuse(player, "money-error");
        }
        order.filled(filled);
        if (complete) {
            active.remove(id);
        }
        plugin.mailbox().add(parcel);
        plugin.savePlayer(player);
        plugin.msg().send(player, "order-delivered", "amount", String.valueOf(amount), "item", label(order), "money", Money.format(gross - tax), "tax", Money.format(tax));
        plugin.notify(order.buyer(), complete ? "order-complete" : "order-progress", "amount", String.valueOf(amount), "item", label(order), "filled", String.valueOf(filled),
                "total", String.valueOf(order.total()), "player", player.getName());
        return true;
    }

    /** Ends the order and gives the unspent money back. */
    public boolean cancel(Order order) {
        if (!plugin.trading() || !active.remove(order.id(), order)) {
            return false;
        }
        long refund = order.price() * order.left();
        boolean done = plugin.bank().move("ORDER_REFUND", "#" + order.id(), connection -> Database.update(connection, "UPDATE orders SET state = 'ENDED' WHERE id = ?", order.id()),
                List.of(new Bank.Change(order.buyer(), order.buyerName(), refund)));
        if (!done) {
            active.put(order.id(), order);
            return false;
        }
        plugin.notify(order.buyer(), "order-refunded", "item", label(order), "money", Money.format(refund), "filled", String.valueOf(order.filled()), "total", String.valueOf(order.total()));
        return true;
    }

    private void expire() {
        if (plugin.trading()) {
            active().stream().filter(order -> order.secondsLeft() <= 0).forEach(this::cancel);
        }
    }
}
