package dev.privalo.shop.gui;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.shop.ShopItem;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** config.yml → shop.clicks: what each click does on an item of the shop. */
final class Clicks {

    private static final List<String> KEYS = List.of("left", "right", "shift-left", "shift-right", "drop");

    private Clicks() {
        throw new AssertionError("Clase de utilidades: no se instancia");
    }

    private static String action(RadiantShop plugin, String key) {
        return plugin.getConfig().getString("shop.clicks." + key, "NONE").toUpperCase(Locale.ROOT).replace('_', '-');
    }

    /** One line per click that does something with this item. */
    static String hints(RadiantShop plugin, Player player, ShopItem item) {
        boolean buys = plugin.shop().buyPrice(player, item) > 0;
        boolean sells = plugin.shop().sellPrice(player, item) > 0;
        List<String> lines = new ArrayList<>();
        for (String key : KEYS) {
            String action = action(plugin, key);
            if (action.startsWith("BUY") ? buys && !(item.single() && !action.equals("BUY")) : action.startsWith("SELL") && sells) {
                lines.add(plugin.msg().gui("texts.click-" + key) + " " + plugin.msg().gui("texts.do-" + action.toLowerCase(Locale.ROOT)));
            }
        }
        return String.join("\n", lines);
    }

    static void run(RadiantShop plugin, Player player, ShopItem item, ClickType click, Runnable back, Runnable refresh) {
        String key = switch (click) {
            case RIGHT -> "right";
            case SHIFT_LEFT -> "shift-left";
            case SHIFT_RIGHT -> "shift-right";
            case DROP -> "drop";
            default -> "left";
        };
        boolean buys = plugin.shop().buyPrice(player, item) > 0;
        boolean sells = plugin.shop().sellPrice(player, item) > 0;
        int stack = item.item() == null || item.item().unit() == null ? 1 : item.item().unit().getMaxStackSize();
        switch (action(plugin, key)) {
            case "BUY" -> new TradeMenu(plugin, player, item, buys || !sells, back).open();
            case "SELL" -> {
                if (sells) {
                    new TradeMenu(plugin, player, item, false, back).open();
                } else {
                    plugin.msg().send(player, "not-sellable");
                }
            }
            case "BUY-ONE" -> plugin.shop().buy(player, item, 1);
            case "BUY-STACK" -> plugin.shop().buy(player, item, stack);
            case "SELL-ONE" -> sell(plugin, player, item, sells, 1);
            case "SELL-STACK" -> sell(plugin, player, item, sells, stack);
            case "SELL-ALL" -> sell(plugin, player, item, sells, Integer.MAX_VALUE);
            default -> {
                return;
            }
        }
        refresh.run();
    }

    private static void sell(RadiantShop plugin, Player player, ShopItem item, boolean sells, int amount) {
        if (sells) {
            plugin.shop().sell(player, item, amount);
        } else {
            plugin.msg().send(player, "not-sellable");
        }
    }
}
