package dev.privalo.shop.shop;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToDoubleFunction;

/** config.yml → shop.ranks: cheaper purchases and better sales with radiantshop.rank.&lt;id&gt;. The best one counts, they do not add up. */
public final class Ranks {

    public record Rank(String id, String name, double discount, double bonus, List<String> sections) {

        boolean covers(Category category) {
            return sections.isEmpty() || category != null && (sections.contains(category.id()) || sections.contains(category.parent()));
        }
    }

    private List<Rank> ranks = List.of();

    void load(ConfigurationSection section) {
        List<Rank> loaded = new ArrayList<>();
        for (String id : section == null ? List.<String>of() : section.getKeys(false)) {
            ConfigurationSection rank = section.getConfigurationSection(id);
            if (rank != null) {
                loaded.add(new Rank(id, rank.getString("name", id), Math.max(0, Math.min(90, rank.getDouble("discount"))),
                        Math.max(0, Math.min(500, rank.getDouble("sell-bonus"))), rank.getStringList("sections")));
            }
        }
        ranks = List.copyOf(loaded);
    }

    /** Operators have every permission, so only ranks that somebody really assigned count. */
    private static boolean has(Player player, Rank rank) {
        String permission = "radiantshop.rank." + rank.id();
        return player != null && player.isPermissionSet(permission) && player.hasPermission(permission);
    }

    private double best(Player player, Category category, ToDoubleFunction<Rank> value) {
        double best = 0;
        for (Rank rank : ranks) {
            if (value.applyAsDouble(rank) > best && rank.covers(category) && has(player, rank)) {
                best = value.applyAsDouble(rank);
            }
        }
        return best;
    }

    /** Percentage off when buying in this category. */
    double discount(Player player, Category category) {
        return best(player, category, Rank::discount);
    }

    /** Extra percentage when selling. */
    double bonus(Player player, Category category) {
        return best(player, category, Rank::bonus);
    }

    /** Ranks of the player, for the menus. */
    public List<Rank> of(Player player) {
        return ranks.stream().filter(rank -> has(player, rank)).toList();
    }

    /** The best discount anybody could have: the loop guard counts on it. */
    double maxDiscount() {
        return ranks.stream().mapToDouble(Rank::discount).max().orElse(0);
    }

    double maxBonus() {
        return ranks.stream().mapToDouble(Rank::bonus).max().orElse(0);
    }
}
