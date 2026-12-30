package dev.privalo.shop.gui;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.core.Menu;
import dev.privalo.shop.core.Text;
import dev.privalo.shop.data.Store;
import dev.privalo.shop.money.Money;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** /ah history: last auctions and orders bought or sold by the player. */
public final class HistoryMenu extends Menu {

    private final RadiantShop plugin;
    private final List<Store.Trade> trades;
    private final int page;

    private HistoryMenu(RadiantShop plugin, Player viewer, List<Store.Trade> trades, int page) {
        super(plugin, viewer);
        this.plugin = plugin;
        this.trades = trades;
        this.page = page;
    }

    public static void open(RadiantShop plugin, Player viewer) {
        plugin.store().trades(viewer.getUniqueId(), 140).thenAccept(trades -> plugin.sync(() -> {
            if (viewer.isOnline()) {
                new HistoryMenu(plugin, viewer, trades, 0).open();
            }
        }));
    }

    @Override
    protected String title() {
        return plugin.msg().gui("titles.history");
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected void build() {
        paged(trades, page, this::icon, trade -> null, next -> new HistoryMenu(plugin, viewer, trades, next).open());
        button(49, "back", click -> new AuctionsMenu(plugin, viewer).open());
    }

    private ItemStack icon(Store.Trade trade) {
        boolean bought = trade.buyer().equals(viewer.getUniqueId());
        ItemStack item = ItemStack.deserializeBytes(trade.item());
        return items().append(item.asQuantity(Math.min(trade.amount(), item.getMaxStackSize())), "trade", "kind", plugin.msg().gui(bought ? "texts.bought-from" : "texts.sold-to",
                        "player", bought ? trade.sellerName() : trade.buyerName()), "amount", String.valueOf(trade.amount()), "money", Money.format(trade.price()),
                "time", Text.time((System.currentTimeMillis() - trade.time()) / 1000));
    }
}
