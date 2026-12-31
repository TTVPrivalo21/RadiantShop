package dev.privalo.shop.command;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.core.Text;
import dev.privalo.shop.gui.AdminMenu;
import dev.privalo.shop.gui.PlayerMenu;
import dev.privalo.shop.gui.ShopMenu;
import dev.privalo.shop.money.Importer;
import dev.privalo.shop.money.Money;
import dev.privalo.shop.shop.LoopAudit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** /rshop [help] and /rshop admin gui|player|audit|catalog|import|resetprices|reload. */
public final class MainCommand implements TabExecutor {

    private final RadiantShop plugin;

    public MainCommand(RadiantShop plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        boolean admin = sender.hasPermission("radiantshop.admin");
        if (sub.equals("admin")) {
            if (admin) {
                admin(sender, args);
            } else {
                plugin.msg().send(sender, "no-permission");
            }
        } else if (sub.isEmpty() && sender instanceof Player player) {
            new ShopMenu(plugin, player, 0).open();
        } else {
            plugin.msg().sendPlain(sender, "help");
            if (admin) {
                plugin.msg().sendPlain(sender, "help-admin");
            }
        }
        return true;
    }

    private void admin(CommandSender sender, String[] args) {
        String sub = args.length < 2 ? "gui" : args[1].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "reload" -> plugin.msg().send(sender, "reloaded", "ms", String.valueOf(plugin.reload()));
            case "audit" -> audit(sender);
            case "resetprices" -> {
                plugin.shop().resetDemand();
                plugin.msg().send(sender, "prices-reset");
            }
            case "catalog" -> {
                if (args.length < 3 || !args[2].equalsIgnoreCase("confirm")) {
                    plugin.msg().send(sender, "catalog-confirm", "count", String.valueOf(plugin.shop().categories().size()));
                    return;
                }
                String kept = plugin.shop().replaceCatalog();
                if (kept == null) {
                    plugin.msg().send(sender, "catalog-failed");
                } else {
                    plugin.msg().send(sender, "catalog-done", "folder", kept, "count", String.valueOf(plugin.shop().categories().size()));
                }
            }
            case "import" -> Importer.run(plugin, sender, args.length > 2 && args[2].equalsIgnoreCase("confirm"));
            case "player" -> {
                if (args.length > 2 && sender instanceof Player player) {
                    PlayerMenu.open(plugin, player, args[2]);
                } else if (args.length > 2) {
                    log(sender, args[2]);
                } else {
                    plugin.msg().send(sender, "usage", "usage", plugin.msg().raw("usage-player"));
                }
            }
            case "gui" -> {
                if (sender instanceof Player player) {
                    new AdminMenu(plugin, player).open();
                } else {
                    plugin.msg().sendPlain(sender, "help-admin");
                }
            }
            default -> plugin.msg().sendPlain(sender, "help-admin");
        }
    }

    private void audit(CommandSender sender) {
        List<LoopAudit.Loop> loops = plugin.shop().audit();
        plugin.msg().send(sender, loops.isEmpty() ? "audit-clean" : "audit-found", "count", String.valueOf(loops.size()));
        loops.stream().limit(20).forEach(loop -> plugin.msg().sendPlain(sender, "audit-line", "item", plugin.shop().name(loop.item()), "sell", Money.format(Math.round(loop.sell())),
                "cost", Money.format(Math.round(loop.cost())), "via", loop.via()));
    }

    /** Last movements, for the console. */
    private void log(CommandSender sender, String name) {
        var id = plugin.findPlayer(name);
        if (id == null) {
            plugin.msg().send(sender, "player-not-found", "player", Text.escape(name));
            return;
        }
        plugin.store().log(id, 15).thenAccept(lines -> plugin.sync(() -> {
            plugin.msg().send(sender, "balance-other", "player", name, "money", Money.format(plugin.bank().balance(id)));
            lines.forEach(line -> plugin.msg().sendPlain(sender, "log-line", "type", line.type(), "delta", (line.delta() < 0 ? "-" : "+") + Money.format(Math.abs(line.delta())),
                    "note", Text.escape(line.note()), "time", Text.time((System.currentTimeMillis() - line.time()) / 1000)));
        }));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        boolean admin = sender.hasPermission("radiantshop.admin");
        if (args.length == 1) {
            return Completions.of(args, admin ? Stream.of("help", "admin") : Stream.of("help"));
        }
        if (!admin || !args[0].equalsIgnoreCase("admin")) {
            return List.of();
        }
        return Completions.of(args, args.length == 2 ? Stream.of("gui", "player", "audit", "catalog", "import", "resetprices", "reload")
                : args.length == 3 && args[1].equalsIgnoreCase("player") ? Completions.players() : Stream.of());
    }
}
