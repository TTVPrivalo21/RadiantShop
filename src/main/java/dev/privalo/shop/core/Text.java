package dev.privalo.shop.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.Locale;

/** MiniMessage helpers and number / time / progress-bar formatting. */
public final class Text {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private Text() {
        throw new AssertionError("Clase de utilidades: no se instancia");
    }

    /** MiniMessage text; "&amp;a" style colours are accepted too when the text has no MiniMessage tags. */
    public static Component parse(String text) {
        if (text == null || text.isEmpty()) {
            return Component.empty();
        }
        if (text.indexOf('§') >= 0 || (text.indexOf('&') >= 0 && text.indexOf('<') < 0)) {
            return LegacyComponentSerializer.legacyAmpersand().deserialize(text.replace('§', '&'));
        }
        return MM.deserialize(text);
    }

    /** Escapes user-provided text before inserting it into a template. */
    public static String escape(String text) {
        return text == null ? "" : MM.escapeTags(text);
    }

    public static String strip(String text) {
        return text == null ? "" : PlainTextComponentSerializer.plainText().serialize(parse(text));
    }

    public static String serialize(Component component) {
        return MM.serialize(component);
    }

    /** Name of an item as MiniMessage: its custom name, or the vanilla name translated by each client. */
    public static String itemName(ItemStack item) {
        if (item == null || item.isEmpty()) {
            return "-";
        }
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            if (meta.hasDisplayName() && meta.displayName() != null) {
                return MM.serialize(meta.displayName());
            }
            if (meta.hasItemName()) {
                return MM.serialize(meta.itemName());
            }
        }
        return "<lang:" + item.translationKey() + ">";
    }

    /** Up to two decimals, without trailing zeros ("4.5", "12", "0.25"). */
    public static String number(double value) {
        double rounded = Math.round(value * 100.0) / 100.0;
        if (rounded == Math.rint(rounded)) {
            return String.valueOf((long) rounded);
        }
        String text = String.format(Locale.ROOT, "%.2f", rounded);
        return text.endsWith("0") ? text.substring(0, text.length() - 1) : text;
    }

    /** Seconds as "1d 02h" / "1h 05m" / "1m 05s" / "12s". */
    public static String time(long seconds) {
        long s = Math.max(0, seconds);
        if (s >= 86_400) {
            return (s / 86_400) + "d " + String.format("%02dh", (s % 86_400) / 3600);
        }
        if (s >= 3600) {
            return (s / 3600) + "h " + String.format("%02dm", (s % 3600) / 60);
        }
        if (s >= 60) {
            return (s / 60) + "m " + String.format("%02ds", s % 60);
        }
        return s + "s";
    }

    /** Percentage of a 0-1 fraction; small chances keep enough decimals to never read as 0. */
    public static String percent(double fraction) {
        double value = Math.max(0, Math.min(1, fraction)) * 100.0;
        String text = String.format(Locale.ROOT, value >= 1 || value == 0 ? "%.2f" : "%.4f", value);
        text = text.replaceAll("0+$", "").replaceAll("\\.$", "");
        return text.isEmpty() ? "0" : text;
    }

    public static String bar(double fraction, int length, String symbol, String filled, String empty) {
        int size = Math.max(1, length);
        int done = (int) Math.round(Math.max(0, Math.min(1, fraction)) * size);
        return filled + symbol.repeat(done) + empty + symbol.repeat(size - done);
    }

    /** "GOLDEN_APPLE" → "Golden apple". */
    public static String pretty(String constant) {
        if (constant == null || constant.isEmpty()) {
            return "";
        }
        String lower = constant.toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }
}
