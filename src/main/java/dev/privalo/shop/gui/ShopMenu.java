package dev.privalo.shop.gui;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.core.Buttons;
import dev.privalo.shop.core.ConfirmMenu;
import dev.privalo.shop.core.Menu;
import dev.privalo.shop.core.Text;
import dev.privalo.shop.money.Money;
import dev.privalo.shop.shop.Category;
import dev.privalo.shop.shop.Shop;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;

/** /shop: categories, offers of the day, search and sell everything. */
public final class ShopMenu extends Menu {

    private final RadiantShop plugin;
    private final int page;

    public ShopMenu(RadiantShop plugin, Player viewer, int page) {
        super(plugin, viewer);
        this.plugin = plugin;
        this.page = page;
    }

    @Override
    protected String title() {
        return plugin.msg().gui("titles.shop");
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected void build() {
        List<Category> categories = plugin.shop().categories().stream().filter(category -> plugin.shop().visible(viewer, category)).toList();
        paged(categories, page, category -> items().decorate(Buttons.icon(category.icon(), Material.CHEST), "category", "category", category.name(),
                        "description", String.join("\n", category.description()), "count", String.valueOf(plugin.shop().shown(category).size()),
                        "rotation", category.rotationSlots() <= 0 ? "" : plugin.msg().gui("texts.rotates", "time", Text.time(Shop.left(category.rotationSeconds())))),
                category -> click -> ItemsMenu.category(plugin, viewer, category.id(), 0), next -> new ShopMenu(plugin, viewer, next).open());
        if (!plugin.shop().offers().isEmpty()) {
            button(4, "offers", click -> ItemsMenu.offers(plugin, viewer, 0), "count", String.valueOf(plugin.shop().offers().size()),
                    "time", Text.time(Shop.left(plugin.shop().offersEvery())));
        }
        button(46, "balance", null, "money", Money.format(plugin.bank().balance(viewer.getUniqueId())));
        button(47, "search", click -> plugin.input().ask(viewer, plugin.msg().raw("ask-search"), text -> ItemsMenu.search(plugin, viewer, text, 0), this::open));
        button(48, "auctions", click -> new AuctionsMenu(plugin, viewer).open(), "count", String.valueOf(plugin.auctions().active().size()));
        button(49, "close", click -> close());
        button(50, "orders", click -> new OrdersMenu(plugin, viewer, false, 0).open(), "count", String.valueOf(plugin.orders().active().size()));
        Shop.Sale sale = plugin.shop().quote(viewer);
        button(51, "sell-inventory", click -> confirmSellAll(plugin, viewer), "amount", String.valueOf(sale.items()), "money", Money.format(sale.money()));
    }

    /** Shows the total before selling everything the player carries. */
    public static void confirmSellAll(RadiantShop plugin, Player player) {
        Shop.Sale sale = plugin.shop().quote(player);
        if (sale.items() == 0) {
            plugin.msg().send(player, "nothing-to-sell");
            return;
        }
        new ConfirmMenu(plugin, player, plugin.msg().gui("titles.sell-inventory"), plugin.menus().items().button("sell-inventory", "amount", String.valueOf(sale.items()),
                "money", Money.format(sale.money())), () -> plugin.shop().sellAll(player), null).open();
    }
}
