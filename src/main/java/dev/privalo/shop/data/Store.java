package dev.privalo.shop.data;

import dev.privalo.shop.core.Database;

import java.io.File;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * data/shop.db. Writes are queued in order and grouped in one transaction per flush. When the disk fails nothing is
 * thrown away: the queue is kept, {@link #healthy()} turns false (the market stops trading) and it is tried again.
 */
public final class Store {

    @FunctionalInterface
    public interface AccountReader {
        void accept(UUID id, String name, long balance);
    }

    /** One line of the audit log; {@code balance} is -1 when the money is in another economy. */
    public record LogLine(long time, String type, long delta, long balance, String note) {
    }

    public record Trade(long time, String kind, byte[] item, int amount, long price, UUID buyer, String buyerName, UUID seller, String sellerName) {
    }

    private static final String ITEM = "item BLOB NOT NULL, hash TEXT NOT NULL";

    private final Logger logger;
    private final Database database;
    private final Deque<Database.Task> queue = new ArrayDeque<>();
    private final String url;
    private volatile boolean healthy = true;
    private volatile boolean closed;

    public Store(Logger logger, File file) throws SQLException {
        this.logger = logger;
        url = "jdbc:sqlite:" + file.getAbsolutePath();
        database = new Database(logger, file,
                "CREATE TABLE IF NOT EXISTS accounts (uuid TEXT PRIMARY KEY, name TEXT NOT NULL, balance INTEGER NOT NULL)",
                "CREATE TABLE IF NOT EXISTS log (id INTEGER PRIMARY KEY, time INTEGER NOT NULL, type TEXT NOT NULL, uuid TEXT NOT NULL, name TEXT NOT NULL, delta INTEGER NOT NULL, balance INTEGER NOT NULL, note TEXT NOT NULL)",
                "CREATE INDEX IF NOT EXISTS log_player ON log (uuid, id)",
                "CREATE TABLE IF NOT EXISTS auctions (id INTEGER PRIMARY KEY, seller TEXT NOT NULL, seller_name TEXT NOT NULL, " + ITEM + ", bidding INTEGER NOT NULL, price INTEGER NOT NULL, bidder TEXT, bidder_name TEXT, bid INTEGER NOT NULL DEFAULT 0, created INTEGER NOT NULL, expires INTEGER NOT NULL, state TEXT NOT NULL)",
                "CREATE INDEX IF NOT EXISTS auctions_state ON auctions (state)",
                "CREATE TABLE IF NOT EXISTS orders (id INTEGER PRIMARY KEY, buyer TEXT NOT NULL, buyer_name TEXT NOT NULL, " + ITEM + ", reference TEXT NOT NULL, price INTEGER NOT NULL, total INTEGER NOT NULL, filled INTEGER NOT NULL DEFAULT 0, created INTEGER NOT NULL, expires INTEGER NOT NULL, state TEXT NOT NULL)",
                "CREATE INDEX IF NOT EXISTS orders_state ON orders (state)",
                "CREATE TABLE IF NOT EXISTS mailbox (id INTEGER PRIMARY KEY, uuid TEXT NOT NULL, " + ITEM + ", amount INTEGER NOT NULL, reason TEXT NOT NULL, created INTEGER NOT NULL)",
                "CREATE TABLE IF NOT EXISTS trades (id INTEGER PRIMARY KEY, time INTEGER NOT NULL, kind TEXT NOT NULL, " + ITEM + ", amount INTEGER NOT NULL, price INTEGER NOT NULL, buyer TEXT NOT NULL, buyer_name TEXT NOT NULL, seller TEXT NOT NULL, seller_name TEXT NOT NULL)",
                "CREATE INDEX IF NOT EXISTS trades_buyer ON trades (buyer, id)",
                "CREATE INDEX IF NOT EXISTS trades_seller ON trades (seller, id)",
                "CREATE TABLE IF NOT EXISTS demand (item TEXT PRIMARY KEY, pressure REAL NOT NULL, updated INTEGER NOT NULL)");
    }

    public boolean healthy() {
        return healthy;
    }

    public void write(Database.Task task) {
        if (closed) {
            late(task);
            return;
        }
        synchronized (queue) {
            queue.add(task);
        }
        flush();
    }

    /** Another plugin moved money through Vault while the server was stopping, after our file was closed. */
    private synchronized void late(Database.Task task) {
        try (Connection connection = DriverManager.getConnection(url)) {
            Exception error = attempt(connection, List.of(task));
            if (error != null) {
                throw new SQLException(error);
            }
        } catch (SQLException ex) {
            logger.log(Level.SEVERE, "Un movimiento durante el apagado no se pudo guardar", ex);
        }
    }

    /** Runs what is queued; also called every few seconds while the disk is failing. */
    public void flush() {
        database.read(connection -> {
            List<Database.Task> batch;
            synchronized (queue) {
                batch = new ArrayList<>(queue);
            }
            if (batch.isEmpty()) {
                healthy = true;
                return null;
            }
            if (attempt(connection, batch) == null) {
                done(batch.size());
                return null;
            }
            for (Database.Task task : batch) {
                Exception error = attempt(connection, List.of(task));
                if (error != null && !broken(error)) {
                    logger.log(Level.SEVERE, "No se puede escribir en data/shop.db; el mercado queda en pausa y se reintentará", error);
                    healthy = false;
                    return null;
                }
                if (error != null) {
                    logger.log(Level.SEVERE, "Operación descartada por la base de datos", error);
                }
                done(1);
            }
            return null;
        });
    }

    private void done(int count) {
        synchronized (queue) {
            for (int i = 0; i < count; i++) {
                queue.poll();
            }
        }
        healthy = true;
    }

    /** An error of the operation itself (not of the disk): trying again would never work. */
    private static boolean broken(Exception error) {
        return error instanceof RuntimeException || String.valueOf(error.getMessage()).contains("CONSTRAINT");
    }

    private static Exception attempt(Connection connection, List<Database.Task> tasks) throws SQLException {
        connection.setAutoCommit(false);
        try {
            for (Database.Task task : tasks) {
                task.run(connection);
            }
            connection.commit();
            return null;
        } catch (SQLException | RuntimeException ex) {
            connection.rollback();
            return ex;
        } finally {
            connection.setAutoCommit(true);
        }
    }

    public <T> CompletableFuture<T> read(Database.Query<T> query) {
        return database.read(query);
    }

    // ── statements ──

    public static void saveAccount(Connection connection, UUID id, String name, long balance) throws SQLException {
        Database.update(connection, "INSERT OR REPLACE INTO accounts (uuid, name, balance) VALUES (?, ?, ?)", id.toString(), name, balance);
    }

    public static void log(Connection connection, String type, UUID id, String name, long delta, long balance, String note) throws SQLException {
        Database.update(connection, "INSERT INTO log (time, type, uuid, name, delta, balance, note) VALUES (?, ?, ?, ?, ?, ?, ?)",
                System.currentTimeMillis(), type, id.toString(), name, delta, balance, note);
    }

    public static void trade(Connection connection, Trade trade) throws SQLException {
        Database.update(connection, "INSERT INTO trades (time, kind, item, hash, amount, price, buyer, buyer_name, seller, seller_name) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                trade.time(), trade.kind(), trade.item(), hash(trade.item()), trade.amount(), trade.price(), trade.buyer().toString(), trade.buyerName(),
                trade.seller().toString(), trade.sellerName());
    }

    public static String hash(byte[] item) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(item));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** The stored item, or null when its bytes are not the ones that were saved. */
    public static byte[] item(ResultSet row) throws SQLException {
        byte[] item = row.getBytes("item");
        return item != null && hash(item).equals(row.getString("hash")) ? item : null;
    }

    // ── queries used while starting (they wait for the answer) ──

    public void accounts(AccountReader reader) {
        rows("SELECT uuid, name, balance FROM accounts", row -> reader.accept(UUID.fromString(row.getString(1)), row.getString(2), row.getLong(3)));
    }

    @FunctionalInterface
    public interface RowReader {
        void accept(ResultSet row) throws SQLException;
    }

    public void rows(String sql, RowReader reader) {
        database.read(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(sql); ResultSet row = statement.executeQuery()) {
                while (row.next()) {
                    reader.accept(row);
                }
            }
            return null;
        }).join();
    }

    public long nextId(String table) {
        long[] max = new long[1];
        rows("SELECT MAX(id) FROM " + table, row -> max[0] = row.getLong(1));
        return max[0] + 1;
    }

    // ── queries for menus ──

    public CompletableFuture<List<LogLine>> log(UUID player, int limit) {
        return database.read(connection -> {
            List<LogLine> lines = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement("SELECT time, type, delta, balance, note FROM log WHERE uuid = ? ORDER BY id DESC LIMIT ?")) {
                statement.setString(1, player.toString());
                statement.setInt(2, limit);
                try (ResultSet row = statement.executeQuery()) {
                    while (row.next()) {
                        lines.add(new LogLine(row.getLong(1), row.getString(2), row.getLong(3), row.getLong(4), row.getString(5)));
                    }
                }
            }
            return lines;
        });
    }

    public CompletableFuture<List<Trade>> trades(UUID player, int limit) {
        return database.read(connection -> {
            List<Trade> trades = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement("SELECT * FROM trades WHERE buyer = ? OR seller = ? ORDER BY id DESC LIMIT ?")) {
                statement.setString(1, player.toString());
                statement.setString(2, player.toString());
                statement.setInt(3, limit);
                try (ResultSet row = statement.executeQuery()) {
                    while (row.next()) {
                        byte[] item = item(row);
                        if (item != null) {
                            trades.add(new Trade(row.getLong("time"), row.getString("kind"), item, row.getInt("amount"), row.getLong("price"),
                                    UUID.fromString(row.getString("buyer")), row.getString("buyer_name"), UUID.fromString(row.getString("seller")), row.getString("seller_name")));
                        }
                    }
                }
            }
            return trades;
        });
    }

    /** Deletes old log lines and finished auctions and orders. */
    public void purge(int days) {
        if (days <= 0) {
            return;
        }
        long limit = System.currentTimeMillis() - days * 86_400_000L;
        write(connection -> {
            Database.update(connection, "DELETE FROM log WHERE time < ?", limit);
            Database.update(connection, "DELETE FROM trades WHERE time < ?", limit);
            Database.update(connection, "DELETE FROM auctions WHERE state IN ('SOLD', 'ENDED') AND expires < ?", limit);
            Database.update(connection, "DELETE FROM orders WHERE state IN ('FILLED', 'ENDED') AND expires < ?", limit);
        });
    }

    public void close() {
        flush();
        database.close();
        closed = true;
        synchronized (queue) {
            if (!queue.isEmpty()) {
                logger.severe(queue.size() + " operación(es) no se pudieron guardar en data/shop.db.");
            }
        }
    }
}
