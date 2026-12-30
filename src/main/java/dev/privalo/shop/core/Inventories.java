package dev.privalo.shop.core;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** Counting, taking and giving items in the 36 storage slots of a player (armour and off-hand are never touched). */
public final class Inventories {

    private Inventories() {
        throw new AssertionError("Clase de utilidades: no se instancia");
    }

    public static int count(Player player, Predicate<ItemStack> filter) {
        int total = 0;
        for (ItemStack item : player.getInventory().getStorageContents()) {
            if (item != null && !item.isEmpty() && filter.test(item)) {
                total += item.getAmount();
            }
        }
        return total;
    }

    /** Takes exactly {@code amount} matching items, or nothing at all when there are not enough. */
    public static boolean take(Player player, Predicate<ItemStack> filter, int amount) {
        if (amount <= 0 || count(player, filter) < amount) {
            return false;
        }
        ItemStack[] contents = player.getInventory().getStorageContents();
        int left = amount;
        for (int i = 0; i < contents.length && left > 0; i++) {
            ItemStack item = contents[i];
            if (item == null || item.isEmpty() || !filter.test(item)) {
                continue;
            }
            int taken = Math.min(left, item.getAmount());
            left -= taken;
            contents[i] = taken == item.getAmount() ? null : item.asQuantity(item.getAmount() - taken);
        }
        player.getInventory().setStorageContents(contents);
        return true;
    }

    /** How many units of this item fit right now. */
    public static int space(Player player, ItemStack unit) {
        int max = Math.max(1, unit.getMaxStackSize());
        int space = 0;
        for (ItemStack item : player.getInventory().getStorageContents()) {
            if (item == null || item.isEmpty()) {
                space += max;
            } else if (item.isSimilar(unit)) {
                space += Math.max(0, max - item.getAmount());
            }
        }
        return space;
    }

    /** Gives a stack of any size split into legal stacks; returns what did not fit. */
    public static List<ItemStack> give(Player player, ItemStack stack) {
        List<ItemStack> left = new ArrayList<>();
        for (ItemStack part : split(stack)) {
            left.addAll(player.getInventory().addItem(part).values());
        }
        return left;
    }

    public static List<ItemStack> split(ItemStack stack) {
        List<ItemStack> parts = new ArrayList<>();
        int max = Math.max(1, stack.getMaxStackSize());
        for (int left = stack.getAmount(); left > 0; left -= max) {
            parts.add(stack.asQuantity(Math.min(left, max)));
        }
        return parts;
    }
}
