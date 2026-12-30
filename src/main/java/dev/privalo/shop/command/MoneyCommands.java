package dev.privalo.shop.command;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.core.Text;
import dev.privalo.shop.money.Bank;
import dev.privalo.shop.money.Ledger;
import dev.privalo.shop.money.Money;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Stream;

/** /balance, /pay, /baltop and /eco. They work with our currency and with the one of another plugin. */
public final class MoneyCommands implements TabExecutor {

    private static final int LINES = 10;

    private final RadiantShop plugin;

    public MoneyCommands(RadiantShop plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (command.getName()) {
            case "pay" -> pay(sender, args);
            case "baltop" -> top(sender, args);
            case "eco" -> eco(sender, args);
            default -> balance(sender, args);
        }
        return true;
    }

    private UUID player(CommandSender sender, String name) {
        UUID id = plugin.findPlayer(name);
        if (id == null) {
            plugin.msg().send(sender, "player-not-found", "player", Text.escape(name));
        }
        return id;
    }

    private String name(UUID id, String typed) {
        Ledger.Account account = plugin.ledger().get(id);
        return account == null ? typed : account.name();
    }

    private void balance(CommandSender sender, String[] args) {
        if (args.length == 0) {
            if (sender instanceof Player player) {
                plugin.msg().send(player, "balance", "money", Money.format(plugin.bank().balance(player.getUniqueId())));
            } else {
                plugin.msg().send(sender, "usage", "usage", plugin.msg().raw("usage-balance"));
            }
        } else if (!sender.hasPermission("radiantshop.balance.others")) {
            plugin.msg().send(sender, "no-permission");
        } else {
            UUID id = player(sender, args[0]);
            if (id != null) {
                plugin.msg().send(sender, "balance-other", "player", name(id, args[0]), "money", Money.format(plugin.bank().balance(id)));
            }
        }
    }

    private void pay(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.msg().send(sender, "players-only");
            return;
        }
        if (args.length < 2) {
            plugin.msg().send(sender, "usage", "usage", plugin.msg().raw("usage-pay"));
            return;
        }
        UUID target = player(sender, args[0]);
        if (target == null) {
            return;
        }
        long cents = Money.parse(args[1]);
        long min = Math.max(1, plugin.cents("economy.pay-min"));
        if (cents < min) {
            plugin.msg().send(sender, cents < 0 ? "invalid-number" : "pay-min", "value", Text.escape(args[1]), "money", Money.format(min));
        } else if (target.equals(player.getUniqueId())) {
            plugin.msg().send(sender, "pay-self");
        } else if (!plugin.trading()) {
            plugin.msg().send(sender, "trading-paused");
        } else if (!plugin.bank().has(player.getUniqueId(), cents)) {
            plugin.msg().send(sender, "not-enough-money", "money", Money.format(cents), "balance", Money.format(plugin.bank().balance(player.getUniqueId())));
        } else {
            String name = name(target, args[0]);
            long tax = Money.percent(cents, Math.max(0, Math.min(100, plugin.getConfig().getDouble("economy.pay-tax"))));
            if (!plugin.bank().move("PAY", player.getName() + " -> " + name, null, List.of(new Bank.Change(player.getUniqueId(), player.getName(), -cents),
                    new Bank.Change(target, name, cents - tax)))) {
                plugin.msg().send(sender, "money-error");
                return;
            }
            plugin.msg().send(sender, "pay-sent", "player", name, "money", Money.format(cents - tax));
            plugin.notify(target, "pay-received", "player", player.getName(), "money", Money.format(cents - tax));
        }
    }

    private void top(CommandSender sender, String[] args) {
        int page = args.length > 0 && args[0].matches("\\d{1,5}") ? Math.max(1, Integer.parseInt(args[0])) : 1;
        List<Ledger.Account> top = plugin.top();
        int pages = Math.max(1, (top.size() + LINES - 1) / LINES);
        page = Math.min(page, pages);
        plugin.msg().send(sender, "top-header", "page", String.valueOf(page), "pages", String.valueOf(pages), "money", Money.format(plugin.ledger().total()));
        for (int i = (page - 1) * LINES; i < Math.min(top.size(), page * LINES); i++) {
            plugin.msg().sendPlain(sender, "top-line", "position", String.valueOf(i + 1), "player", top.get(i).name(), "money", Money.format(top.get(i).balance()));
        }
    }

    private void eco(CommandSender sender, String[] args) {
        String action = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        boolean reset = action.equals("reset");
        if (!sender.hasPermission("radiantshop.eco")) {
            plugin.msg().send(sender, "no-permission");
            return;
        }
        if (!List.of("give", "take", "set", "reset").contains(action) || args.length < (reset ? 2 : 3)) {
            plugin.msg().send(sender, "usage", "usage", plugin.msg().raw("usage-eco"));
            return;
        }
        UUID target = player(sender, args[1]);
        long cents = reset ? plugin.cents("economy.starting-balance") : Money.parse(args[2]);
        if (target == null) {
            return;
        }
        if (cents < 0) {
            plugin.msg().send(sender, "invalid-number", "value", Text.escape(args[2]));
            return;
        }
        String name = name(target, args[1]);
        String note = "/eco " + action + " · " + sender.getName();
        boolean done = switch (action) {
            case "give" -> plugin.bank().move("ADMIN", note, target, name, cents);
            case "take" -> plugin.bank().move("ADMIN", note, target, name, -cents);
            default -> plugin.internal() ? plugin.ledger().set(target, name, cents, "ADMIN", note)
                    : plugin.bank().move("ADMIN", note, target, name, cents - plugin.bank().balance(target));
        };
        plugin.msg().send(sender, done ? "eco-done" : "eco-failed", "player", name, "money", Money.format(plugin.bank().balance(target)));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return switch (command.getName()) {
            case "pay" -> Completions.of(args, args.length == 1 ? Completions.players() : args.length == 2 ? Stream.of("100", "1k", "10k") : Stream.of());
            case "eco" -> !sender.hasPermission("radiantshop.eco") ? List.of() : Completions.of(args, args.length == 1 ? Stream.of("give", "take", "set", "reset")
                    : args.length == 2 ? Completions.players() : args.length == 3 ? Stream.of("100", "1k", "10k") : Stream.of());
            case "balance" -> Completions.of(args, args.length == 1 && sender.hasPermission("radiantshop.balance.others") ? Completions.players() : Stream.of());
            default -> List.of();
        };
    }
}
