package dev.privalo.shop.money;

import dev.privalo.shop.RadiantShop;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.scheduler.BukkitRunnable;

import java.lang.reflect.Method;
import java.util.List;

/** /rshop admin import: copies every balance of the previous economy plugin into ours, a few players per tick. */
public final class Importer {

    private static final int PER_TICK = 25;

    private Importer() {
        throw new AssertionError("Clase de utilidades: no se instancia");
    }

    public static void run(RadiantShop plugin, CommandSender sender, boolean confirmed) {
        List<RegisteredServiceProvider<?>> others = VaultProvider.others(plugin);
        if (!plugin.internal() || others.isEmpty()) {
            plugin.msg().send(sender, plugin.internal() ? "import-none" : "import-mode");
            return;
        }
        Object economy = others.get(0).getProvider();
        String name = others.get(0).getPlugin().getName();
        OfflinePlayer[] players = Bukkit.getOfflinePlayers();
        if (!confirmed) {
            plugin.msg().send(sender, "import-confirm", "plugin", name, "count", String.valueOf(players.length));
            return;
        }
        Method balance;
        Method account;
        try {
            Class<?> type = Class.forName("net.milkbowl.vault.economy.Economy");
            balance = type.getMethod("getBalance", OfflinePlayer.class);
            account = type.getMethod("hasAccount", OfflinePlayer.class);
        } catch (ReflectiveOperationException ex) {
            plugin.msg().send(sender, "import-none");
            return;
        }
        new BukkitRunnable() {
            private int next;
            private int copied;

            @Override
            public void run() {
                for (int i = 0; i < PER_TICK && next < players.length; i++) {
                    OfflinePlayer player = players[next++];
                    try {
                        if (Boolean.TRUE.equals(account.invoke(economy, player))) {
                            long cents = Money.cents(((Number) balance.invoke(economy, player)).doubleValue());
                            if (cents >= 0 && plugin.ledger().set(player.getUniqueId(), player.getName(), cents, "IMPORT", name)) {
                                copied++;
                            }
                        }
                    } catch (ReflectiveOperationException | RuntimeException ex) {
                        plugin.getLogger().warning("No se pudo importar el saldo de " + player.getUniqueId() + ": " + ex.getMessage());
                    }
                }
                if (next >= players.length) {
                    cancel();
                    plugin.ledger().refreshTop();
                    plugin.msg().send(sender, "import-done", "count", String.valueOf(copied), "plugin", name);
                }
            }
        }.runTaskTimer(plugin, 1, 1);
    }
}
