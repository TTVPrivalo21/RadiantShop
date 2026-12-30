package dev.privalo.shop.money;

import dev.privalo.shop.core.Database;

import java.util.List;
import java.util.UUID;

/** Where the money of the players is: our own ledger or the economy the server already had. */
public interface Bank {

    /** Money added to (or, when negative, taken from) one player. */
    record Change(UUID player, String name, long cents) {
    }

    boolean available();

    long balance(UUID player);

    /**
     * All of the changes or none: false when somebody cannot pay. {@code also} is stored in the same transaction as the
     * movement and its log lines (auction sold, prize in the mailbox...).
     */
    boolean move(String type, String note, Database.Task also, List<Change> changes);

    default boolean move(String type, String note, UUID player, String name, long cents) {
        return move(type, note, null, List.of(new Change(player, name, cents)));
    }

    default boolean has(UUID player, long cents) {
        return balance(player) >= cents;
    }
}
