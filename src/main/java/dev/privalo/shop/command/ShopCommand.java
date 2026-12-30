package dev.privalo.shop.command;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.gui.ItemsMenu;
import dev.privalo.shop.gui.ShopMenu;
import dev.privalo.shop.money.Money;
import dev.privalo.shop.shop.ShopItem;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** /shop [category], /shop sell hand|all, /shop worth, /shop search text. */
public final class ShopCommand implements TabExecutor {

    private final RadiantShop plugin;

    public ShopCommand(RadiantShop plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.msg().send(sender, "players-only");
            return true;
        }
        if (plugin.getConfig().getStringList("disabled-worlds").contains(player.getWorld().getName())) {
            plugin.msg().send(player, "disabled-world");
            return true;
        }
        switch (args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT)) {
            case "" -> new ShopMenu(plugin, player, 0).open();
            case "sell" -> sell(player, args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "");
            case "worth" -> worth(player);
            case "search" -> {
                if (args.length > 1) {
                    ItemsMenu.search(plugin, player, String.join(" ", Arrays.copyOfRange(args, 1, args.length)), 0);
                } else {
                    plugin.msg().send(player, "usage", "usage", plugin.msg().raw("usage-shop"));
                }
            }
            case "help" -> plugin.msg().sendPlain(player, "help");
            default -> ItemsMenu.category(plugin, player, args[0].toLowerCase(Locale.ROOT), 0);
        }
        return true;
    }

    private void sell(Player player, String what) {
        if (what.equals("all")) {
            ShopMenu.confirmSellAll(plugin, player);
        } else if (what.equals("hand")) {
            ItemStack held = player.getInventory().getItemInMainHand();
            ShopItem item = plugin.shop().buyer(held);
            if (item == null || !plugin.shop().sell(player, item, held.getAmount())) {
                if (item == null) {
                    plugin.msg().send(player, "not-sellable");
                }
            }
        } else {
            plugin.msg().send(player, "usage", "usage", plugin.msg().raw("usage-shop"));
        }
    }

    private void worth(Player player) {
        ItemStack held = player.getInventory().getItemInMainHand();
        ShopItem item = plugin.shop().buyer(held);
        if (item == null || plugin.shop().sellPrice(item) <= 0) {
            plugin.msg().send(player, "not-sellable");
        } else {
            long price = plugin.shop().sellPrice(item);
            plugin.msg().send(player, "worth", "item", plugin.shop().name(item), "money", Money.format(price), "amount", String.valueOf(held.getAmount()),
                    "total", Money.format(price * held.getAmount()));
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1 && sender instanceof Player player) {
            return Completions.of(args, Stream.concat(Stream.of("sell", "worth", "search", "help"),
                    plugin.shop().categories().stream().filter(category -> plugin.shop().visible(player, category)).map(category -> category.id())));
        }
        return Completions.of(args, args.length == 2 && args[0].equalsIgnoreCase("sell") ? Stream.of("hand", "all") : Stream.of());
    }
}
