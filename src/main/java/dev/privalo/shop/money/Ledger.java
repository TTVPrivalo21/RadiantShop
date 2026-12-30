package dev.privalo.shop.money;

import dev.privalo.shop.core.Database;
import dev.privalo.shop.data.Store;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The currency of RadiantShop. Every account is in memory (other plugins ask for balances from any thread) and each
 * movement locks its accounts in UUID order, so two opposite payments can neither deadlock nor lose an update. The new
 * balances and the audit lines are queued while the locks are held: the file sees movements in the order they happened.
 */
public final class Ledger implements Bank {

    public static final class Account {
        private final UUID id;
        private final ReentrantLock lock = new ReentrantLock();
        private volatile String name;
        private volatile long balance;

        private Account(UUID id, String name, long balance) {
            this.id = id;
            this.name = name;
            this.balance = balance;
        }

        public UUID id() {
            return id;
        }

        public String name() {
            return name;
        }

        public long balance() {
            return balance;
        }
    }

    private final Store store;
    private final Map<UUID, Account> accounts = new ConcurrentHashMap<>();
    private final Map<String, UUID> names = new ConcurrentHashMap<>();
    private volatile long starting;
    private volatile List<Account> top = List.of();
    private volatile long sorted;

    public Ledger(Store store) {
        this.store = store;
        store.accounts((id, name, balance) -> {
            accounts.put(id, new Account(id, name, balance));
            names.put(name.toLowerCase(Locale.ROOT), id);
        });
    }

    public void starting(long cents) {
        starting = Math.max(0, cents);
    }

    /** The account of a player that is known to exist, created with the starting balance when it is new. */
    public Account open(UUID id, String name) {
        boolean[] created = new boolean[1];
        Account account = accounts.computeIfAbsent(id, key -> {
            created[0] = true;
            return new Account(id, name == null ? id.toString().substring(0, 8) : name, starting);
        });
        if (created[0] || name != null && !name.equals(account.name)) {
            if (name != null) {
                account.name = name;
            }
            names.put(account.name.toLowerCase(Locale.ROOT), id);
            account.lock.lock();
            try {
                long balance = account.balance;
                String saved = account.name;
                store.write(connection -> {
                    Store.saveAccount(connection, id, saved, balance);
                    if (created[0] && balance > 0) {
                        Store.log(connection, "START", id, saved, balance, balance, "");
                    }
                });
            } finally {
                account.lock.unlock();
            }
        }
        return account;
    }

    public Account get(UUID id) {
        return accounts.get(id);
    }

    public UUID find(String name) {
        return names.get(name.toLowerCase(Locale.ROOT));
    }

    @Override
    public boolean available() {
        return true;
    }

    @Override
    public long balance(UUID player) {
        Account account = accounts.get(player);
        return account == null ? 0 : account.balance;
    }

    @Override
    public boolean move(String type, String note, Database.Task also, List<Change> changes) {
        Map<UUID, Long> deltas = new TreeMap<>();
        for (Change change : changes) {
            // The names of old auctions and orders may be outdated: only a join renames an account.
            if (!accounts.containsKey(change.player())) {
                open(change.player(), change.name());
            }
            deltas.merge(change.player(), change.cents(), Long::sum);
        }
        List<Account> locked = new ArrayList<>();
        try {
            for (UUID id : deltas.keySet()) {
                Account account = accounts.get(id);
                account.lock.lock();
                locked.add(account);
            }
            for (Account account : locked) {
                long result = account.balance + deltas.get(account.id);
                if (result < 0 || result > Money.MAX) {
                    return false;
                }
            }
            record Line(UUID id, String name, long delta, long balance) {
            }
            List<Line> lines = new ArrayList<>();
            for (Account account : locked) {
                long delta = deltas.get(account.id);
                account.balance += delta;
                lines.add(new Line(account.id, account.name, delta, account.balance));
            }
            store.write(connection -> {
                for (Line line : lines) {
                    Store.saveAccount(connection, line.id(), line.name(), line.balance());
                    Store.log(connection, type, line.id(), line.name(), line.delta(), line.balance(), note);
                }
                if (also != null) {
                    also.run(connection);
                }
            });
            return true;
        } finally {
            locked.forEach(account -> account.lock.unlock());
        }
    }

    /** Sets an exact balance (/eco set, imports). */
    public boolean set(UUID id, String name, long cents, String type, String note) {
        Account account = open(id, name);
        account.lock.lock();
        try {
            return move(type, note, id, name, cents - account.balance);
        } finally {
            account.lock.unlock();
        }
    }

    /** Remembers the balance another economy reported, for /baltop. No audit line: it is not our money. */
    public void remember(UUID id, String name, long cents) {
        Account account = open(id, name);
        if (account.balance != cents) {
            account.balance = cents;
            store.write(connection -> Store.saveAccount(connection, id, account.name, cents));
        }
    }

    public void refreshTop() {
        sorted = System.currentTimeMillis();
        top = accounts.values().stream().sorted(Comparator.comparingLong((Account account) -> -account.balance)).toList();
    }

    /** Richest first; sorted again when the list is more than 10 seconds old. */
    public List<Account> top() {
        if (System.currentTimeMillis() - sorted > 10_000) {
            refreshTop();
        }
        return top;
    }

    public long total() {
        return accounts.values().stream().mapToLong(account -> account.balance).sum();
    }
}
