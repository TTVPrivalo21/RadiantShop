package dev.privalo.shop.gui;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.core.ConfirmMenu;
import dev.privalo.shop.core.CustomItems;
import dev.privalo.shop.core.Inventories;
import dev.privalo.shop.core.ItemSpec;
import dev.privalo.shop.core.Menu;
import dev.privalo.shop.core.Text;
import dev.privalo.shop.money.Money;
import dev.privalo.shop.order.Order;
import dev.privalo.shop.order.Orders;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.Comparator;
import java.util.List;

/** /orders: what other players want to buy. Clicking an item of your own inventory starts a new order for it. */
public final class OrdersMenu extends Menu {

    private final RadiantShop plugin;
    private final boolean own;
    private final int page;

    public OrdersMenu(RadiantShop plugin, Player viewer, boolean own, int page) {
        super(plugin, viewer);
        this.plugin = plugin;
        this.own = own;
        this.page = page;
    }

    @Override
    protected String title() {
        return plugin.msg().gui(own ? "titles.my-orders" : "titles.orders");
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected void build() {
        List<Order> orders = (own ? plugin.orders().of(viewer.getUniqueId()) : plugin.orders().active()).stream()
                .sorted(Comparator.comparingInt((Order order) -> Inventories.count(viewer, order::accepts) > 0 ? 0 : 1).thenComparingLong(order -> -order.id())).toList();
        paged(orders, page, order -> icon(plugin, viewer, order), order -> click -> click(order, click), next -> new OrdersMenu(plugin, viewer, own, next).open());
        button(47, "order-create", click -> plugin.input().ask(viewer, plugin.msg().raw("ask-order-item"), text -> {
            int colon = text.indexOf(':');
            String reference = colon > 0 && CustomItems.provider(text.substring(0, colon)) != null ? text : text.toUpperCase(java.util.Locale.ROOT).replace(' ', '_');
            create(plugin, viewer, reference);
        }, this::open));
        button(48, "order-mine", click -> new OrdersMenu(plugin, viewer, true, 0).open(), "count", String.valueOf(plugin.orders().of(viewer.getUniqueId()).size()));
        button(49, own ? "back" : "close", click -> {
            if (own) {
                new OrdersMenu(plugin, viewer, false, 0).open();
            } else {
                close();
            }
        });
        button(50, "mailbox", click -> new MailboxMenu(plugin, viewer, 0).open(), "count", String.valueOf(plugin.mailbox().of(viewer.getUniqueId()).size()));
        button(51, "auctions", click -> new AuctionsMenu(plugin, viewer).open(), "count", String.valueOf(plugin.auctions().active().size()));
    }

    static ItemStack icon(RadiantShop plugin, Player viewer, Order order) {
        boolean mine = order.buyer().equals(viewer.getUniqueId());
        return plugin.menus().items().append(order.unit(), "order", "player", order.buyerName(), "money", Money.format(order.price()), "total", String.valueOf(order.total()),
                "filled", String.valueOf(order.filled()), "left", String.valueOf(order.left()), "bar", plugin.menus().items().bar((double) order.filled() / order.total()),
                "owned", String.valueOf(Inventories.count(viewer, order::accepts)), "time", Text.time(order.secondsLeft()),
                "action", plugin.msg().gui(mine ? "texts.click-cancel" : "texts.click-deliver"),
                "admin", !mine && viewer.hasPermission("radiantshop.admin") ? plugin.msg().gui("texts.click-admin") : "");
    }

    private void click(Order order, ClickType click) {
        if (order.buyer().equals(viewer.getUniqueId()) || click == ClickType.SHIFT_RIGHT && viewer.hasPermission("radiantshop.admin")) {
            new ConfirmMenu(plugin, viewer, plugin.msg().gui("titles.cancel-order"), order.unit(), () -> {
                if (!plugin.orders().cancel(order)) {
                    plugin.msg().send(viewer, "order-gone");
                } else if (!order.buyer().equals(viewer.getUniqueId())) {
                    plugin.msg().send(viewer, "order-cancelled", "item", Orders.label(order), "player", order.buyerName());
                }
            }, this::open).open();
        } else {
            new OrderMenu(plugin, viewer, order.id()).open();
        }
    }

    @Override
    protected void clickOwn(ItemStack item, ClickType type) {
        create(plugin, viewer, ItemSpec.reference(item));
    }

    /** Asks for the amount and the price in the chat. */
    public static void create(RadiantShop plugin, Player viewer, String reference) {
        ItemStack unit = ItemSpec.of(reference).unit();
        if (unit == null) {
            plugin.msg().send(viewer, "item-unavailable");
            return;
        }
        plugin.input().ask(viewer, plugin.msg().format("ask-order", "item", Text.itemName(unit)), text -> {
            String[] parts = text.trim().split("\\s+");
            long price = parts.length == 2 ? Money.parse(parts[1]) : -1;
            if (price < 0 || !parts[0].matches("\\d{1,6}")) {
                plugin.msg().send(viewer, "order-format");
            } else {
                plugin.orders().create(viewer, reference, Integer.parseInt(parts[0]), price);
            }
        }, () -> new OrdersMenu(plugin, viewer, false, 0).open());
    }
}
