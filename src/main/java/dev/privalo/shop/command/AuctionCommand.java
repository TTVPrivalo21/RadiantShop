package dev.privalo.shop.command;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.core.Durations;
import dev.privalo.shop.core.Text;
import dev.privalo.shop.gui.AuctionsMenu;
import dev.privalo.shop.gui.HistoryMenu;
import dev.privalo.shop.gui.MailboxMenu;
import dev.privalo.shop.money.Money;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** /ah: menu, sell, bid (auction with bids), collect, mine, search and history. */
public final class AuctionCommand implements TabExecutor {

    private final RadiantShop plugin;

    public AuctionCommand(RadiantShop plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.msg().send(sender, "players-only");
            return true;
        }
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "" -> new AuctionsMenu(plugin, player).open();
            case "sell", "bid" -> sell(player, args, sub.equals("bid"));
            case "collect" -> new MailboxMenu(plugin, player, 0).open();
            case "mine" -> new AuctionsMenu(plugin, player, "", true).open();
            case "history" -> HistoryMenu.open(plugin, player);
            case "help" -> plugin.msg().sendPlain(player, "help");
            case "search" -> new AuctionsMenu(plugin, player, String.join(" ", Arrays.copyOfRange(args, 1, args.length)), false).open();
            default -> plugin.msg().send(player, "unknown-subcommand", "label", label);
        }
        return true;
    }

    private void sell(Player player, String[] args, boolean bidding) {
        if (args.length < 2) {
            plugin.msg().send(player, "usage", "usage", plugin.msg().raw("usage-ah"));
            return;
        }
        long price = Money.parse(args[1]);
        int amount = player.getInventory().getItemInMainHand().getAmount();
        long seconds = 0;
        String wrong = price <= 0 ? args[1] : null;
        for (int i = 2; i < args.length && wrong == null; i++) {
            if (args[i].matches("\\d{1,4}")) {
                amount = Integer.parseInt(args[i]);
            } else {
                seconds = Durations.parse(args[i], -1);
                wrong = seconds <= 0 ? args[i] : null;
            }
        }
        if (wrong != null) {
            plugin.msg().send(player, "invalid-number", "value", Text.escape(wrong));
        } else {
            plugin.auctions().create(player, price, amount, bidding, seconds);
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        boolean sell = args[0].equalsIgnoreCase("sell") || args[0].equalsIgnoreCase("bid");
        return Completions.of(args, switch (args.length) {
            case 1 -> Stream.of("sell", "bid", "collect", "mine", "search", "history", "help");
            case 2 -> sell ? Stream.of("100", "1k", "10k") : Stream.of();
            case 3 -> sell ? Stream.of("1", "16", "64") : Stream.of();
            case 4 -> sell ? Stream.of("6h", "24h", "48h", "7d") : Stream.of();
            default -> Stream.of();
        });
    }
}
