package dev.privalo.shop.gui;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.core.Buttons;
import dev.privalo.shop.core.Menu;
import dev.privalo.shop.core.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

/** Categories of the shop, for admins. */
public final class CategoriesMenu extends Menu {

    private final RadiantShop plugin;
    private final int page;

    public CategoriesMenu(RadiantShop plugin, Player viewer, int page) {
        super(plugin, viewer);
        this.plugin = plugin;
        this.page = page;
    }

    @Override
    protected String title() {
        return plugin.msg().gui("titles.categories");
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected void build() {
        paged(List.copyOf(plugin.shop().categories()), page, category -> items().decorate(Buttons.icon(category.icon(), Material.CHEST), "admin-category",
                        "category", category.name(), "id", category.id(), "count", String.valueOf(category.items().size()),
                        "state", plugin.msg().gui(category.enabled() ? "texts.enabled" : "texts.disabled")),
                category -> click -> new CategoryMenu(plugin, viewer, category.id(), 0).open(), next -> new CategoriesMenu(plugin, viewer, next).open());
        button(48, "category-create", click -> plugin.input().ask(viewer, plugin.msg().raw("ask-category"), text -> {
            String id = text.toLowerCase(Locale.ROOT).replace(' ', '_');
            if (plugin.shop().create(id)) {
                new CategoryMenu(plugin, viewer, id, 0).open();
            } else {
                plugin.msg().send(viewer, "category-failed", "category", Text.escape(text));
            }
        }, this::open));
        button(46, "category-arrange", click -> new LayoutMenu(plugin, viewer, "", 0).open());
        button(50, "back", click -> new AdminMenu(plugin, viewer).open());
    }
}
