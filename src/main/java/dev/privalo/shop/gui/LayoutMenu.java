package dev.privalo.shop.gui;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.core.Menu;
import dev.privalo.shop.shop.Category;
import dev.privalo.shop.shop.Shop;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Moves categories and items around the menu as players see it: click one, then click where it goes. */
public final class LayoutMenu extends Menu {

    private final RadiantShop plugin;
    /** Category being arranged, or empty for the main menu. */
    private final String target;
    private final int page;
    private int picked = -1;

    public LayoutMenu(RadiantShop plugin, Player viewer, String target, int page) {
        super(plugin, viewer);
        this.plugin = plugin;
        this.target = target;
        this.page = page;
    }

    private Board board() {
        Category category = plugin.shop().category(target);
        return category == null ? ShopMenu.board(plugin, plugin.shop().inside("").stream().filter(Category::enabled).toList()) : ItemsMenu.board(plugin, category, null);
    }

    @Override
    protected String title() {
        return plugin.msg().gui("titles.arrange");
    }

    @Override
    protected int rows() {
        return board().rows;
    }

    @Override
    protected List<String> layout() {
        Category category = plugin.shop().category(target);
        return category == null ? ShopMenu.layout(plugin) : category.layout();
    }

    @Override
    protected void build() {
        Board board = board();
        int current = Math.max(0, Math.min(page, board.pages.size() - 1));
        Map<Integer, Board.Entry> entries = board.pages.get(current);
        int base = getInventory().getSize() - 9;
        for (int slot = 0; slot < base; slot++) {
            int place = slot;
            Board.Entry entry = entries.get(slot);
            ItemStack icon = entry == null ? null : entry.section() != null ? ShopMenu.icon(plugin, entry.section()) : ItemsMenu.icon(plugin, viewer, entry.item(), "arrange-item");
            set(slot, icon != null && slot == picked ? items().glow(icon) : icon, click -> click(entries, current, place, click));
        }
        String[] kv = {"page", String.valueOf(current + 1), "pages", String.valueOf(board.pages.size())};
        if (current > 0) {
            set(base, items().button("previous", kv), click -> new LayoutMenu(plugin, viewer, target, current - 1).open());
        }
        if (current < board.pages.size() - 1) {
            set(base + 8, items().button("next", kv), click -> new LayoutMenu(plugin, viewer, target, current + 1).open());
        }
        set(base + 3, items().button("arrange-help"), null);
        set(base + 5, items().button("back"), click -> {
            if (target.isEmpty()) {
                new CategoriesMenu(plugin, viewer, 0).open();
            } else {
                new CategoryMenu(plugin, viewer, target, 0).open();
            }
        });
    }

    private void click(Map<Integer, Board.Entry> entries, int current, int slot, ClickType click) {
        Board.Entry entry = entries.get(slot);
        if (click.isRightClick()) {
            picked = -1;
            if (entry != null) {
                save(Map.of(slot, entry), null);
                return;
            }
        } else if (picked < 0) {
            picked = entry == null ? -1 : slot;
        } else if (picked == slot) {
            picked = -1;
        } else {
            // Everything on this page keeps the place it has now, so moving one does not shuffle the rest.
            Map<Integer, Board.Entry> moved = new HashMap<>(entries);
            Board.Entry other = moved.remove(slot);
            moved.put(slot, moved.remove(picked));
            if (other != null) {
                moved.put(picked, other);
            }
            save(moved, current);
            return;
        }
        render();
    }

    /** A null page gives the automatic place back. */
    private void save(Map<Integer, Board.Entry> places, Integer current) {
        Map<String, Shop.Place> sections = new HashMap<>();
        Map<String, Shop.Place> products = new HashMap<>();
        places.forEach((slot, entry) -> (entry.section() != null ? sections : products).put(entry.key(), current == null ? null : new Shop.Place(current, slot)));
        if (!plugin.shop().arrange(target, sections, products)) {
            plugin.msg().send(viewer, "category-failed", "category", target.isEmpty() ? "shop" : target);
        }
        new LayoutMenu(plugin, viewer, target, page).open();
    }
}
