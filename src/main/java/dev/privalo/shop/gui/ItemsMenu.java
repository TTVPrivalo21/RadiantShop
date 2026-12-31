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

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** A category with its subcategories and items, the offers or the result of a search. */
public final class ItemsMenu extends Menu {

    private final RadiantShop plugin;
    private final String title;
    /** Id of the category, or null for the offers and the search. */
    private final String category;
    private final Supplier<List<ShopItem>> source;
    private final int page;

    private ItemsMenu(RadiantShop plugin, Player viewer, String title, String category, Supplier<List<ShopItem>> source, int page) {
        super(plugin, viewer);
        this.plugin = plugin;
        this.title = title;
        this.category = category;
        this.source = source;
        this.page = page;
    }

    public static void category(RadiantShop plugin, Player viewer, String id, int page) {
        Category category = plugin.shop().category(id);
        if (category == null || !plugin.shop().visible(viewer, category)) {
            plugin.msg().send(viewer, "unknown-category", "category", Text.escape(id));
            return;
        }
        new ItemsMenu(plugin, viewer, plugin.msg().gui("titles.category", "category", category.title().isEmpty() ? category.name() : category.title()), id, () -> {
            Category current = plugin.shop().category(id);
            return current == null ? List.of() : plugin.shop().shown(current);
        }, page).open();
    }

    public static void offers(RadiantShop plugin, Player viewer, int page) {
        new ItemsMenu(plugin, viewer, plugin.msg().gui("titles.offers"), null, () -> List.copyOf(plugin.shop().offers().keySet()), page).open();
    }

    public static void search(RadiantShop plugin, Player viewer, String text, int page) {
        new ItemsMenu(plugin, viewer, plugin.msg().gui("titles.search", "text", Text.escape(text)), null, () -> plugin.shop().search(viewer, text), page).open();
    }

    /** Subcategories first, then the items, in their places. */
    static Board board(RadiantShop plugin, Category category, Player viewer) {
        List<Board.Entry> entries = new ArrayList<>();
        plugin.shop().inside(category.id()).stream().filter(section -> section.slot() != Category.HIDDEN && (viewer == null || plugin.shop().visible(viewer, section)))
                .forEach(section -> entries.add(Board.of(section)));
        plugin.shop().shown(category).forEach(item -> entries.add(Board.of(item)));
        return new Board(entries, category.rows(), category.layout());
    }

    private Board board() {
        Category current = category == null ? null : plugin.shop().category(category);
        // Offers and searches mix items of several categories: their own places mean nothing there.
        return current != null ? board(plugin, current, viewer)
                : new Board(source.get().stream().map(item -> Board.of(item.automatic())).toList(), 0, List.of());
    }

    @Override
    protected String title() {
        return title;
    }

    @Override
    protected String id() {
        return "section";
    }

    @Override
    protected int rows() {
        return board().rows;
    }

    @Override
    protected List<String> layout() {
        Category current = category == null ? null : plugin.shop().category(category);
        return current == null ? List.of() : current.layout();
    }

    @Override
    protected String background() {
        Category current = category == null ? null : plugin.shop().category(category);
        return current == null ? null : current.background();
    }

    /** menus.section.slots are columns (0-8) of the last row, because every category has its own size. */
    @Override
    protected int position(int column, String key) {
        int wanted = plugin.guiConfig().getInt("menus.section.slots." + key, column);
        return wanted < 0 ? -1 : getInventory().getSize() - 9 + Math.min(8, wanted);
    }

    @Override
    protected void build() {
        Board board = board();
        int current = Math.max(0, Math.min(page, board.pages.size() - 1));
        board.pages.get(current).forEach((slot, entry) -> {
            if (entry.section() != null) {
                set(slot, ShopMenu.icon(plugin, entry.section()), click -> category(plugin, viewer, entry.section().id(), 0));
            } else {
                ShopItem item = original(entry.item());
                set(slot, icon(plugin, viewer, item, "section-item"), click -> Clicks.run(plugin, viewer, item, click, this::open, this::refresh));
            }
        });
        if (board.pages.get(0).isEmpty()) {
            set(13, items().button("empty"), null);
        }
        String[] kv = {"page", String.valueOf(current + 1), "pages", String.valueOf(board.pages.size())};
        if (current > 0) {
            button(0, "previous", click -> new ItemsMenu(plugin, viewer, title, category, source, current - 1).open(), kv);
        }
        if (current < board.pages.size() - 1) {
            button(8, "next", click -> new ItemsMenu(plugin, viewer, title, category, source, current + 1).open(), kv);
        }
        set(position(2, "profile"), ShopMenu.profile(plugin, viewer), null);
        button(4, "back", click -> back());
        button(6, "sell-menu", click -> {
            if (click.isRightClick()) {
                ShopMenu.confirmSellAll(plugin, viewer);
            } else {
                new SellMenu(plugin, viewer, this::open).open();
            }
        });
    }

    /** Trades need the entry of the shop, not the copy without a place. */
    private ShopItem original(ShopItem item) {
        return category != null ? item : source.get().stream().filter(other -> other.category().equals(item.category()) && other.key().equals(item.key())).findFirst().orElse(item);
    }

    /** Prices and what the player carries after a quick trade; nothing if the click opened another menu. */
    private void refresh() {
        if (viewer.getOpenInventory().getTopInventory().getHolder(false) == this) {
            render();
        }
    }

    private void back() {
        Category current = category == null ? null : plugin.shop().category(category);
        if (current != null && !current.parent().isEmpty()) {
            category(plugin, viewer, current.parent(), 0);
        } else {
            new ShopMenu(plugin, viewer, 0).open();
        }
    }

    /** The item with its prices now, its offer and its trend. */
    static ItemStack icon(RadiantShop plugin, Player viewer, ShopItem item, String key, String... extra) {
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
        long buy = plugin.shop().buyPrice(viewer, item);
        long sell = plugin.shop().sellPrice(viewer, item);
        Integer discount = plugin.shop().offers().get(item);
        long percent = Math.round((plugin.shop().trend(item) - 1) * 100);
        String[] kv = {"buy", buy <= 0 ? "" : plugin.msg().gui("texts.buy", "money", Money.format(buy)),
                "sell", sell <= 0 ? "" : plugin.msg().gui("texts.sell", "money", Money.format(sell)),
                "offer", discount == null ? "" : plugin.msg().gui("texts.offer", "percent", String.valueOf(discount)),
                "trend", Math.abs(percent) < 2 ? "" : plugin.msg().gui(percent > 0 ? "texts.trend-up" : "texts.trend-down", "percent", String.valueOf(Math.abs(percent))),
                "owned", item.item() == null ? "" : plugin.msg().gui("texts.owned", "amount",
                        String.valueOf(dev.privalo.shop.core.Inventories.count(viewer, item.item()::matches))),
                "clicks", Clicks.hints(plugin, viewer, item)};
        String[] all = java.util.Arrays.copyOf(kv, kv.length + extra.length);
        System.arraycopy(extra, 0, all, kv.length, extra.length);
        return plugin.menus().items().append(base, key, all);
    }
}
