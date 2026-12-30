package dev.privalo.shop.shop;

import dev.privalo.shop.core.Database;
import dev.privalo.shop.data.Store;

import java.util.HashMap;
import java.util.Map;

/**
 * Price factor of each item. Units bought push it up and units sold push it down, always between min and max, and it
 * goes back to 1 on its own: half of the effect is gone every {@code half-life}.
 */
public final class Demand {

    private record State(double pressure, long updated) {
    }

    private final Store store;
    private final Map<String, State> states = new HashMap<>();
    private boolean enabled;
    private double min;
    private double max;
    private double halfLife;

    public Demand(Store store) {
        this.store = store;
        store.rows("SELECT item, pressure, updated FROM demand", row -> states.put(row.getString(1), new State(row.getDouble(2), row.getLong(3))));
    }

    public void configure(boolean on, double minimum, double maximum, long halfLifeSeconds) {
        enabled = on;
        min = Math.max(0.05, Math.min(1, minimum));
        max = Math.max(1, maximum);
        halfLife = Math.max(60, halfLifeSeconds) * 1000.0;
    }

    public double lowest() {
        return enabled ? min : 1;
    }

    public double highest() {
        return enabled ? max : 1;
    }

    private double pressure(String id, long now) {
        State state = states.get(id);
        return state == null ? 0 : state.pressure() * Math.pow(0.5, Math.max(0, now - state.updated()) / halfLife);
    }

    public double factor(ShopItem item) {
        if (!enabled || !item.dynamic()) {
            return 1;
        }
        double value = Math.tanh(pressure(item.id(), System.currentTimeMillis()) / item.volume());
        return value >= 0 ? 1 + (max - 1) * value : 1 + (1 - min) * value;
    }

    /** Positive when players bought, negative when they sold. */
    public void trade(ShopItem item, int units) {
        if (!enabled || !item.dynamic()) {
            return;
        }
        long now = System.currentTimeMillis();
        double limit = item.volume() * 3;
        double pressure = Math.max(-limit, Math.min(limit, pressure(item.id(), now) + units));
        states.put(item.id(), new State(pressure, now));
        store.write(connection -> Database.update(connection, "INSERT OR REPLACE INTO demand (item, pressure, updated) VALUES (?, ?, ?)", item.id(), pressure, now));
    }

    public void reset() {
        states.clear();
        store.write(connection -> Database.update(connection, "DELETE FROM demand"));
    }
}
