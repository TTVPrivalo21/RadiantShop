package dev.privalo.shop.gui;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.core.Inventories;
import dev.privalo.shop.core.Menu;
import dev.privalo.shop.money.Money;
import dev.privalo.shop.order.Order;
import dev.privalo.shop.order.Orders;
import org.bukkit.entity.Player;

/** Delivering to one order: ×1, ×16, ×64 or everything you have. */
public final class OrderMenu extends Menu {

    private static final int[] AMOUNTS = {1, 16, 64};
    private static final int[] SLOTS = {20, 21, 23};

    private final RadiantShop plugin;
    private final long id;

    public OrderMenu(RadiantShop plugin, Player viewer, long id) {
        super(plugin, viewer);
        this.plugin = plugin;
        this.id = id;
    }

    @Override
    protected String title() {
        Order order = plugin.orders().get(id);
        return plugin.msg().gui("titles.order", "item", order == null ? "-" : Orders.label(order));
    }

    @Override
    protected int rows() {
        return 4;
    }

    @Override
    protected void build() {
        Order order = plugin.orders().get(id);
        button(31, "back", click -> new OrdersMenu(plugin, viewer, false, 0).open());
        if (order == null) {
            set(13, items().button("empty"), null);
            return;
        }
        set(13, OrdersMenu.icon(plugin, viewer, order), null);
        for (int i = 0; i < AMOUNTS.length; i++) {
            int amount = AMOUNTS[i];
            set(SLOTS[i], items().button("deliver", "amount", String.valueOf(amount), "money", Money.format(order.price() * amount)).asQuantity(amount), click -> deliver(amount));
        }
        int all = Math.min(order.left(), Inventories.count(viewer, order::accepts));
        button(24, "deliver-all", click -> deliver(Integer.MAX_VALUE), "amount", String.valueOf(all), "money", Money.format(order.price() * all));
    }

    private void deliver(int amount) {
        plugin.orders().fill(viewer, id, amount);
        render();
    }
}
