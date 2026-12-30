package dev.privalo.shop.core;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * SQLite file (WAL) used from a single thread, so operations run exactly in the order they were requested. Every
 * {@link #write} is one transaction: all of its statements are stored or none is.
 */
public final class Database {

    @FunctionalInterface
    public interface Task {
        void run(Connection connection) throws SQLException;
    }

    @FunctionalInterface
    public interface Query<T> {
        T run(Connection connection) throws SQLException;
    }

    private final Logger logger;
    private final Connection connection;
    private final ExecutorService executor;

    public Database(Logger logger, File file, String... schema) throws SQLException {
        this.logger = logger;
        try {
            Files.createDirectories(file.toPath().toAbsolutePath().getParent());
            Class.forName("org.sqlite.JDBC");
        } catch (IOException | ClassNotFoundException ex) {
            throw new SQLException(ex);
        }
        connection = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA journal_mode=WAL");
            statement.execute("PRAGMA synchronous=FULL");
            statement.execute("PRAGMA busy_timeout=5000");
            for (String sql : schema) {
                statement.execute(sql);
            }
        }
        executor = Executors.newSingleThreadExecutor(task -> new Thread(task, "RadiantShop-DB"));
    }

    /** Queues a transaction. The future completes with false (and the error is logged) when it was rolled back. */
    public CompletableFuture<Boolean> write(Task task) {
        return CompletableFuture.supplyAsync(() -> transaction(task), executor);
    }

    private boolean transaction(Task task) {
        try {
            connection.setAutoCommit(false);
            try {
                task.run(connection);
                connection.commit();
                return true;
            } catch (SQLException | RuntimeException ex) {
                connection.rollback();
                throw ex;
            } finally {
                connection.setAutoCommit(true);
            }
        } catch (SQLException | RuntimeException ex) {
            logger.log(Level.SEVERE, "Error guardando en la base de datos", ex);
            return false;
        }
    }

    public <T> CompletableFuture<T> read(Query<T> query) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return query.run(connection);
            } catch (SQLException ex) {
                throw new IllegalStateException(ex);
            }
        }, executor);
    }

    /** Runs one statement with parameters inside a task. */
    public static int update(Connection connection, String sql, Object... parameters) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < parameters.length; i++) {
                statement.setObject(i + 1, parameters[i]);
            }
            return statement.executeUpdate();
        }
    }

    /** Finishes every queued operation and closes the file. */
    public void close() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(30, TimeUnit.SECONDS)) {
                logger.severe("La base de datos no terminó de guardar en 30 s.");
            }
            connection.close();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (SQLException ex) {
            logger.log(Level.WARNING, "Error cerrando la base de datos", ex);
        }
    }
}
