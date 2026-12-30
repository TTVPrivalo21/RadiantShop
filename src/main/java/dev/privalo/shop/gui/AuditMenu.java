package dev.privalo.shop.gui;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.core.Menu;
import dev.privalo.shop.money.Money;
import org.bukkit.entity.Player;

/** Items that could be made for less than what the server pays for them. */
public final class AuditMenu extends Menu {

    private final RadiantShop plugin;
    private final int page;

    public AuditMenu(RadiantShop plugin, Player viewer, int page) {
        super(plugin, viewer);
        this.plugin = plugin;
        this.page = page;
    }

    @Override
    protected String title() {
        return plugin.msg().gui("titles.audit");
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected void build() {
        paged(plugin.shop().loops(), page, loop -> items().append(loop.item().item().display(), "audit-item", "sell", Money.format(Math.round(loop.sell())),
                "cost", Money.format(Math.round(loop.cost())), "via", loop.via(), "category", loop.item().category().isEmpty() ? "worth.yml" : loop.item().category()),
                loop -> click -> {
                    if (!loop.item().category().isEmpty()) {
                        new CategoryMenu(plugin, viewer, loop.item().category(), 0).open();
                    }
                }, next -> new AuditMenu(plugin, viewer, next).open());
        button(4, "audit-help", null, "guard", plugin.msg().gui(plugin.getConfig().getBoolean("shop.loop-guard", true) ? "texts.enabled" : "texts.disabled"));
        button(49, "back", click -> new AdminMenu(plugin, viewer).open());
    }
}
