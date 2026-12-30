package dev.privalo.shop.data;

import dev.privalo.shop.RadiantShop;
import dev.privalo.shop.core.Database;
import dev.privalo.shop.core.Inventories;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Items bought, returned or received by orders. They always enter here in the same transaction as the money, and only
 * then are they handed over, so a full inventory or a disconnection never loses them. Main thread only.
 */
public final class Mailbox {

    private final RadiantShop plugin;
    private final Store store;
    private final Map<UUID, List<Parcel>> parcels = new HashMap<>();
    private long nextId;

    public Mailbox(RadiantShop plugin, Store store) {
        this.plugin = plugin;
        this.store = store;
        nextId = store.nextId("mailbox");
        store.rows("SELECT * FROM mailbox ORDER BY id", row -> {
            byte[] item = Store.item(row);
            if (item == null) {
                plugin.getLogger().severe("El paquete " + row.getLong("id") + " del buzón está dañado; se conserva en la base de datos sin entregarlo.");
                return;
            }
            put(new Parcel(row.getLong("id"), UUID.fromString(row.getString("uuid")), item, row.getInt("amount"), row.getString("reason"), row.getLong("created")));
        });
    }

    private void put(Parcel parcel) {
        parcels.computeIfAbsent(parcel.owner(), key -> new ArrayList<>()).add(parcel);
    }

    /** A new parcel that is not in the mailbox yet: store it with {@link #insert} and add it with {@link #add}. */
    public Parcel create(UUID owner, byte[] unit, int amount, String reason) {
        return new Parcel(nextId++, owner, unit, amount, reason, System.currentTimeMillis());
    }

    public static void insert(Connection connection, Parcel parcel, int amount) throws SQLException {
        Database.update(connection, "INSERT INTO mailbox (id, uuid, item, hash, amount, reason, created) VALUES (?, ?, ?, ?, ?, ?, ?)", parcel.id(),
                parcel.owner().toString(), parcel.bytes(), Store.hash(parcel.bytes()), amount, parcel.reason(), parcel.created());
    }

    public void add(Parcel parcel) {
        put(parcel);
    }

    public List<Parcel> of(UUID player) {
        return List.copyOf(parcels.getOrDefault(player, List.of()));
    }

    /** Hands over what fits. Returns the units given; 0 when it was already collected or nothing fits. */
    public int claim(Player player, Parcel parcel) {
        List<Parcel> own = parcels.getOrDefault(player.getUniqueId(), List.of());
        if (!own.contains(parcel) || player.isDead() || !store.healthy()) {
            return 0;
        }
        ItemStack unit = parcel.unit();
        int given = Math.min(parcel.amount(), Inventories.space(player, unit));
        if (given <= 0) {
            return 0;
        }
        int left = parcel.amount() - given;
        parcel.amount(left);
        if (left == 0) {
            own.remove(parcel);
        }
        store.write(connection -> {
            if (left == 0) {
                Database.update(connection, "DELETE FROM mailbox WHERE id = ?", parcel.id());
            } else {
                Database.update(connection, "UPDATE mailbox SET amount = ? WHERE id = ?", left, parcel.id());
            }
        });
        Inventories.give(player, unit.asQuantity(given)).forEach(rest -> player.getWorld().dropItem(player.getLocation(), rest).setOwner(player.getUniqueId()));
        plugin.savePlayer(player);
        return given;
    }

    public int claimAll(Player player) {
        return of(player.getUniqueId()).stream().mapToInt(parcel -> claim(player, parcel)).sum();
    }

    /** Tries to hand a new parcel over at once and tells the player when something stays in the mailbox. */
    public void deliver(Player player, Parcel parcel) {
        claim(player, parcel);
        if (parcel.amount() > 0) {
            plugin.msg().send(player, "mailbox-new");
        }
    }
}
