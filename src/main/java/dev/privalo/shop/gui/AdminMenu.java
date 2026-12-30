package dev.privalo.shop.gui;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.core.Menu;
import dev.privalo.shop.money.Money;
import org.bukkit.entity.Player;

/** /rshop admin. */
public final class AdminMenu extends Menu {

    private final RadiantShop plugin;

    public AdminMenu(RadiantShop plugin, Player viewer) {
        super(plugin, viewer);
        this.plugin = plugin;
    }

    @Override
    protected String title() {
        return plugin.msg().gui("titles.admin");
    }

    @Override
    protected int rows() {
        return 5;
    }

    @Override
    protected void build() {
        button(4, "admin-info", null, "mode", plugin.msg().gui(plugin.internal() ? "texts.mode-internal" : "texts.mode-vault"),
                "accounts", String.valueOf(plugin.ledger().top().size()), "money", Money.format(plugin.ledger().total()),
                "state", plugin.msg().gui(plugin.trading() ? "texts.state-ok" : "texts.state-paused"));
        button(20, "admin-categories", click -> new CategoriesMenu(plugin, viewer, 0).open(), "count", String.valueOf(plugin.shop().categories().size()));
        button(21, "admin-audit", click -> {
            plugin.shop().audit();
            new AuditMenu(plugin, viewer, 0).open();
        }, "count", String.valueOf(plugin.shop().loops().size()));
        button(22, "admin-players", click -> plugin.input().ask(viewer, plugin.msg().raw("ask-player"), name -> PlayerMenu.open(plugin, viewer, name), this::open));
        button(23, "admin-auctions", click -> new AuctionsMenu(plugin, viewer).open(), "count", String.valueOf(plugin.auctions().active().size()));
        button(24, "admin-orders", click -> new OrdersMenu(plugin, viewer, false, 0).open(), "count", String.valueOf(plugin.orders().active().size()));
        button(39, "reload", click -> plugin.msg().send(viewer, "reloaded", "ms", String.valueOf(plugin.reload())));
        button(41, "close", click -> close());
    }
}
