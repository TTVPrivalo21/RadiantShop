package dev.privalo.shop.data;

import org.bukkit.inventory.ItemStack;

import java.util.UUID;

/** Items waiting for a player: {@code amount} units of one exact item. */
public final class Parcel {

    private final long id;
    private final UUID owner;
    private final byte[] item;
    private final String reason;
    private final long created;
    private int amount;

    Parcel(long id, UUID owner, byte[] item, int amount, String reason, long created) {
        this.id = id;
        this.owner = owner;
        this.item = item;
        this.amount = amount;
        this.reason = reason;
        this.created = created;
    }

    public long id() {
        return id;
    }

    public UUID owner() {
        return owner;
    }

    byte[] bytes() {
        return item;
    }

    public ItemStack unit() {
        return ItemStack.deserializeBytes(item);
    }

    public int amount() {
        return amount;
    }

    void amount(int value) {
        amount = value;
    }

    /** "auction", "expired", "order", "cancelled" (texts.reason-... in the language file). */
    public String reason() {
        return reason;
    }

    public long created() {
        return created;
    }
}
