package dev.privalo.shop.gui;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.core.Menu;
import dev.privalo.shop.core.Text;
import dev.privalo.shop.money.Money;
import dev.privalo.shop.shop.Shop;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * /sellgui: click your items to put them on the counter, see the total and sell them together. They never leave the
 * inventory until they are sold, so closing the menu, disconnecting or a crash cannot lose them.
 */
public final class SellMenu extends Menu {

    private final RadiantShop plugin;
    private final Runnable back;
    /** Slot of the inventory → what was there when it was chosen. */
    private final Map<Integer, ItemStack> chosen = new TreeMap<>();

    public SellMenu(RadiantShop plugin, Player viewer, Runnable back) {
        super(plugin, viewer);
        this.plugin = plugin;
        this.back = back;
    }

    @Override
    protected String title() {
        return plugin.msg().gui("titles.sell-menu");
    }

    @Override
    protected String id() {
        return "sell";
    }

    @Override
    protected int rows() {
        return 5;
    }

    @Override
    protected List<String> layout() {
        String free = " ".repeat(9);
        return List.of(free, free, free, free, "---------");
    }

    /** Forgets what is no longer there. True when something was forgotten. */
    private boolean clean() {
        return chosen.entrySet().removeIf(entry -> !entry.getValue().equals(viewer.getInventory().getItem(entry.getKey()))
                || plugin.shop().lines(viewer, entry.getValue()).isEmpty());
    }

    @Override
    protected void build() {
        clean();
        int place = 0;
        for (Map.Entry<Integer, ItemStack> entry : chosen.entrySet()) {
            Shop.Sale sale = plugin.shop().quote(viewer, List.of(entry.getKey()));
            set(place++, items().append(entry.getValue(), "sell-entry", "amount", String.valueOf(sale.items()), "money", Money.format(sale.money())), click -> {
                chosen.remove(entry.getKey());
                render();
            });
        }
        Shop.Sale sale = plugin.shop().quote(viewer, chosen.keySet());
        set(position(36, "profile"), ShopMenu.profile(plugin, viewer), null);
        button(38, "sell-add-all", click -> {
            plugin.shop().bulk(viewer).forEach(this::choose);
            render();
        });
        button(40, "sell-confirm", click -> sell(), "amount", String.valueOf(sale.items()), "money", Money.format(sale.money()));
        button(42, "sell-clear", click -> {
            chosen.clear();
            render();
        });
        button(44, "back", click -> back.run());
    }

    private void choose(int slot) {
        ItemStack item = viewer.getInventory().getItem(slot);
        if (item != null && !item.isEmpty()) {
            chosen.put(slot, item.clone());
        }
    }

    private void sell() {
        // If the inventory changed, the new total is shown before selling anything.
        if (!clean() && !chosen.isEmpty()) {
            plugin.shop().sellSlots(viewer, List.copyOf(chosen.keySet()));
        }
        render();
    }

    @Override
    protected void clickOwn(int slot, ItemStack item, ClickType type) {
        if (slot < 0 || slot > 35) {
            return;
        }
        if (chosen.remove(slot) == null) {
            if (plugin.shop().lines(viewer, item).isEmpty()) {
                plugin.msg().send(viewer, "not-sellable-item", "item", Text.itemName(item));
                return;
            }
            choose(slot);
        }
        render();
    }
}
