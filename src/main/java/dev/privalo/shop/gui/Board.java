package dev.privalo.shop.gui;

import dev.privalo.shop.shop.Category;
import dev.privalo.shop.shop.ShopItem;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Where everything goes in the main menu or in a category. Entries with their own slot keep it; the others take the free
 * places in order, centred when they fit in one page. The last row is always for the buttons.
 */
final class Board {

    /** A category or an item. */
    record Entry(Category section, ShopItem item) {

        String key() {
            return section != null ? section.id() : item.key();
        }

        private int page() {
            return section != null ? 0 : item.page();
        }

        private int slot() {
            return section != null ? section.slot() : item.slot();
        }
    }

    private static final int WIDTH = 7;

    final int rows;
    final List<Map<Integer, Entry>> pages = new ArrayList<>();

    Board(List<Entry> entries, int wantedRows, List<String> layout) {
        rows = wantedRows > 0 ? wantedRows : !layout.isEmpty() ? Math.max(3, Math.min(6, layout.size())) : fit(entries);
        List<Entry> automatic = new ArrayList<>();
        for (Entry entry : entries) {
            if (entry.slot() < 0 || entry.slot() >= (rows - 1) * 9 || entry.page() > 50 || page(entry.page()).putIfAbsent(entry.slot(), entry) != null) {
                automatic.add(entry);
            }
        }
        List<Integer> slots = slots(layout);
        if (pages.isEmpty() && layout.isEmpty() && automatic.size() <= slots.size()) {
            centre(automatic);
        } else {
            fill(automatic, slots);
        }
        page(0);
    }

    static Entry of(Category section) {
        return new Entry(section, null);
    }

    static Entry of(ShopItem item) {
        return new Entry(null, item);
    }

    private Map<Integer, Entry> page(int index) {
        while (pages.size() <= index) {
            pages.add(new TreeMap<>());
        }
        return pages.get(index);
    }

    private static int fit(List<Entry> entries) {
        int needed = (entries.size() + WIDTH - 1) / WIDTH;
        for (Entry entry : entries) {
            needed = Math.max(needed, entry.slot() / 9);
        }
        return Math.max(3, Math.min(6, needed + 2));
    }

    /** Places marked with 'x', or the inside of the menu. */
    private List<Integer> slots(List<String> layout) {
        List<Integer> slots = new ArrayList<>();
        for (int slot = 0; slot < (rows - 1) * 9; slot++) {
            int row = slot / 9;
            int column = slot % 9;
            if (layout.isEmpty() ? row > 0 && column > 0 && column < 8 : row < layout.size() && column < layout.get(row).length() && layout.get(row).charAt(column) == 'x') {
                slots.add(slot);
            }
        }
        return slots;
    }

    private void fill(List<Entry> entries, List<Integer> slots) {
        int next = 0;
        for (int index = 0; next < entries.size() && !slots.isEmpty(); index++) {
            for (int slot : slots) {
                if (next < entries.size() && page(index).putIfAbsent(slot, entries.get(next)) == null) {
                    next++;
                }
            }
        }
    }

    private void centre(List<Entry> entries) {
        int lines = (entries.size() + WIDTH - 1) / WIDTH;
        int row = 1 + (rows - 2 - lines) / 2;
        for (int start = 0; start < entries.size(); start += WIDTH, row++) {
            int[] columns = columns(Math.min(WIDTH, entries.size() - start), lines == 1);
            for (int i = 0; i < columns.length; i++) {
                page(0).put(row * 9 + columns[i], entries.get(start + i));
            }
        }
    }

    private static int[] columns(int count, boolean alone) {
        return switch (count) {
            case 1 -> new int[]{4};
            case 2 -> new int[]{3, 5};
            case 3 -> alone ? new int[]{2, 4, 6} : new int[]{3, 4, 5};
            case 4 -> alone ? new int[]{1, 3, 5, 7} : new int[]{2, 3, 5, 6};
            case 5 -> new int[]{2, 3, 4, 5, 6};
            case 6 -> new int[]{1, 2, 3, 5, 6, 7};
            default -> new int[]{1, 2, 3, 4, 5, 6, 7};
        };
    }
}
