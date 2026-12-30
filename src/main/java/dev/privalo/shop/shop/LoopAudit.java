package dev.privalo.shop.shop;

import dev.privalo.shop.core.CustomItems;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.CookingRecipe;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.StonecuttingRecipe;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Looks for free money: the cheapest way of getting every item (buying it, or buying the ingredients of any recipe the
 * server really has, chained as many times as needed) at the lowest possible price, against the highest price the
 * server could pay for it. Covers crafting, furnaces and stonecutters; not villagers, brewing nor smithing.
 */
public final class LoopAudit {

    public record Loop(ShopItem item, double sell, double cost, String via) {
    }

    private record Path(ItemKey output, int amount, List<List<ItemKey>> inputs) {
    }

    private record ItemKey(String id) {
    }

    private LoopAudit() {
        throw new AssertionError("Clase de utilidades: no se instancia");
    }

    /**
     * @param cheapest lowest price the item can be bought for, in cents, or -1
     * @param dearest  highest price the server can pay for it, in cents
     */
    public static List<Loop> run(Collection<ShopItem> items, java.util.function.ToDoubleFunction<ShopItem> cheapest, java.util.function.ToDoubleFunction<ShopItem> dearest) {
        Map<ItemKey, Double> cost = new HashMap<>();
        Map<ItemKey, String> via = new HashMap<>();
        for (ShopItem item : items) {
            double price = item.item() == null ? -1 : cheapest.applyAsDouble(item);
            if (price >= 0) {
                cost.merge(key(item), price, Math::min);
                via.put(key(item), "compra directa");
            }
        }
        List<Path> paths = paths();
        boolean changed = true;
        for (int round = 0; changed && round < 24; round++) {
            changed = false;
            for (Path path : paths) {
                double total = total(path, cost);
                if (total < 0) {
                    continue;
                }
                double unit = total / path.amount();
                if (unit < cost.getOrDefault(path.output(), Double.MAX_VALUE) - 1e-6) {
                    cost.put(path.output(), unit);
                    via.put(path.output(), describe(path));
                    changed = true;
                }
            }
        }
        List<Loop> loops = new ArrayList<>();
        for (ShopItem item : items) {
            Double price = item.item() == null ? null : cost.get(key(item));
            double sell = item.item() == null ? 0 : dearest.applyAsDouble(item);
            if (price != null && sell > 0 && sell >= price) {
                loops.add(new Loop(item, sell, price, via.get(key(item))));
            }
        }
        return loops;
    }

    private static ItemKey key(ShopItem item) {
        Material material = item.item().provider().equals("minecraft") && item.item().plain() ? item.item().material() : null;
        return new ItemKey(material == null ? item.id() : material.name());
    }

    private static double total(Path path, Map<ItemKey, Double> cost) {
        double total = 0;
        for (List<ItemKey> choice : path.inputs()) {
            double best = Double.MAX_VALUE;
            for (ItemKey option : choice) {
                Double price = cost.get(option);
                if (price != null) {
                    best = Math.min(best, Math.max(0, price - remainder(option, cost)));
                }
            }
            if (best == Double.MAX_VALUE) {
                return -1;
            }
            total += best;
        }
        return total;
    }

    /** Buckets and bottles come back when crafting. */
    private static double remainder(ItemKey option, Map<ItemKey, Double> cost) {
        Material material = Material.getMaterial(option.id());
        Material rest = material == null ? null : material.getCraftingRemainingItem();
        return rest == null ? 0 : cost.getOrDefault(new ItemKey(rest.name()), 0.0);
    }

    private static String describe(Path path) {
        StringBuilder text = new StringBuilder();
        Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        path.inputs().forEach(choice -> counts.merge(choice.get(0).id(), 1, Integer::sum));
        counts.forEach((id, count) -> text.append(text.isEmpty() ? "" : " + ").append(count).append("× ").append(id));
        return text + " → " + path.amount() + "×";
    }

    private static List<Path> paths() {
        List<Path> paths = new ArrayList<>();
        for (Iterator<Recipe> recipes = Bukkit.recipeIterator(); recipes.hasNext(); ) {
            Recipe recipe;
            try {
                recipe = recipes.next();
            } catch (RuntimeException ex) {
                continue;
            }
            Stream<RecipeChoice> choices = switch (recipe) {
                case ShapedRecipe shaped -> String.join("", shaped.getShape()).chars().mapToObj(symbol -> shaped.getChoiceMap().get((char) symbol));
                case ShapelessRecipe shapeless -> shapeless.getChoiceList().stream();
                case CookingRecipe<?> cooking -> Stream.of(cooking.getInputChoice());
                case StonecuttingRecipe cutting -> Stream.of(cutting.getInputChoice());
                default -> null;
            };
            ItemStack result = recipe.getResult();
            if (choices == null || result == null || result.isEmpty()) {
                continue;
            }
            List<List<ItemKey>> inputs = choices.filter(choice -> choice != null).map(LoopAudit::options).toList();
            if (!inputs.isEmpty() && inputs.stream().noneMatch(List::isEmpty)) {
                paths.add(new Path(key(result), Math.max(1, result.getAmount()), inputs));
            }
        }
        return paths;
    }

    private static List<ItemKey> options(RecipeChoice choice) {
        return switch (choice) {
            case RecipeChoice.MaterialChoice materials -> materials.getChoices().stream().map(material -> new ItemKey(material.name())).toList();
            case RecipeChoice.ExactChoice exact -> exact.getChoices().stream().map(LoopAudit::key).toList();
            default -> List.of();
        };
    }

    private static ItemKey key(ItemStack stack) {
        String custom = CustomItems.identify(stack);
        return new ItemKey(custom != null ? custom : stack.getType().name());
    }
}
