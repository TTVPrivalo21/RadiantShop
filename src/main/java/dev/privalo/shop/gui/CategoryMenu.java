package dev.privalo.shop.gui;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.core.Buttons;
import dev.privalo.shop.core.ConfirmMenu;
import dev.privalo.shop.core.CustomItems;
import dev.privalo.shop.core.ItemSpec;
import dev.privalo.shop.core.Menu;
import dev.privalo.shop.core.Text;
import dev.privalo.shop.money.Money;
import dev.privalo.shop.shop.Category;
import dev.privalo.shop.shop.ShopItem;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.Locale;
import java.util.function.Consumer;

/** Editor of one category. Every change is written to its file at once; click an item of your own inventory to add it. */
public final class CategoryMenu extends Menu {

    private final RadiantShop plugin;
    private final String id;
    private final int page;

    public CategoryMenu(RadiantShop plugin, Player viewer, String id, int page) {
        super(plugin, viewer);
        this.plugin = plugin;
        this.id = id;
        this.page = page;
    }

    @Override
    protected String title() {
        return plugin.msg().gui("titles.edit-category", "id", id);
    }

    @Override
    protected int rows() {
        return 6;
    }

    private void edit(Consumer<YamlConfiguration> change) {
        after(plugin.shop().edit(id, change));
    }

    private void after(boolean saved) {
        if (!saved) {
            plugin.msg().send(viewer, "category-failed", "category", id);
        }
        new CategoryMenu(plugin, viewer, id, page).open();
    }

    @Override
    protected void build() {
        Category category = plugin.shop().category(id);
        button(49, "back", click -> new CategoriesMenu(plugin, viewer, 0).open());
        if (category == null) {
            return;
        }
        paged(category.items(), page, item -> ItemsMenu.icon(plugin, viewer, item, "admin-item"), item -> click -> click(item, click),
                next -> new CategoryMenu(plugin, viewer, id, next).open());
        set(4, items().decorate(Buttons.icon(category.icon(), Material.CHEST), "category-icon", "category", category.name()), click -> {
            ItemStack held = viewer.getInventory().getItemInMainHand();
            if (!held.isEmpty()) {
                String reference = ItemSpec.reference(held);
                edit(yaml -> yaml.set("icon", reference));
            }
        });
        button(2, "category-arrange", click -> new LayoutMenu(plugin, viewer, id, 0).open());
        button(3, "category-rows", click -> edit(yaml -> yaml.set("rows", category.rows() == 0 ? 3 : category.rows() == 6 ? null : category.rows() + 1)),
                "rows", category.rows() == 0 ? plugin.msg().gui("texts.automatic") : String.valueOf(category.rows()));
        button(5, "category-parent", click -> plugin.input().ask(viewer, plugin.msg().raw("ask-parent"), text -> {
            String parent = text.toLowerCase(Locale.ROOT).trim();
            if (parent.equals("-") || !parent.equals(id) && plugin.shop().category(parent) != null) {
                edit(yaml -> {
                    yaml.set("parent", parent.equals("-") ? null : parent);
                    yaml.set("slot", null);
                });
            } else {
                plugin.msg().send(viewer, "unknown-category", "category", Text.escape(text));
                open();
            }
        }, this::open), "category", category.parent().isEmpty() ? "-" : category.parent());
        button(46, category.enabled() ? "category-enabled" : "category-disabled", click -> edit(yaml -> yaml.set("enabled", !category.enabled())));
        button(47, "category-name", click -> plugin.input().ask(viewer, plugin.msg().raw("ask-name"), text -> edit(yaml -> yaml.set("name", text)), this::open));
        button(48, "browse-oraxen", click -> browse("oraxen"));
        button(50, "browse-radiantitems", click -> browse("radiantitems"));
        button(51, "category-help", null);
        button(52, "category-delete", click -> new ConfirmMenu(plugin, viewer, plugin.msg().gui("titles.delete-category", "id", id), items().button("category-delete"), () -> {
            if (plugin.shop().delete(id)) {
                plugin.msg().send(viewer, "category-deleted", "category", id);
            }
            new CategoriesMenu(plugin, viewer, 0).open();
        }, this::open).open());
    }

    private void browse(String provider) {
        if (CustomItems.installed(provider)) {
            new BrowserMenu(plugin, viewer, provider, id, 0).open();
        } else {
            plugin.msg().send(viewer, "provider-missing", "provider", provider);
        }
    }

    private void click(ShopItem item, ClickType click) {
        switch (click) {
            case LEFT -> price(item, "buy", "ask-buy");
            case RIGHT -> price(item, "sell", "ask-sell");
            case SHIFT_LEFT -> edit(yaml -> yaml.getConfigurationSection("items").getConfigurationSection(item.key()).set("dynamic", !item.dynamic()));
            case SHIFT_RIGHT, DROP -> after(plugin.shop().remove(id, item.key()));
            default -> render();
        }
    }

    private void price(ShopItem item, String field, String prompt) {
        plugin.input().ask(viewer, plugin.msg().format(prompt, "item", plugin.shop().name(item)), text -> {
            long cents = Money.parse(text);
            if (cents < 0) {
                plugin.msg().send(viewer, "invalid-number", "value", Text.escape(text));
                open();
            } else {
                after(plugin.shop().price(id, item.key(), field, cents));
            }
        }, this::open);
    }

    @Override
    protected void clickOwn(ItemStack item, ClickType type) {
        add(plugin, viewer, id, ItemSpec.reference(item), Text.itemName(item));
    }

    /** Asks "buy sell" in the chat and adds the item. */
    static void add(RadiantShop plugin, Player viewer, String category, String reference, String name) {
        plugin.input().ask(viewer, plugin.msg().format("ask-prices", "item", name), text -> {
            String[] parts = text.trim().split("\\s+");
            long buy = Money.parse(parts[0]);
            long sell = parts.length > 1 ? Money.parse(parts[1]) : 0;
            if (buy < 0 || sell < 0 || buy + sell == 0) {
                plugin.msg().send(viewer, "invalid-number", "value", Text.escape(text));
            } else if (!plugin.shop().put(category, reference, buy, sell)) {
                plugin.msg().send(viewer, "category-failed", "category", category);
            } else {
                plugin.msg().send(viewer, "item-added", "item", name, "category", category);
            }
            new CategoryMenu(plugin, viewer, category, 0).open();
        }, () -> new CategoryMenu(plugin, viewer, category, 0).open());
    }
}
