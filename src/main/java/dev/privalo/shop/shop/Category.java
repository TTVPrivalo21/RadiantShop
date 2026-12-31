package dev.privalo.shop.shop;

import java.util.List;

/**
 * shop/categories/&lt;id&gt;.yml.
 *
 * @param slot       place in the menu that shows it, {@link #AUTO} for the next free one or {@link #HIDDEN}
 * @param parent     id of the category that shows it, or empty for the main menu
 * @param rows       size of its menu (3-6), or 0 to fit what it has
 * @param background material behind the items, or null for the one of gui.yml
 * @param layout     one line of nine characters per row ('x' = item), or empty
 */
public record Category(String id, String name, String title, String icon, List<String> description, int order, String permission, boolean enabled,
                       int slot, String parent, int rows, String background, List<String> layout,
                       int rotationSlots, long rotationSeconds, List<ShopItem> items) {

    public static final int HIDDEN = -1;
    public static final int AUTO = -2;

    public Category {
        description = List.copyOf(description);
        layout = List.copyOf(layout);
        items = List.copyOf(items);
    }

    Category withoutParent() {
        return new Category(id, name, title, icon, description, order, permission, enabled, slot, "", rows, background, layout, rotationSlots, rotationSeconds, items);
    }
}
