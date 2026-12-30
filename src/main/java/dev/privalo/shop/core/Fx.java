package dev.privalo.shop.core;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;

import java.util.Locale;

/** Native sounds parsed from config strings ("entity.player.levelup:1:1.2") and small particle effects. */
public final class Fx {

    private Fx() {
        throw new AssertionError("Clase de utilidades: no se instancia");
    }

    /** Plays a sound spec for one player at their position (invalid or empty specs are ignored). */
    public static void sound(Player player, String spec) {
        Sound parsed = Sound.parse(spec);
        if (parsed != null && player != null) {
            player.playSound(player.getLocation(), parsed.key(), parsed.volume(), parsed.pitch());
        }
    }

    /** Parsed sound spec. */
    public record Sound(String key, float volume, float pitch) {

        public static Sound parse(String spec) {
            if (spec == null || spec.isBlank()) {
                return null;
            }
            String[] parts = spec.trim().split(":");
            int index = 0;
            String key = parts[index++].toLowerCase(Locale.ROOT);
            if (key.equals("minecraft") && parts.length > 1) {
                key = parts[index++].toLowerCase(Locale.ROOT);
            }
            float volume = 1f;
            float pitch = 1f;
            try {
                if (parts.length > index) {
                    volume = Float.parseFloat(parts[index++]);
                }
                if (parts.length > index) {
                    pitch = Float.parseFloat(parts[index]);
                }
            } catch (NumberFormatException ex) {
                return null;
            }
            return new Sound(key, volume, pitch);
        }
    }

}
