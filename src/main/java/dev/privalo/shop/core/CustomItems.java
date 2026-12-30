package dev.privalo.shop.core;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.Locale;
import java.util.logging.Level;

/**
 * Items of other plugins, reached through reflection so none of them is required: Oraxen (first class: items, names,
 * reload event), RadiantItems and RadiantGens. ItemsAdder and Nexo are only a last resort: their
 * ids are never listed nor recognised before the ones above.
 */
public final class CustomItems {

    private static final String ITEMSADDER = "dev.lone.itemsadder.api.CustomStack";
    private static final String NEXO = "com.nexomc.nexo.api.NexoItems";
    private static final NamespacedKey RADIANT_ID = new NamespacedKey("radiantitems", "id");
    /** RadiantItems: uuid, its signature and the revision; Oraxen and Nexo: the random id of unstackable items. */
    private static final Set<String> COPY_DATA = Set.of("uuid", "sig", "rev", "unstackable");

    private CustomItems() {
        throw new AssertionError("Clase de utilidades: no se instancia");
    }

    /** "oraxen", "radiantitems", "radiantgens", or null when the prefix is not a known provider. */
    public static String provider(String prefix) {
        return switch (prefix.toLowerCase(Locale.ROOT)) {
            case "oraxen", "ox" -> "oraxen";
            case "radiantitems", "ri" -> "radiantitems";
            case "radiantgens", "gens" -> "radiantgens";
            case "itemsadder", "ia" -> "itemsadder";
            case "nexo" -> "nexo";
            default -> null;
        };
    }

    public static boolean installed(String provider) {
        return plugin(provider) != null;
    }

    private static Plugin plugin(String provider) {
        String name = switch (provider) {
            case "oraxen" -> "Oraxen";
            case "radiantitems" -> "RadiantItems";
            case "itemsadder" -> "ItemsAdder";
            case "nexo" -> "Nexo";
            default -> "RadiantGens";
        };
        Plugin plugin = Bukkit.getPluginManager().getPlugin(name);
        return plugin != null && plugin.isEnabled() ? plugin : null;
    }

    /** A new copy of the item (unique ids and default uses included), or null when it does not exist (yet). */
    public static ItemStack create(String provider, String id) {
        Plugin plugin = plugin(provider);
        if (plugin == null) {
            return null;
        }
        try {
            Object result = switch (provider) {
                case "oraxen" -> {
                    Object builder = oraxen(plugin).getMethod("getItemById", String.class).invoke(null, id);
                    yield builder == null ? null : call(builder, "build");
                }
                case "radiantitems" -> {
                    Object def = call(call(plugin, "items"), "get", id);
                    yield def == null ? null : call(call(plugin, "factory"), "create", def, 1);
                }
                case "itemsadder" -> {
                    Object custom = type(plugin, ITEMSADDER).getMethod("getInstance", String.class).invoke(null, id);
                    yield custom == null ? null : call(custom, "getItemStack");
                }
                case "nexo" -> {
                    Object builder = type(plugin, NEXO).getMethod("itemFromId", String.class).invoke(null, id);
                    yield builder == null ? null : call(builder, "build");
                }
                default -> {
                    Object registry = call(plugin, "registry");
                    Object tier = call(registry, "get", id);
                    yield tier == null ? null : call(registry, "item", tier, 1);
                }
            };
            return result instanceof ItemStack stack && !stack.isEmpty() ? stack.clone() : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            Bukkit.getLogger().log(Level.FINE, "No se pudo crear " + provider + ":" + id, ex);
            return null;
        }
    }

    /** "oraxen:ruby" / "radiantitems:kris" when the stack belongs to one of the supported plugins, else null. */
    public static String identify(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.hasItemMeta()) {
            return null;
        }
        String radiant = stack.getItemMeta().getPersistentDataContainer().get(RADIANT_ID, PersistentDataType.STRING);
        if (radiant != null) {
            return "radiantitems:" + radiant;
        }
        Plugin oraxen = plugin("oraxen");
        if (oraxen != null) {
            try {
                Object id = oraxen(oraxen).getMethod("getIdByItem", ItemStack.class).invoke(null, stack);
                if (id != null) {
                    return "oraxen:" + id;
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
                Bukkit.getLogger().log(Level.FINE, "Oraxen getIdByItem", ex);
            }
        }
        return fallback(stack);
    }

    /** Same enchantments and stored data as a new copy; what is different in every copy (unique ids, revision) is ignored. */
    public static boolean asNew(ItemStack stack, ItemStack fresh) {
        return stack.getEnchantments().equals(fresh.getEnchantments()) && data(stack).equals(data(fresh));
    }

