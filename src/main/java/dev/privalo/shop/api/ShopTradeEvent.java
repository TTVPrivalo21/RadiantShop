package dev.privalo.shop.api;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;
import org.bukkit.inventory.ItemStack;

/** Before a player trades with the shop, buys an auction or delivers to an order. Cancelling it changes nothing. */
public final class ShopTradeEvent extends PlayerEvent implements Cancellable {

    public enum Kind {
        SHOP_BUY, SHOP_SELL, AUCTION_BUY, AUCTION_BID, ORDER_FILL
    }

    private static final HandlerList HANDLERS = new HandlerList();

    private final Kind kind;
    private final ItemStack item;
    private final int amount;
    private final double money;
    private boolean cancelled;

    public ShopTradeEvent(Player player, Kind kind, ItemStack item, int amount, double money) {
        super(player);
        this.kind = kind;
        this.item = item == null ? null : item.clone();
        this.amount = amount;
        this.money = money;
    }

    public Kind getKind() {
        return kind;
    }

    /** One unit; null for shop entries that only run commands. */
    public ItemStack getItem() {
        return item == null ? null : item.clone();
    }

    public int getAmount() {
        return amount;
    }

    /** Total paid or received by {@link #getPlayer()}. */
    public double getMoney() {
        return money;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        cancelled = cancel;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
