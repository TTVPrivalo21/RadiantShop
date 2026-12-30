package dev.privalo.shop.order;

import dev.privalo.shop.core.ItemSpec;
import org.bukkit.inventory.ItemStack;

import java.util.UUID;

/** A player wants {@code total} units and has already paid for all of them. */
public final class Order {

    private final long id;
    private final UUID buyer;
    private final String buyerName;
    private final byte[] item;
    private final ItemSpec spec;
    private final long price;
    private final int total;
    private final long created;
    private final long expires;
    private final ItemStack unit;
    private int filled;

    Order(long id, UUID buyer, String buyerName, byte[] item, ItemSpec spec, long price, int total, int filled, long created, long expires) {
        this.id = id;
        this.buyer = buyer;
        this.buyerName = buyerName;
        this.item = item;
        this.spec = spec;
        this.price = price;
        this.total = total;
        this.filled = filled;
        this.created = created;
        this.expires = expires;
        this.unit = ItemStack.deserializeBytes(item);
    }

    public long id() {
        return id;
    }

    public UUID buyer() {
        return buyer;
    }

    public String buyerName() {
        return buyerName;
    }

    byte[] bytes() {
        return item;
    }

    ItemSpec spec() {
        return spec;
    }

    public ItemStack unit() {
        return unit.clone();
    }

    /** Vanilla and plugin items are compared like in the shop; anything else must be exactly the same. */
    public boolean accepts(ItemStack stack) {
        return spec.matches(stack);
    }

    /** Per unit. */
    public long price() {
        return price;
    }

    public int total() {
        return total;
    }

    public int filled() {
        return filled;
    }

    void filled(int value) {
        filled = value;
    }

    public int left() {
        return total - filled;
    }

    public long created() {
        return created;
    }

    public long expires() {
        return expires;
    }

    public long secondsLeft() {
        return Math.max(0, (expires - System.currentTimeMillis()) / 1000);
    }
}
