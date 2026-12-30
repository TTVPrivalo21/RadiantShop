package dev.privalo.shop.gui;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.core.Menu;
import dev.privalo.shop.core.Text;
import dev.privalo.shop.data.Store;
import dev.privalo.shop.money.Money;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;

/** Balance and audit log of a player, online or not. */
public final class PlayerMenu extends Menu {

    private final RadiantShop plugin;
    private final UUID player;
    private final String name;
    private final List<Store.LogLine> log;
    private final int page;

    private PlayerMenu(RadiantShop plugin, Player viewer, UUID player, String name, List<Store.LogLine> log, int page) {
        super(plugin, viewer);
        this.plugin = plugin;
        this.player = player;
        this.name = name;
        this.log = log;
        this.page = page;
    }

    public static void open(RadiantShop plugin, Player viewer, String name) {
        UUID id = plugin.findPlayer(name);
        if (id == null) {
            plugin.msg().send(viewer, "player-not-found", "player", Text.escape(name));
            return;
        }
        plugin.store().log(id, 280).thenAccept(log -> plugin.sync(() -> {
            if (viewer.isOnline()) {
                new PlayerMenu(plugin, viewer, id, name, log, 0).open();
            }
        }));
    }

    @Override
    protected String title() {
        return plugin.msg().gui("titles.player", "player", name);
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected void build() {
        paged(log, page, line -> items().button(line.delta() >= 0 ? "log-in" : "log-out", "type", line.type(), "delta", (line.delta() < 0 ? "-" : "+") + Money.format(Math.abs(line.delta())),
                        "balance", line.balance() < 0 ? "-" : Money.format(line.balance()), "note", Text.escape(line.note()),
                        "time", Text.time((System.currentTimeMillis() - line.time()) / 1000)), line -> null,
                next -> new PlayerMenu(plugin, viewer, player, name, log, next).open());
        set(4, items().head("player-info", player, "player", name, "money", Money.format(plugin.bank().balance(player)), "auctions",
                String.valueOf(plugin.auctions().of(player).size()), "orders", String.valueOf(plugin.orders().of(player).size()),
                "mailbox", String.valueOf(plugin.mailbox().of(player).size())), null);
        button(48, "player-money", click -> plugin.input().ask(viewer, plugin.msg().raw("ask-money"), text -> {
            String[] parts = text.trim().split("\\s+", 2);
            viewer.performCommand("radiantshop:eco " + (parts.length == 2 ? parts[0] + " " + name + " " + parts[1] : "set " + name + " " + text));
            open(plugin, viewer, name);
        }, this::open));
        button(50, "back", click -> new AdminMenu(plugin, viewer).open());
    }
}
