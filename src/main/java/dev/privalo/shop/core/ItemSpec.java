package dev.privalo.shop.core;

import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

import java.util.Base64;
import java.util.Locale;

/**
 * An item written in a YAML file:
 * <ul>
 *   <li>{@code DIAMOND} or {@code DIAMOND x16}</li>
 *   <li>{@code oraxen:ruby}, {@code radiantitems:kris}, {@code radiantgens:diamond} (optionally {@code x4})</li>
 *   <li>{@code snapshot:<base64>}: any exact item, saved from the hand by the editors</li>
 *   <li>a section with {@code item:} plus {@code amount, name, lore, enchants, glow, unbreakable, custom-model-data, potion}</li>
 * </ul>
 * Items of other plugins are resolved when used, so the load order and their reloads do not matter.
 */
public final class ItemSpec {

    private final String reference;
    private final String provider;
    private final String id;
    private final int amount;
    private final ConfigurationSection options;
    private ItemStack snapshot;

    private ItemSpec(String reference, ConfigurationSection options) {
        String text = reference == null ? "" : reference.trim();
        int count = 1;
        int space = text.lastIndexOf(" x");
        if (space > 0 && text.substring(space + 2).matches("\\d{1,4}")) {
            count = Integer.parseInt(text.substring(space + 2));
            text = text.substring(0, space).trim();
        }
        this.reference = text;
        this.options = options;
        this.amount = Math.max(1, options == null ? count : options.getInt("amount", count));
        int colon = text.indexOf(':');
        String prefix = colon < 0 ? "" : text.substring(0, colon).toLowerCase(Locale.ROOT);
        if (prefix.equals("snapshot")) {
            provider = "snapshot";
            id = text.substring(colon + 1);
            try {
                snapshot = ItemStack.deserializeBytes(Base64.getDecoder().decode(id));
            } catch (RuntimeException ex) {
                snapshot = null;
            }
        } else if (colon > 0 && CustomItems.provider(prefix) != null) {
            provider = CustomItems.provider(prefix);
            id = text.substring(colon + 1).trim();
        } else {
            provider = "minecraft";
            id = prefix.equals("minecraft") ? text.substring(colon + 1) : text;
        }
    }

    public static ItemSpec of(String reference) {
        return new ItemSpec(reference, null);
    }

    /** A string or a section at {@code path}; null when nothing is there. */
    public static ItemSpec read(ConfigurationSection parent, String path) {
        ConfigurationSection section = parent.getConfigurationSection(path);
        if (section != null) {
            return new ItemSpec(section.getString("item", section.getString("material", "")), section);
        }
        String text = parent.getString(path);
        return text == null || text.isBlank() ? null : of(text);
    }

    /** The shortest reference that recreates this stack (amount not included). */
    public static String reference(ItemStack stack) {
        String custom = CustomItems.identify(stack);
        if (custom != null) {
            return custom;
        }
        if (stack.isSimilar(new ItemStack(stack.getType()))) {
            return stack.getType().name();
        }
        return "snapshot:" + Base64.getEncoder().encodeToString(stack.asQuantity(1).serializeAsBytes());
    }

    public String reference() {
        return reference;
    }

    /** False when the section changes the item itself (name, enchantments...), so it is not the same as its reference. */
    public boolean plain() {
        return options == null || options.getKeys(false).stream().allMatch(key -> key.equals("item") || key.equals("material") || key.equals("amount"));
    }

    public String provider() {
        return provider;
    }

    public int amount() {
        return amount;
    }

    /** False when it can never work (unknown material, broken snapshot); other plugins' items are checked on use. */
    public boolean valid() {
        return switch (provider) {
            case "minecraft" -> material() != null;
            case "snapshot" -> snapshot != null;
            default -> !id.isEmpty();
        };
    }

    public Material material() {
        Material material = Material.matchMaterial(id);
        return material == null || material.isAir() || !material.isItem() ? null : material;
    }

    /** A new stack of one unit, or null when the item is not available. */
    public ItemStack unit() {
        ItemStack stack = switch (provider) {
            case "minecraft" -> material() == null ? null : new ItemStack(material());
            case "snapshot" -> snapshot == null ? null : snapshot.clone();
            default -> CustomItems.create(provider, id);
        };
        if (stack != null) {
            stack.setAmount(1);
            if (options != null) {
                apply(stack);
            }
        }
        return stack;
    }

    /** A new stack with the configured amount (it can exceed the stack size: give it with {@link Inventories}). */
    public ItemStack create() {
        ItemStack stack = unit();
        return stack == null ? null : stack.asQuantity(amount);
    }

    /** Same item for a menu: the amount is limited to one stack. */
    public ItemStack display() {
        ItemStack stack = unit();
        return stack == null ? null : stack.asQuantity(Math.min(amount, Math.max(1, stack.getMaxStackSize())));
    }

    /**
     * Whether a stack held by a player is this item. Vanilla entries only accept untouched items (no name, enchants,
     * damage or data); custom ones are compared by id and must be as new: no damage, uses spent, added enchantments,
     * owner nor any other data a player would lose, or renew for free, by trading them.
     */
    public boolean matches(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        String custom = CustomItems.identify(stack);
        if (!provider.equals("minecraft") && !provider.equals("snapshot") && !provider.equals("radiantgens")) {
            if (!(provider + ":" + id).equals(custom) || stack.getItemMeta() instanceof org.bukkit.inventory.meta.Damageable d && d.hasDamage()) {
                return false;
            }
            ItemStack fresh = unit();
            return fresh != null && CustomItems.asNew(stack, fresh);
        }
        if (custom != null) {
            return false;
        }
        ItemStack unit = unit();
        return unit != null && unit.isSimilar(stack);
    }

    private void apply(ItemStack stack) {
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return;
        }
        String name = options.getString("name");
        if (name != null) {
            meta.displayName(Text.parse("<!italic>" + name));
        }
        if (options.isList("lore")) {
            meta.lore(options.getStringList("lore").stream().map(line -> (Component) Text.parse("<!italic>" + line)).toList());
        }
        ConfigurationSection enchants = options.getConfigurationSection("enchants");
        if (enchants != null) {
            for (String key : enchants.getKeys(false)) {
                Enchantment enchantment = enchantment(key);
                if (enchantment == null) {
                    continue;
                }
                if (meta instanceof EnchantmentStorageMeta book) {
                    book.addStoredEnchant(enchantment, enchants.getInt(key, 1), true);
                } else {
                    meta.addEnchant(enchantment, enchants.getInt(key, 1), true);
                }
            }
        }
        if (options.getBoolean("glow")) {
            meta.setEnchantmentGlintOverride(true);
        }
        if (options.getBoolean("unbreakable")) {
            meta.setUnbreakable(true);
        }
        if (options.isInt("custom-model-data")) {
            meta.setCustomModelData(options.getInt("custom-model-data"));
        }
        if (meta instanceof PotionMeta potion && options.getString("potion") != null) {
            NamespacedKey key = NamespacedKey.fromString(options.getString("potion", "").toLowerCase(Locale.ROOT));
            PotionType type = key == null ? null : Registry.POTION.get(key);
            if (type != null) {
                potion.setBasePotionType(type);
            }
        }
        stack.setItemMeta(meta);
    }

    public static Enchantment enchantment(String name) {
        NamespacedKey key = NamespacedKey.fromString(name.toLowerCase(Locale.ROOT));
        return key == null ? null : Registry.ENCHANTMENT.get(key);
    }
}
