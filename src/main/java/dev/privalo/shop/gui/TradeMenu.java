package dev.privalo.shop.gui;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.core.Inventories;
import dev.privalo.shop.core.Menu;
import dev.privalo.shop.core.Text;
import dev.privalo.shop.money.Money;
import dev.privalo.shop.shop.ShopItem;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.function.IntConsumer;

/** Buy ×1 / ×16 / ×64 / any amount and sell ×1 / ×16 / ×64 / all of one item. */
public final class TradeMenu extends Menu {

    private static final int[] AMOUNTS = {1, 16, 64};
    private static final int[] BUY = {19, 20, 28};
    private static final int[] SELL = {24, 25, 33};

    private final RadiantShop plugin;
    private final ShopItem item;
    private final Runnable back;

    public TradeMenu(RadiantShop plugin, Player viewer, ShopItem item, Runnable back) {
        super(plugin, viewer);
        this.plugin = plugin;
        this.item = item;
        this.back = back;
    }

    @Override
    protected String title() {
        return plugin.msg().gui("titles.trade", "item", plugin.shop().name(item));
    }

    @Override
    protected int rows() {
        return 5;
    }

    @Override
    protected void build() {
        set(13, ItemsMenu.icon(plugin, viewer, item, "trade-item"), null);
        long buy = plugin.shop().buyPrice(item);
        long sell = plugin.shop().sellPrice(item);
        int owned = item.item() == null ? 0 : Inventories.count(viewer, item.item()::matches);
        for (int i = 0; i < AMOUNTS.length; i++) {
            if (buy > 0 && (i == 0 || !item.single())) {
                amount(BUY[i], "buy", AMOUNTS[i], buy, units -> plugin.shop().buy(viewer, item, units));
            }
            if (sell > 0) {
                amount(SELL[i], "sell", AMOUNTS[i], sell, units -> plugin.shop().sell(viewer, item, units));
            }
        }
        if (buy > 0 && !item.single()) {
            button(29, "buy-custom", click -> plugin.input().ask(viewer, plugin.msg().raw("ask-amount"), text -> {
                if (text.matches("\\d{1,4}") && Integer.parseInt(text) > 0) {
                    plugin.shop().buy(viewer, item, Integer.parseInt(text));
                } else {
                    plugin.msg().send(viewer, "invalid-number", "value", Text.escape(text));
                }
                open();
            }, this::open));
        }
        if (sell > 0) {
            button(34, "sell-everything", click -> {
                plugin.shop().sell(viewer, item, Integer.MAX_VALUE);
                render();
            }, "amount", String.valueOf(owned), "money", Money.format(sell * owned));
        }
        button(39, "balance", null, "money", Money.format(plugin.bank().balance(viewer.getUniqueId())));
        button(40, "back", click -> back.run());
    }

    private void amount(int slot, String key, int units, long price, IntConsumer action) {
        String[] kv = {"amount", String.valueOf(units), "money", Money.format(price * units), "unit", Money.format(price)};
        ItemStack icon = items().button(key, kv);
        set(slot, icon.asQuantity(Math.min(units, icon.getMaxStackSize())), click -> {
            action.accept(units);
            render();
        });
    }
}
