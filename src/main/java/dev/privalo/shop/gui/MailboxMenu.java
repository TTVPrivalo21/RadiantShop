package dev.privalo.shop.gui;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.core.Menu;
import dev.privalo.shop.core.Text;
import dev.privalo.shop.data.Parcel;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** /ah collect: bought, returned and ordered items that are waiting. */
public final class MailboxMenu extends Menu {

    private final RadiantShop plugin;
    private final int page;

    public MailboxMenu(RadiantShop plugin, Player viewer, int page) {
        super(plugin, viewer);
        this.plugin = plugin;
        this.page = page;
    }

    @Override
    protected String title() {
        return plugin.msg().gui("titles.mailbox");
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected void build() {
        List<Parcel> parcels = plugin.mailbox().of(viewer.getUniqueId());
        paged(parcels, page, this::icon, parcel -> click -> answer(plugin.mailbox().claim(viewer, parcel)), next -> new MailboxMenu(plugin, viewer, next).open());
        button(48, "back", click -> new AuctionsMenu(plugin, viewer).open());
        if (!parcels.isEmpty()) {
            button(50, "collect-all", click -> answer(plugin.mailbox().claimAll(viewer)), "count", String.valueOf(parcels.size()));
        }
    }

    private ItemStack icon(Parcel parcel) {
        ItemStack unit = parcel.unit();
        return items().append(unit.asQuantity(Math.min(parcel.amount(), unit.getMaxStackSize())), "parcel", "amount", String.valueOf(parcel.amount()),
                "reason", plugin.msg().gui("texts.reason-" + parcel.reason()), "time", Text.time((System.currentTimeMillis() - parcel.created()) / 1000));
    }

    private void answer(int given) {
        plugin.msg().send(viewer, given > 0 ? "collected" : "inventory-full", "count", String.valueOf(given));
        render();
    }
}
