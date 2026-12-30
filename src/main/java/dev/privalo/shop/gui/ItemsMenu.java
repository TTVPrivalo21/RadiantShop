package dev.privalo.shop.gui;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.core.Menu;
import dev.privalo.shop.core.Text;
import dev.privalo.shop.money.Money;
import dev.privalo.shop.shop.Category;
import dev.privalo.shop.shop.ShopItem;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.function.Supplier;

/** Items of a category, of the offers or of a search. */
public final class ItemsMenu extends Menu {

    private final RadiantShop plugin;
    private final String title;
    private final Supplier<List<ShopItem>> source;
    private final int page;

    private ItemsMenu(RadiantShop plugin, Player viewer, String title, Supplier<List<ShopItem>> source, int page) {
        super(plugin, viewer);
        this.plugin = plugin;
        this.title = title;
        this.source = source;
        this.page = page;
    }

    public static void category(RadiantShop plugin, Player viewer, String id, int page) {
        Category category = plugin.shop().category(id);
        if (category == null || !plugin.shop().visible(viewer, category)) {
            plugin.msg().send(viewer, "unknown-category", "category", Text.escape(id));
            return;
        }
        new ItemsMenu(plugin, viewer, plugin.msg().gui("titles.category", "category", category.name()), () -> {
            Category current = plugin.shop().category(id);
            return current == null ? List.of() : plugin.shop().shown(current);
        }, page).open();
    }

    public static void offers(RadiantShop plugin, Player viewer, int page) {
        new ItemsMenu(plugin, viewer, plugin.msg().gui("titles.offers"), () -> List.copyOf(plugin.shop().offers().keySet()), page).open();
    }

    public static void search(RadiantShop plugin, Player viewer, String text, int page) {
        new ItemsMenu(plugin, viewer, plugin.msg().gui("titles.search", "text", Text.escape(text)), () -> plugin.shop().search(viewer, text), page).open();
    }

    @Override
    protected String title() {
        return title;
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected void build() {
        paged(source.get(), page, item -> icon(plugin, viewer, item, "shop-item"), item -> click -> new TradeMenu(plugin, viewer, item, this::open).open(),
                next -> new ItemsMenu(plugin, viewer, title, source, next).open());
        button(46, "balance", null, "money", Money.format(plugin.bank().balance(viewer.getUniqueId())));
        button(49, "back", click -> new ShopMenu(plugin, viewer, 0).open());
    }

    /** The item with its prices now, its offer and its trend. */
    static ItemStack icon(RadiantShop plugin, Player viewer, ShopItem item, String key) {
        ItemStack base = item.item() == null ? null : item.item().unit();
        boolean missing = base == null && item.item() != null;
        if (base == null) {
            base = new ItemStack(missing ? Material.BARRIER : Material.COMMAND_BLOCK);
        }
        if (missing || !item.name().isEmpty()) {
            var meta = base.getItemMeta();
            meta.displayName(Text.parse("<!italic>" + (missing ? "<red>" : "") + (item.name().isEmpty() ? Text.escape(item.key()) : item.name())));
            base.setItemMeta(meta);
        }
        long buy = plugin.shop().buyPrice(item);
        long sell = plugin.shop().sellPrice(item);
        Integer discount = plugin.shop().offers().get(item);
        long percent = Math.round((plugin.shop().trend(item) - 1) * 100);
        return plugin.menus().items().append(base, key, "buy", buy <= 0 ? "" : plugin.msg().gui("texts.buy", "money", Money.format(buy)),
                "sell", sell <= 0 ? "" : plugin.msg().gui("texts.sell", "money", Money.format(sell)),
                "offer", discount == null ? "" : plugin.msg().gui("texts.offer", "percent", String.valueOf(discount)),
                "trend", Math.abs(percent) < 2 ? "" : plugin.msg().gui(percent > 0 ? "texts.trend-up" : "texts.trend-down", "percent", String.valueOf(Math.abs(percent))),
                "owned", item.item() == null ? "" : plugin.msg().gui("texts.owned", "amount",
                        String.valueOf(dev.privalo.shop.core.Inventories.count(viewer, item.item()::matches))));
    }
}