    private static PersistentDataContainer data(ItemStack stack) {
        PersistentDataContainer data = stack.getItemMeta().getPersistentDataContainer();
        for (NamespacedKey key : List.copyOf(data.getKeys())) {
            if (COPY_DATA.contains(key.getKey())) {
                data.remove(key);
            }
        }
        return data;
    }

    private static String fallback(ItemStack stack) {
        try {
            Plugin plugin = plugin("itemsadder");
            if (plugin != null) {
                Object custom = type(plugin, ITEMSADDER).getMethod("byItemStack", ItemStack.class).invoke(null, stack);
                if (custom != null) {
                    return "itemsadder:" + call(custom, "getNamespacedID");
                }
            }
            plugin = plugin("nexo");
            if (plugin != null) {
                Object id = type(plugin, NEXO).getMethod("idFromItem", ItemStack.class).invoke(null, stack);
                return id == null ? null : "nexo:" + id;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            Bukkit.getLogger().log(Level.FINE, "ItemsAdder / Nexo", ex);
        }
        return null;
    }

    /** Sorted ids offered by a provider. */
    public static List<String> ids(String provider) {
        Plugin plugin = plugin(provider);
        if (plugin == null) {
            return List.of();
        }
        List<String> ids = new ArrayList<>();
        try {
            switch (provider) {
                case "oraxen" -> addAll(ids, oraxen(plugin).getMethod("getNames").invoke(null));
                case "radiantitems" -> addAll(ids, call(call(plugin, "items"), "ids"));
                case "itemsadder" -> addAll(ids, type(plugin, ITEMSADDER).getMethod("getNamespacedIdsInRegistry").invoke(null));
                case "nexo" -> addAll(ids, type(plugin, NEXO).getMethod("itemNames").invoke(null));
                default -> {
                    for (Object tier : (Collection<?>) call(call(plugin, "registry"), "all")) {
                        ids.add(String.valueOf(call(tier, "id")));
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            Bukkit.getLogger().log(Level.FINE, "ids " + provider, ex);
        }
        Collections.sort(ids);
        return ids;
    }

    /** Runs {@code task} on the main thread every time Oraxen finishes (re)loading its items. */
    public static void onOraxenReload(Plugin owner, Runnable task) {
        listen(owner, "io.th0rgal.oraxen.api.events.OraxenItemsLoadedEvent", event -> {
            if (owner.isEnabled()) {
                Bukkit.getScheduler().runTask(owner, task);
            }
        });
    }

    /** Registers a handler for an Oraxen event by class name; does nothing when Oraxen is not installed. */
    public static void listen(Plugin owner, String eventClass, java.util.function.Consumer<Event> handler) {
        Plugin oraxen = Bukkit.getPluginManager().getPlugin("Oraxen");
        if (oraxen == null) {
            return;
        }
        try {
            Class<? extends Event> type = Class.forName(eventClass, true, oraxen.getClass().getClassLoader()).asSubclass(Event.class);
            Bukkit.getPluginManager().registerEvent(type, new Listener() {
            }, EventPriority.NORMAL, (listener, event) -> {
                if (type.isInstance(event)) {
                    handler.accept(event);
                }
            }, owner, true);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ex) {
            owner.getLogger().warning("Oraxen no ofrece " + eventClass + ": " + ex.getMessage());
        }
    }

    private static Class<?> oraxen(Plugin plugin) throws ClassNotFoundException {
        return type(plugin, "io.th0rgal.oraxen.api.OraxenItems");
    }

    private static Class<?> type(Plugin plugin, String name) throws ClassNotFoundException {
        return Class.forName(name, true, plugin.getClass().getClassLoader());
    }

    private static void addAll(List<String> ids, Object names) {
        for (Object name : (Collection<?>) names) {
            ids.add(String.valueOf(name));
        }
    }

    /** Calls the public method whose parameters accept these arguments. */
    public static Object call(Object target, String name, Object... args) throws ReflectiveOperationException {
        if (target == null) {
            return null;
        }
        for (Method method : target.getClass().getMethods()) {
            if (method.getName().equals(name) && accepts(method.getParameterTypes(), args)) {
                method.setAccessible(true);
                return method.invoke(target, args);
            }
        }
        throw new NoSuchMethodException(target.getClass().getName() + "#" + name);
    }

    private static boolean accepts(Class<?>[] types, Object[] args) {
        if (types.length != args.length) {
            return false;
        }
        for (int i = 0; i < types.length; i++) {
            Class<?> type = types[i] == int.class ? Integer.class : types[i] == boolean.class ? Boolean.class
                    : types[i] == double.class ? Double.class : types[i];
            if (args[i] != null && !type.isInstance(args[i])) {
                return false;
            }
        }
        return true;
    }
}
