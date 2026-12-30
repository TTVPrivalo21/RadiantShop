package dev.privalo.shop.shop;

import dev.privalo.shop.core.ItemSpec;

import java.util.List;

/**
 * Something the server buys or sells. Prices are base cents per unit (0 = not for sale / not bought); the real ones, with
 * demand, offers and the loop guard, come from {@link Shop#buyPrice} and {@link Shop#sellPrice}.
 *
 * @param category empty for the entries of worth.yml, which are only bought by the server
 */
public record ShopItem(String category, String key, ItemSpec item, long buy, long sell, boolean dynamic, double volume,
                       String permission, String name, List<String> commands) {

    /** Identifies the item in the demand table and in the audit. Two entries of the same item share the demand. */
    public String id() {
        return item == null ? "command:" + category + "/" + key : item.plain() ? item.reference() : item.reference() + "#" + category + "/" + key;
    }

    /** Its commands do not use %amount%, so they would run once however many were paid: it is sold one at a time. */
    public boolean single() {
        return !commands.isEmpty() && commands.stream().noneMatch(command -> command.contains("%amount%"));
    }
}
