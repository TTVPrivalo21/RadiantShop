package dev.privalo.shop.auction;

import org.bukkit.inventory.ItemStack;

import java.util.UUID;

/** One listing. The item is an immutable copy of what the seller handed over. */
public final class Auction {

    private final long id;
    private final UUID seller;
    private final String sellerName;
    private final byte[] item;
    private final boolean bidding;
    private final long price;
    private final long created;
    private final ItemStack stack;
    private long expires;
    private UUID bidder;
    private String bidderName;
    private long bid;

    Auction(long id, UUID seller, String sellerName, byte[] item, boolean bidding, long price, long created, long expires) {
        this.id = id;
        this.seller = seller;
        this.sellerName = sellerName;
        this.item = item;
        this.bidding = bidding;
        this.price = price;
        this.created = created;
        this.expires = expires;
        this.stack = ItemStack.deserializeBytes(item);
    }

    void bid(UUID player, String name, long cents, long newExpires) {
        bidder = player;
        bidderName = name;
        bid = cents;
        expires = newExpires;
    }

    public long id() {
        return id;
    }

    public UUID seller() {
        return seller;
    }

    public String sellerName() {
        return sellerName;
    }

    byte[] bytes() {
        return item;
    }

    public ItemStack item() {
        return stack.clone();
    }

    public int amount() {
        return stack.getAmount();
    }

    public boolean bidding() {
        return bidding;
    }

    /** Fixed price, or the price the bids start at. */
    public long price() {
        return price;
    }

    /** What it costs now: the best bid, or the price when nobody has bid. */
    public long current() {
        return bidder == null ? price : bid;
    }

    public UUID bidder() {
        return bidder;
    }

    public String bidderName() {
        return bidderName;
    }

    public long bid() {
        return bid;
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
