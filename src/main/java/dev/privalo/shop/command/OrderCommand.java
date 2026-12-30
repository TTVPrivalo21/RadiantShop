package dev.privalo.shop.command;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.core.CustomItems;
import dev.privalo.shop.core.ItemSpec;
import dev.privalo.shop.core.Text;
import dev.privalo.shop.gui.MailboxMenu;
import dev.privalo.shop.gui.OrdersMenu;
import dev.privalo.shop.money.Money;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** /orders: menu, mine, collect and create &lt;amount&gt; &lt;price&gt; [item] (the held one by default). */
public final class OrderCommand implements TabExecutor {

    private final RadiantShop plugin;

    public OrderCommand(RadiantShop plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.msg().send(sender, "players-only");
            return true;
        }
        switch (args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT)) {
            case "" -> new OrdersMenu(plugin, player, false, 0).open();
            case "mine" -> new OrdersMenu(plugin, player, true, 0).open();
            case "collect" -> new MailboxMenu(plugin, player, 0).open();
            case "help" -> plugin.msg().sendPlain(player, "help");
            case "create" -> create(player, args);
            default -> plugin.msg().send(player, "unknown-subcommand", "label", label);
        }
        return true;
    }

    private void create(Player player, String[] args) {
        if (args.length < 3) {
            plugin.msg().send(player, "usage", "usage", plugin.msg().raw("usage-orders"));
            return;
        }
        long price = Money.parse(args[2]);
        if (!args[1].matches("\\d{1,6}") || price <= 0) {
            plugin.msg().send(player, "invalid-number", "value", Text.escape(price <= 0 ? args[2] : args[1]));
            return;
        }
        ItemStack held = player.getInventory().getItemInMainHand();
        if (args.length == 3 && held.isEmpty()) {
            plugin.msg().send(player, "usage", "usage", plugin.msg().raw("usage-orders"));
            return;
        }
        plugin.orders().create(player, args.length > 3 ? args[3] : ItemSpec.reference(held), Integer.parseInt(args[1]), price);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return Completions.of(args, Stream.of("create", "mine", "collect", "help"));
        }
        if (!args[0].equalsIgnoreCase("create")) {
            return List.of();
        }
        return Completions.of(args, switch (args.length) {
            case 2 -> Stream.of("16", "64", "256");
            case 3 -> Stream.of("10", "100", "1k");
            case 4 -> Stream.concat(CustomItems.ids("oraxen").stream().map(id -> "oraxen:" + id), Stream.concat(CustomItems.ids("radiantitems").stream().map(id -> "radiantitems:" + id),
                    Arrays.stream(Material.values()).filter(material -> !material.isLegacy() && material.isItem()).map(material -> material.name().toLowerCase(Locale.ROOT)).toList().stream()));
            default -> Stream.of();
        });
    }
}
