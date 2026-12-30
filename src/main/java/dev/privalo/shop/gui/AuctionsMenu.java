package dev.privalo.shop.gui;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.auction.Auction;
import dev.privalo.shop.auction.Auctions;
import dev.privalo.shop.core.ConfirmMenu;
import dev.privalo.shop.core.CustomItems;
import dev.privalo.shop.core.Menu;
import dev.privalo.shop.core.Text;
import dev.privalo.shop.money.Money;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/** /ah: sorting, filters, search and the player's own listings. */
public final class AuctionsMenu extends Menu {

    private enum Sort {
        NEWEST(Comparator.comparingLong((Auction auction) -> -auction.id())),
        CHEAPEST(Comparator.comparingLong(Auction::current)),
        EXPENSIVE(Comparator.comparingLong((Auction auction) -> -auction.current())),
        ENDING(Comparator.comparingLong(Auction::expires));

        private final Comparator<Auction> order;

        Sort(Comparator<Auction> order) {
            this.order = order;
        }
    }

    private enum Filter {
        ALL, BIDS, BLOCKS, GEAR, FOOD, CUSTOM, OTHER;

        private boolean accepts(Auction auction) {
            ItemStack item = auction.item();
            boolean custom = this != ALL && this != BIDS && CustomItems.identify(item) != null;
            boolean gear = item.getType().getMaxDurability() > 0;
            return switch (this) {
                case ALL -> true;
                case BIDS -> auction.bidding();
                case CUSTOM -> custom;
                case BLOCKS -> !custom && item.getType().isBlock();
                case GEAR -> !custom && gear;
                case FOOD -> !custom && item.getType().isEdible();
                case OTHER -> !custom && !gear && !item.getType().isBlock() && !item.getType().isEdible();
            };
        }
    }

    private final RadiantShop plugin;
    private final String search;
    private final boolean own;
    private Sort sort = Sort.NEWEST;
    private Filter filter = Filter.ALL;
    private int page;

    public AuctionsMenu(RadiantShop plugin, Player viewer) {
        this(plugin, viewer, "", false);
    }

    public AuctionsMenu(RadiantShop plugin, Player viewer, String search, boolean own) {
        super(plugin, viewer);
        this.plugin = plugin;
        this.search = search;
        this.own = own;
    }

    @Override
    protected String title() {
        return own ? plugin.msg().gui("titles.my-auctions") : search.isEmpty() ? plugin.msg().gui("titles.auctions")
                : plugin.msg().gui("titles.search", "text", Text.escape(search));
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected void build() {
        Collection<Auction> source = own ? plugin.auctions().of(viewer.getUniqueId()) : search.isEmpty() ? plugin.auctions().active() : plugin.auctions().search(search);
        List<Auction> auctions = source.stream().filter(auction -> auction.secondsLeft() > 0 && filter.accepts(auction)).sorted(sort.order).toList();
        paged(auctions, page, this::icon, auction -> click -> click(auction, click), next -> {
            page = next;
            render();
        });
        button(46, "ah-sort", click -> {
            sort = Sort.values()[(sort.ordinal() + (click.isRightClick() ? Sort.values().length - 1 : 1)) % Sort.values().length];
            page = 0;
            render();
        }, "value", plugin.msg().gui("texts.sort-" + sort.name().toLowerCase(java.util.Locale.ROOT)));
        button(47, "ah-filter", click -> {
            filter = Filter.values()[(filter.ordinal() + (click.isRightClick() ? Filter.values().length - 1 : 1)) % Filter.values().length];
            page = 0;
            render();
        }, "value", plugin.msg().gui("texts.filter-" + filter.name().toLowerCase(java.util.Locale.ROOT)));
        button(48, "search", click -> plugin.input().ask(viewer, plugin.msg().raw("ask-search"), text -> new AuctionsMenu(plugin, viewer, text, false).open(), this::open));
        button(49, own || !search.isEmpty() ? "back" : "close", click -> {
            if (own || !search.isEmpty()) {
                new AuctionsMenu(plugin, viewer).open();
            } else {
                close();
            }
        });
        button(50, "ah-mine", click -> new AuctionsMenu(plugin, viewer, "", true).open(), "count", String.valueOf(plugin.auctions().of(viewer.getUniqueId()).size()));
        button(51, "mailbox", click -> new MailboxMenu(plugin, viewer, 0).open(), "count", String.valueOf(plugin.mailbox().of(viewer.getUniqueId()).size()));
        button(52, "ah-history", click -> HistoryMenu.open(plugin, viewer));
    }

    private ItemStack icon(Auction auction) {
        boolean mine = auction.seller().equals(viewer.getUniqueId());
        String price = auction.bidding() ? auction.bidder() == null ? plugin.msg().gui("texts.first-bid", "money", Money.format(auction.price()))
                : plugin.msg().gui("texts.best-bid", "money", Money.format(auction.bid()), "player", auction.bidderName()) : plugin.msg().gui("texts.price", "money", Money.format(auction.price()));
        return items().append(auction.item(), "auction", "price", price, "player", auction.sellerName(), "time", Text.time(auction.secondsLeft()), "id", String.valueOf(auction.id()),
                "action", plugin.msg().gui(mine ? "texts.click-cancel" : auction.bidding() ? "texts.click-bid" : "texts.click-buy"),
                "admin", !mine && viewer.hasPermission("radiantshop.admin") ? plugin.msg().gui("texts.click-admin") : "");
    }

    private void click(Auction auction, ClickType click) {
        boolean mine = auction.seller().equals(viewer.getUniqueId());
        if (mine || click == ClickType.SHIFT_RIGHT && viewer.hasPermission("radiantshop.admin")) {
            new ConfirmMenu(plugin, viewer, plugin.msg().gui("titles.cancel-auction"), auction.item(), () -> {
                boolean done = (!mine || auction.bidder() == null || plugin.getConfig().getBoolean("auctions.cancel-with-bids")) && plugin.auctions().cancel(auction, "cancelled");
                plugin.msg().send(viewer, done ? "auction-cancelled" : "auction-cancel-failed", "item", Auctions.label(auction));
            }, this::open).open();
        } else if (auction.bidding()) {
            long minimum = plugin.auctions().minimumBid(auction);
            plugin.input().ask(viewer, plugin.msg().format("ask-bid", "item", Auctions.label(auction), "money", Money.format(minimum)), text -> {
                long cents = Money.parse(text);
                if (cents < 0) {
                    plugin.msg().send(viewer, "invalid-number", "value", Text.escape(text));
                } else {
                    plugin.auctions().bid(viewer, auction.id(), cents);
                }
            }, this::open);
        } else {
            new ConfirmMenu(plugin, viewer, plugin.msg().gui("titles.buy-auction", "money", Money.format(auction.price())), icon(auction),
                    () -> plugin.auctions().buy(viewer, auction.id(), auction.price()), this::open).open();
        }
    }
}
