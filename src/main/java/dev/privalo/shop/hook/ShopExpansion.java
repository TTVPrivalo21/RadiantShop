package dev.privalo.shop.hook;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.money.Ledger;
import dev.privalo.shop.money.Money;
import dev.privalo.shop.shop.ShopItem;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

import java.util.List;
import java.util.Locale;

/**
 * %radiantshop_balance%, _balance_raw, _balance_short, _position, _top_name_&lt;n&gt;, _top_balance_&lt;n&gt;, _auctions,
 * _auctions_own, _orders, _orders_own, _mailbox, _buy_&lt;item&gt;, _sell_&lt;item&gt; and _trend_&lt;item&gt;.
 */
public final class ShopExpansion extends PlaceholderExpansion {

    private final RadiantShop plugin;

    public ShopExpansion(RadiantShop plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "radiantshop";
    }

    @Override
    public String getAuthor() {
        return "Privalo21";
    }

    @Override
    public String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String text) {
        String params = text.toLowerCase(Locale.ROOT);
        List<Ledger.Account> top = plugin.ledger().top();
        if (params.startsWith("top_name_") || params.startsWith("top_balance_")) {
            String number = params.substring(params.lastIndexOf('_') + 1);
            int position = number.matches("\\d{1,6}") ? Integer.parseInt(number) : 0;
            if (position < 1 || position > top.size()) {
                return "-";
            }
            Ledger.Account account = top.get(position - 1);
            return params.startsWith("top_name_") ? account.name() : Money.format(account.balance());
        }
        if (params.startsWith("buy_") || params.startsWith("sell_") || params.startsWith("trend_")) {
            ShopItem item = plugin.shop().find(params.substring(params.indexOf('_') + 1));
            return item == null ? null : params.startsWith("buy_") ? Money.format(plugin.shop().buyPrice(item)) : params.startsWith("sell_")
                    ? Money.format(plugin.shop().sellPrice(item)) : String.format(Locale.US, "%+d%%", Math.round((plugin.shop().trend(item) - 1) * 100));
        }
        switch (params) {
            case "auctions" -> {
                return String.valueOf(plugin.auctions().active().size());
            }
            case "orders" -> {
                return String.valueOf(plugin.orders().active().size());
            }
            default -> {
                return player == null ? "" : own(player, params, top);
            }
        }
    }

    private String own(OfflinePlayer player, String params, List<Ledger.Account> top) {
        long balance = plugin.bank().balance(player.getUniqueId());
        return switch (params) {
            case "balance" -> Money.format(balance);
            case "balance_raw" -> String.format(Locale.US, "%.2f", Money.toDouble(balance));
            case "balance_short" -> Money.compact(balance);
            case "auctions_own" -> String.valueOf(plugin.auctions().of(player.getUniqueId()).size());
            case "orders_own" -> String.valueOf(plugin.orders().of(player.getUniqueId()).size());
            case "mailbox" -> String.valueOf(plugin.mailbox().of(player.getUniqueId()).size());
            case "position" -> {
                for (int i = 0; i < top.size(); i++) {
                    if (top.get(i).id().equals(player.getUniqueId())) {
                        yield String.valueOf(i + 1);
                    }
                }
                yield "-";
            }
            default -> null;
        };
    }
}
