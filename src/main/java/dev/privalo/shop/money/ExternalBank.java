package dev.privalo.shop.money;

import dev.privalo.shop.core.Database;
import dev.privalo.shop.core.VaultHook;
import dev.privalo.shop.data.Store;
import org.bukkit.Bukkit;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** The economy that was already in the server, through Vault. Payments that fail halfway are undone. Main thread only. */
public final class ExternalBank implements Bank {

    private final VaultHook vault;
    private final Store store;

    public ExternalBank(VaultHook vault, Store store) {
        this.vault = vault;
        this.store = store;
    }

    @Override
    public boolean available() {
        return vault.available();
    }

    @Override
    public long balance(UUID player) {
        return vault.available() ? Math.max(0, Money.cents(vault.balance(Bukkit.getOfflinePlayer(player)))) : 0;
    }

    private boolean apply(UUID player, long cents) {
        double amount = Money.toDouble(Math.abs(cents));
        return cents == 0 || (cents < 0 ? vault.withdraw(Bukkit.getOfflinePlayer(player), amount) : vault.deposit(Bukkit.getOfflinePlayer(player), amount));
    }

    /** The other economy refused to take its own money back: an admin has to know who is owed what. */
    private void undo(String type, String note, Change change) {
        if (!apply(change.player(), -change.cents())) {
            Bukkit.getLogger().severe("[RadiantShop] La economía externa no aceptó deshacer un movimiento (" + type + " " + note + "): corrige a mano "
                    + Money.format(Math.abs(change.cents())) + (change.cents() < 0 ? " a favor de " : " en contra de ") + change.name() + ".");
        }
    }

    @Override
    public boolean move(String type, String note, Database.Task also, List<Change> changes) {
        if (!vault.available()) {
            return false;
        }
        List<Change> ordered = changes.stream().sorted((a, b) -> Long.compare(a.cents(), b.cents())).toList();
        List<Change> done = new ArrayList<>();
        for (Change change : ordered) {
            if (!apply(change.player(), change.cents())) {
                done.forEach(previous -> undo(type, note, previous));
                return false;
            }
            done.add(change);
        }
        store.write(connection -> {
            for (Change change : ordered) {
                Store.log(connection, type, change.player(), change.name(), change.cents(), -1, note);
            }
            if (also != null) {
                also.run(connection);
            }
        });
        return true;
    }
}
