package dev.privalo.shop.core;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** GUI buttons: item and glow from gui.yml → items.&lt;key&gt;, name and lore from the language file. */
public final class Buttons {

    private final RadiantPlugin plugin;

    Buttons(RadiantPlugin plugin) {
        this.plugin = plugin;
    }

    /** Background of a layout: 'a' filler, 'b' accent-filler, a space is an empty slot and anything else inner-filler. */
    ItemStack pane(char symbol, String background) {
        if (symbol == ' ') {
            return null;
        }
        String key = symbol == 'a' ? "filler" : symbol == 'b' ? "accent-filler" : "inner-filler";
        ItemStack item = icon(background != null && key.equals("inner-filler") ? background : plugin.guiConfig().getString(key), Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(" "));
        meta.setHideTooltip(true);
        item.setItemMeta(meta);
        return item;
    }

    /** Vanilla material or custom item ("oraxen:id", "radiantitems:id"). */
    public static ItemStack icon(String reference, Material fallback) {
        ItemStack item = reference == null || reference.isBlank() ? null : ItemSpec.of(reference).display();
        return item == null ? new ItemStack(fallback) : item;
    }

    public ItemStack button(String key, String... kv) {
        return decorate(icon(plugin.guiConfig().getString("items." + key + ".material"), Material.PAPER), key, kv);
    }

    /** Replaces name and lore of an item with the texts of a button. */
    public ItemStack decorate(ItemStack base, String key, String... kv) {
        ItemStack item = base.clone();
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            item = new ItemStack(Material.PAPER);
            meta = item.getItemMeta();
        }
        meta.displayName(line(Lang.apply(plugin.msg().gui("items." + key + ".name"), kv)));
        meta.lore(lore(plugin.msg().guiLore(key), kv));
        finish(meta, key);
        item.setItemMeta(meta);
        return item;
    }

    /** Keeps the item as it is (name, lore, enchantments) and adds the lore of a button below. */
    public ItemStack append(ItemStack base, String key, String... kv) {
        ItemStack item = base.clone();
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return decorate(base, key, kv);
        }
        List<Component> lore = meta.hasLore() && meta.lore() != null ? new ArrayList<>(meta.lore()) : new ArrayList<>();
        lore.addAll(lore(plugin.msg().guiLore(key), kv));
        meta.lore(lore);
        if (plugin.guiConfig().getBoolean("items." + key + ".glow")) {
            meta.setEnchantmentGlintOverride(true);
        }
        item.setItemMeta(meta);
        return item;
    }

    private void finish(ItemMeta meta, String key) {
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP, ItemFlag.HIDE_ENCHANTS);
        if (plugin.guiConfig().getBoolean("items." + key + ".glow")) {
            meta.setEnchantmentGlintOverride(true);
        }
    }

    /** Lore lines; a line that only had placeholders and ends up empty is dropped, "\n" splits lines. */
    public static List<Component> lore(List<String> lines, String... kv) {
        List<Component> lore = new ArrayList<>();
        for (String line : lines) {
            String applied = Lang.apply(line, kv);
            if (line.contains("%") && applied.isBlank()) {
                continue;
            }
            for (String part : applied.split("\n")) {
                lore.add(line(part));
            }
        }
        return lore;
    }

    public ItemStack glow(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        meta.setEnchantmentGlintOverride(true);
        item.setItemMeta(meta);
        return item;
    }

    public ItemStack head(String key, UUID owner, String... kv) {
        ItemStack item = button(key, kv);
        if (item.getItemMeta() instanceof SkullMeta skull) {
            skull.setOwningPlayer(Bukkit.getOfflinePlayer(owner));
            item.setItemMeta(skull);
        }
        return item;
    }

    public String bar(double fraction) {
        return Text.bar(fraction, plugin.guiConfig().getInt("progress-bar.length", 20),
                plugin.guiConfig().getString("progress-bar.symbol", "|"),
                plugin.guiConfig().getString("progress-bar.filled", "<green>"),
                plugin.guiConfig().getString("progress-bar.empty", "<dark_gray>"));
    }

    private static Component line(String text) {
        return Text.parse("<!italic>" + text);
    }
}
