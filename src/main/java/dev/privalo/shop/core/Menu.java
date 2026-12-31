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

    /** Same, with its slot in the player's inventory. */
    protected void clickOwn(int slot, ItemStack item, ClickType type) {
        clickOwn(item, type);
    }

    /** Name under gui.yml → menus with its own button positions, or null. */
    protected String id() {
        return null;
    }

    /** One line of nine characters per row, or empty to use the frame of gui.yml. */
    protected List<String> layout() {
        return List.of();
    }

    /** Background of this menu, or null for the one of gui.yml. */
    protected String background() {
        return null;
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
        build();
        List<String> layout = layout();
        Map<Character, ItemStack> panes = new HashMap<>();
        for (int slot = 0; slot < size; slot++) {
            ItemStack item = inventory.getItem(slot);
            if (item == null || item.isEmpty()) {
                char symbol = symbol(layout, slot, size / 9);
                inventory.setItem(slot, panes.computeIfAbsent(symbol, key -> items().pane(key, background())));
            }
        }
    }

    private char symbol(List<String> layout, int slot, int rows) {
        int row = slot / 9;
        if (!layout.isEmpty()) {
            return row < layout.size() && slot % 9 < layout.get(row).length() ? layout.get(row).charAt(slot % 9) : '-';
        }
        int edge = Math.min(row, rows - 1 - row);
        String line = core.guiConfig().getString(edge == 0 ? "frame.edge" : edge == 1 && rows > 4 ? "frame.second" : "frame.middle", "---------");
        return slot % 9 < line.length() ? line.charAt(slot % 9) : '-';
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

    /** Button of gui.yml / lang; its slot can be changed there (-1 hides it), for one menu or for all of them. */
    protected void button(int slot, String key, Consumer<ClickType> action, String... kv) {
        set(position(slot, key), items().button(key, kv), action);
    }

    /** menus.&lt;menu&gt;.slots.&lt;key&gt;, then items.&lt;key&gt;.slot, then the default. */
    protected int position(int slot, String key) {
        int general = core.guiConfig().getInt("items." + key + ".slot", slot);
        return id() == null ? general : core.guiConfig().getInt("menus." + id() + ".slots." + key, general);
    }

    /** Whether something was already put in this slot. */
    protected boolean used(int slot) {
        ItemStack item = inventory.getItem(slot);
        return item != null && !item.isEmpty();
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
