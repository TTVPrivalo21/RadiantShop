package dev.privalo.shop.command;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** Tab-completion helpers. */
final class Completions {

    private Completions() {
        throw new AssertionError("Clase de utilidades: no se instancia");
    }

    static List<String> of(String[] args, Stream<String> options) {
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        return new ArrayList<>(options.filter(option -> option.toLowerCase(Locale.ROOT).startsWith(typed)).limit(200).toList());
    }

    static Stream<String> players() {
        return Bukkit.getOnlinePlayers().stream().map(Player::getName);
    }
}
