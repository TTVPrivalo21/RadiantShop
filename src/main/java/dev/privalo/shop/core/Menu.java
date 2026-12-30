package dev.privalo.shop.core;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;

/**
 * Base of every GUI. The menu is its own {@link InventoryHolder}, so clicks are recognised reliably and every item
 * movement is cancelled by {@link MenuManager}. Slots left empty by {@link #build()} get a filler.
 */
public abstract class Menu implements InventoryHolder {

    protected final Player viewer;
    private final RadiantPlugin core;
    private final Map<Integer, Consumer<ClickType>> actions = new HashMap<>();
    private Inventory inventory;

    protected Menu(RadiantPlugin core, Player viewer) {
        this.core = core;
        this.viewer = viewer;
    }

    protected abstract String title();

    protected abstract int rows();

    protected abstract void build();

    /** An item of the player's own inventory was clicked while this menu is open (nothing is moved). */
    protected void clickOwn(ItemStack item, ClickType type) {
    }

    /** The inventory was closed (also when another menu replaces this one). */
    protected void closed() {
    }

    protected Buttons items() {
        return core.menus().items();
    }

    public void open() {
        if (!core.isEnabled()) {
            return;
        }
        inventory = Bukkit.createInventory(this, Math.max(3, Math.min(6, rows())) * 9, Text.parse(title()));
        render();
        viewer.openInventory(inventory);
        core.menus().track(viewer, this);
    }

    /** Rebuilds the content without reopening the window. */
    protected void render() {
        actions.clear();
        inventory.clear();
        int size = inventory.getSize();
        int rows = size / 9;
        ItemStack border = items().filler();
        for (int slot = 0; slot < size; slot++) {
            int row = slot / 9;
            int column = slot % 9;
            if (row == 0 || row == rows - 1 || column == 0 || column == 8) {
                inventory.setItem(slot, border);
            }
        }
        build();
        ItemStack inner = items().innerFiller();
        for (int slot = 0; slot < size; slot++) {
            ItemStack item = inventory.getItem(slot);
            if (item == null || item.isEmpty()) {
                inventory.setItem(slot, inner);
            }
        }
    }

    protected void set(int slot, ItemStack item, Consumer<ClickType> action) {
        if (slot < 0 || slot >= inventory.getSize()) {
            return;
        }
        inventory.setItem(slot, item);
        if (action != null) {
            actions.put(slot, action);
        } else {
            actions.remove(slot);
        }
    }

    /** Button of gui.yml / lang; gui.yml → items.&lt;key&gt;.slot overrides the default slot (-1 hides it). */
    protected void button(int slot, String key, Consumer<ClickType> action, String... kv) {
        int real = core.guiConfig().getInt("items." + key + ".slot", slot);
        set(real, items().button(key, kv), action);
    }

    void click(int slot, ClickType type) {
        Consumer<ClickType> action = actions.get(slot);
        if (action != null) {
            Fx.sound(viewer, core.guiConfig().getString("click-sound", ""));
            action.accept(type);
        }
    }

    protected static int[] innerSlots(int rows) {
        int[] slots = new int[Math.max(0, (rows - 2) * 7)];
        int index = 0;
        for (int row = 1; row < rows - 1; row++) {
            for (int column = 1; column < 8; column++) {
                slots[index++] = row * 9 + column;
            }
        }
        return slots;
    }

    /** One page of entries in the inner slots of a 6-row menu, with previous / next arrows in slots 45 and 53. */
    protected <T> void paged(List<T> entries, int page, Function<T, ItemStack> icon,
                             Function<T, Consumer<ClickType>> action, IntConsumer openPage) {
        int[] slots = innerSlots(6);
        int pages = pages(entries.size());
        int current = Math.max(0, Math.min(page, pages - 1));
        int start = current * slots.length;
        for (int i = 0; i < slots.length && start + i < entries.size(); i++) {
            T entry = entries.get(start + i);
            set(slots[i], icon.apply(entry), action.apply(entry));
        }
        if (entries.isEmpty()) {
            set(22, items().button("empty"), null);
        }
        String[] kv = {"page", String.valueOf(current + 1), "pages", String.valueOf(pages)};
        if (current > 0) {
            button(45, "previous", click -> openPage.accept(current - 1), kv);
        }
        if (current < pages - 1) {
            button(53, "next", click -> openPage.accept(current + 1), kv);
        }
    }

    protected static int pages(int entries) {
        return Math.max(1, (entries + 27) / 28);
    }

    protected void close() {
        viewer.closeInventory();
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
