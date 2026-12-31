package dev.privalo.shop.api;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.money.Money;
import dev.privalo.shop.shop.ShopItem;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.UUID;

/** Entry point for other plugins (main thread only). For the money itself, Vault works too. */
public final class RadiantShopApi {

    private static RadiantShopApi instance;
    private final RadiantShop plugin;

    private RadiantShopApi(RadiantShop plugin) {
        this.plugin = plugin;
    }

    public static void init(RadiantShop plugin) {
        instance = plugin == null ? null : new RadiantShopApi(plugin);
    }

    /** Null while RadiantShop is disabled. */
    public static RadiantShopApi get() {
        return instance;
    }

    public double balance(UUID player) {
        return Money.toDouble(plugin.bank().balance(player));
    }

    /** Adds money, or takes it when negative. {@code reason} is kept in the audit log. False when it cannot be done. */
    public boolean change(UUID player, String name, double amount, String reason) {
        long cents = Money.cents(Math.abs(amount));
        return cents >= 0 && plugin.bank().move("API", reason, player, name, amount < 0 ? -cents : cents);
    }

    /** What the server pays now for one unit of this item; 0 when it does not buy it. */
    public double sellPrice(ItemStack item) {
        ShopItem entry = plugin.shop().buyer(item);
        return entry == null ? 0 : Money.toDouble(plugin.shop().sellPrice(entry));
    }

    /** What this stack is worth now for this player: rank, wear and the content of shulker boxes included. */
    public double worth(Player player, ItemStack stack) {
        return Money.toDouble(plugin.shop().lines(player, stack).stream().mapToLong(line -> line.each() * line.units()).sum());
    }

    /** Sells everything sellable the player carries. */
    public void sellAll(Player player) {
        plugin.shop().sellAll(player);
    }
}
