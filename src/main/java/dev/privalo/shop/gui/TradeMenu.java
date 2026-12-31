package dev.privalo.shop.gui;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.core.Inventories;
import dev.privalo.shop.core.Menu;
import dev.privalo.shop.core.Text;
import dev.privalo.shop.money.Money;
import dev.privalo.shop.shop.ShopItem;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Chooses how many units to buy or sell: − and +, whole stacks, as many as possible or a number typed in the chat. */
public final class TradeMenu extends Menu {

    private static final int[] STEPS = {-32, -16, -1, 1, 16, 32};
    private static final int[] STEP_SLOTS = {19, 20, 21, 23, 24, 25};
    private static final int[] STACKS = {1, 2, 4, 9, 18, 27, 36};
    private static final int MOST = 36 * 64;

    private final RadiantShop plugin;
    private final ShopItem item;
    private final Runnable back;
    private boolean buying;
    private int amount = 1;

    public TradeMenu(RadiantShop plugin, Player viewer, ShopItem item, boolean buying, Runnable back) {
        super(plugin, viewer);
        this.plugin = plugin;
        this.item = item;
        this.buying = buying;
        this.back = back;
    }

    @Override
    protected String title() {
        return buying ? plugin.msg().gui("titles.buy", "item", plugin.shop().name(item)) : plugin.msg().gui("titles.sell", "item", plugin.shop().name(item));
    }

    @Override
    protected String id() {
        return "trade";
    }

    @Override
    protected int rows() {
        return 6;
    }

    private long price() {
        return buying ? plugin.shop().buyPrice(viewer, item) : plugin.shop().sellPrice(viewer, item);
    }

    /** Units that fit and can be paid, or units carried. */
    private int possible() {
        if (!buying) {
            return item.item() == null ? 0 : Inventories.count(viewer, item.item()::matches);
        }
        ItemStack unit = item.item() == null ? null : item.item().unit();
        long payable = price() <= 0 ? 0 : plugin.bank().balance(viewer.getUniqueId()) / price();
        return (int) Math.min(item.single() ? 1 : unit == null ? MOST : Inventories.space(viewer, unit), Math.max(0, payable));
    }

    private void choose(long wanted) {
        amount = (int) Math.max(1, Math.min(item.single() && buying ? 1 : MOST, wanted));
        render();
    }

    @Override
    protected void build() {
        long price = price();
        long total = Math.max(0, Money.times(price, amount));
        ItemStack unit = item.item() == null ? null : item.item().unit();
        int max = unit == null ? 64 : Math.max(1, unit.getMaxStackSize());
        ItemStack icon = ItemsMenu.icon(plugin, viewer, item, "trade-entry", "amount", String.valueOf(amount), "total", Money.format(total));
        set(13, icon.asQuantity(Math.min(amount, max)), null);
        if (!(item.single() && buying)) {
            for (int i = 0; i < STEPS.length; i++) {
                int step = STEPS[i];
                if (step > 0 || amount > 1) {
                    ItemStack button = step > 0 ? items().button("amount-more", "amount", String.valueOf(step)) : items().button("amount-less", "amount", String.valueOf(-step));
                    set(STEP_SLOTS[i], button.asQuantity(Math.abs(step)), click -> choose(amount == 1 && step > 1 ? step : (long) amount + step));
                }
            }
            for (int i = 0; i < STACKS.length; i++) {
                int units = STACKS[i] * max;
                set(28 + i, items().button("amount-stacks", "stacks", String.valueOf(STACKS[i]), "amount", String.valueOf(units), "money", Money.format(Math.max(0, Money.times(price, units))))
                        .asQuantity(STACKS[i]), click -> choose(units));
            }
            button(22, "amount-custom", click -> plugin.input().ask(viewer, plugin.msg().raw("ask-amount"), text -> {
                if (text.matches("\\d{1,4}") && Integer.parseInt(text) > 0) {
                    amount = Math.min(MOST, Integer.parseInt(text));
                } else {
                    plugin.msg().send(viewer, "invalid-number", "value", Text.escape(text));
                }
                open();
            }, this::open));
            int possible = possible();
            button(51, "amount-max", click -> choose(possible()), "amount", String.valueOf(possible), "money", Money.format(Math.max(0, Money.times(price, possible))));
        }
        set(position(46, "profile"), ShopMenu.profile(plugin, viewer), null);
        button(47, "back", click -> back.run());
        String[] kv = {"amount", String.valueOf(amount), "money", Money.format(total), "unit", Money.format(price)};
        if (buying) {
            button(49, "confirm-buy", click -> trade(), kv);
        } else {
            button(49, "confirm-sell", click -> trade(), kv);
        }
        if (buying ? plugin.shop().sellPrice(viewer, item) > 0 : plugin.shop().buyPrice(viewer, item) > 0) {
            button(52, "switch-mode", click -> {
                buying = !buying;
                amount = 1;
                open();
            }, "mode", buying ? plugin.msg().gui("texts.mode-sell") : plugin.msg().gui("texts.mode-buy"));
        }
    }

    private void trade() {
        if (buying) {
            plugin.shop().buy(viewer, item, amount);
        } else {
            plugin.shop().sell(viewer, item, amount);
        }
        render();
    }
}
