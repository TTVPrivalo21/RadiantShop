package dev.privalo.shop.shop;

import java.util.List;

/** shop/categories/&lt;id&gt;.yml. */
public record Category(String id, String name, String icon, List<String> description, int order, String permission, boolean enabled,
                       int rotationSlots, long rotationSeconds, List<ShopItem> items) {

    public Category {
        description = List.copyOf(description);
        items = List.copyOf(items);
    }
}
