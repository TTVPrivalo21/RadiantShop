package dev.privalo.shop.gui;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.core.CustomItems;
import dev.privalo.shop.core.Menu;
import dev.privalo.shop.core.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Every item of Oraxen or RadiantItems, to add them to a category by id. */
public final class BrowserMenu extends Menu {

    private final RadiantShop plugin;
    private final String provider;
    private final String category;
    private final int page;

    public BrowserMenu(RadiantShop plugin, Player viewer, String provider, String category, int page) {
        super(plugin, viewer);
        this.plugin = plugin;
        this.provider = provider;
        this.category = category;
        this.page = page;
    }

    @Override
    protected String title() {
        return plugin.msg().gui("titles.browser", "provider", provider);
    }

    @Override
    protected int rows() {
        return 6;
    }

    private ItemStack item(String id) {
        ItemStack item = CustomItems.create(provider, id);
        return item == null ? new ItemStack(Material.BARRIER) : item;
    }

    @Override
    protected void build() {
        paged(CustomItems.ids(provider), page, id -> items().append(item(id), "browser-item", "id", provider + ":" + id),
                id -> click -> CategoryMenu.add(plugin, viewer, category, provider + ":" + id, Text.itemName(item(id))),
                next -> new BrowserMenu(plugin, viewer, provider, category, next).open());
        button(49, "back", click -> new CategoryMenu(plugin, viewer, category, 0).open());
    }
}
