package dev.privalo.shop.gui;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.core.Buttons;
import dev.privalo.shop.core.ConfirmMenu;
import dev.privalo.shop.core.Menu;
import dev.privalo.shop.core.Text;
import dev.privalo.shop.money.Money;
import dev.privalo.shop.shop.Category;
import dev.privalo.shop.shop.Ranks;
import dev.privalo.shop.shop.Shop;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** /shop: categories where the owner put them, offers of the day, search and the ways to sell. */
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
    protected String id() {
        return "shop";
    }

    @Override
    protected int rows() {
        return rows(plugin);
    }

    @Override
    protected List<String> layout() {
        return layout(plugin);
    }

    static int rows(RadiantShop plugin) {
        return Math.max(3, Math.min(6, plugin.guiConfig().getInt("menus.shop.rows", 6)));
    }

    static List<String> layout(RadiantShop plugin) {
        return plugin.guiConfig().getStringList("menus.shop.layout");
    }

    /** Main menu categories that this player can open, in their places. */
    static Board board(RadiantShop plugin, List<Category> categories) {
        return new Board(categories.stream().filter(category -> category.slot() != Category.HIDDEN).map(Board::of).toList(), rows(plugin), layout(plugin));
    }

    @Override
    protected void build() {
        Board board = board(plugin, plugin.shop().inside("").stream().filter(category -> plugin.shop().visible(viewer, category)).toList());
        int current = Math.max(0, Math.min(page, board.pages.size() - 1));
        board.pages.get(current).forEach((slot, entry) -> set(slot, icon(plugin, entry.section()), click -> ItemsMenu.category(plugin, viewer, entry.section().id(), 0)));
        int base = (rows() - 1) * 9;
        String[] kv = {"page", String.valueOf(current + 1), "pages", String.valueOf(board.pages.size())};
        if (current > 0) {
            button(base, "previous", click -> new ShopMenu(plugin, viewer, current - 1).open(), kv);
        }
        if (current < board.pages.size() - 1) {
            button(base + 8, "next", click -> new ShopMenu(plugin, viewer, current + 1).open(), kv);
        }
        set(position(base + 1, "profile"), profile(plugin, viewer), null);
        button(base + 2, "search", click -> plugin.input().ask(viewer, plugin.msg().raw("ask-search"), text -> ItemsMenu.search(plugin, viewer, text, 0), this::open));
        button(base + 3, "auctions", click -> new AuctionsMenu(plugin, viewer).open(), "count", String.valueOf(plugin.auctions().active().size()));
        if (!plugin.shop().offers().isEmpty()) {
            button(base + 4, "offers", click -> ItemsMenu.offers(plugin, viewer, 0), "count", String.valueOf(plugin.shop().offers().size()),
                    "time", Text.time(Shop.left(plugin.shop().offersEvery())));
        }
        button(base + 5, "orders", click -> new OrdersMenu(plugin, viewer, false, 0).open(), "count", String.valueOf(plugin.orders().active().size()));
        button(base + 6, "sell-menu", click -> {
            if (click.isRightClick()) {
                confirmSellAll(plugin, viewer);
            } else {
                new SellMenu(plugin, viewer, this::open).open();
            }
        });
        button(base + 7, "close", click -> close());
    }

    /** Icon of a category, with how much it has. */
    static ItemStack icon(RadiantShop plugin, Category category) {
        return plugin.menus().items().decorate(Buttons.icon(category.icon(), Material.CHEST), "section", "category", category.name(),
                "description", String.join("\n", category.description()), "count", String.valueOf(plugin.shop().count(category)),
                "rotation", category.rotationSlots() <= 0 ? "" : plugin.msg().gui("texts.rotates", "time", Text.time(Shop.left(category.rotationSeconds()))));
    }

    /** Head of the player with the balance and what their ranks give them. */
    static ItemStack profile(RadiantShop plugin, Player viewer) {
        List<Ranks.Rank> ranks = plugin.shop().ranks().of(viewer);
        return plugin.menus().items().head("profile", viewer.getUniqueId(), "player", Text.escape(viewer.getName()), "money", Money.format(plugin.bank().balance(viewer.getUniqueId())),
                "rank", String.join("\n", ranks.stream().map(rank -> plugin.msg().gui("texts.rank", "rank", rank.name(), "discount", Text.number(rank.discount()),
                        "bonus", Text.number(rank.bonus()))).toList()));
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
