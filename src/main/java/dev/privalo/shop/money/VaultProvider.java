package dev.privalo.shop.money;

import dev.privalo.shop.RadiantShop;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.ServicePriority;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Offers the ledger to every plugin that uses Vault. The Economy interface is implemented with a proxy, so Vault is not
 * needed to compile nor to run. Safe to call from any thread.
 */
public final class VaultProvider implements InvocationHandler {

    private static final String ECONOMY = "net.milkbowl.vault.economy.Economy";

    private final RadiantShop plugin;
    private final Class<?> response;
    private final Class<?> responseType;

    private VaultProvider(RadiantShop plugin, Class<?> economy) throws ClassNotFoundException {
        this.plugin = plugin;
        response = Class.forName("net.milkbowl.vault.economy.EconomyResponse", true, economy.getClassLoader());
        responseType = Class.forName("net.milkbowl.vault.economy.EconomyResponse$ResponseType", true, economy.getClassLoader());
    }

    private static Class<?> economy() {
        if (Bukkit.getPluginManager().getPlugin("Vault") == null) {
            return null;
        }
        try {
            return Class.forName(ECONOMY);
        } catch (ClassNotFoundException ex) {
            return null;
        }
    }

    /** Economies registered by other plugins, best priority first. */
    public static List<RegisteredServiceProvider<?>> others(RadiantShop plugin) {
        Class<?> type = economy();
        if (type == null) {
            return List.of();
        }
        Collection<? extends RegisteredServiceProvider<?>> all = registrations(type);
        return all.stream().<RegisteredServiceProvider<?>>map(entry -> entry).filter(entry -> entry.getPlugin() != plugin)
                .sorted((a, b) -> b.getPriority().compareTo(a.getPriority())).toList();
    }

    private static <T> Collection<RegisteredServiceProvider<T>> registrations(Class<T> type) {
        return Bukkit.getServicesManager().getRegistrations(type);
    }

    public static boolean register(RadiantShop plugin, String priority) {
        Class<?> type = economy();
        if (type == null) {
            return false;
        }
        ServicePriority level = ServicePriority.Highest;
        for (ServicePriority value : ServicePriority.values()) {
            if (value.name().equalsIgnoreCase(priority)) {
                level = value;
            }
        }
        try {
            provide(plugin, type, level);
            return true;
        } catch (ClassNotFoundException | LinkageError ex) {
            plugin.getLogger().warning("No se pudo registrar la economía en Vault: " + ex.getMessage());
            return false;
        }
    }

    private static <T> void provide(RadiantShop plugin, Class<T> type, ServicePriority priority) throws ClassNotFoundException {
        Object proxy = Proxy.newProxyInstance(plugin.getClass().getClassLoader(), new Class<?>[]{type}, new VaultProvider(plugin, type));
        Bukkit.getServicesManager().register(type, type.cast(proxy), plugin, priority);
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        Object[] in = args == null ? new Object[0] : args;
        return switch (method.getName()) {
            case "equals" -> proxy == in[0];
            case "hashCode" -> System.identityHashCode(proxy);
            case "toString", "getName" -> "RadiantShop";
            case "isEnabled" -> plugin.isEnabled();
            case "hasBankSupport" -> false;
            case "fractionalDigits" -> 2;
            case "format" -> Money.format(Math.max(0, Money.cents((Double) in[0])));
            case "currencyNamePlural" -> plugin.getConfig().getString("economy.name-plural", "");
            case "currencyNameSingular" -> plugin.getConfig().getString("economy.name-singular", "");
            case "hasAccount" -> known(in[0]) != null;
            case "createPlayerAccount" -> create(in[0]);
            case "getBalance" -> Money.toDouble(balance(in[0]));
            case "has" -> Money.cents(amount(in)) >= 0 && balance(in[0]) >= Money.cents(amount(in));
            case "withdrawPlayer" -> change(in[0], amount(in), false);
            case "depositPlayer" -> change(in[0], amount(in), true);
            case "getBanks" -> List.of();
            default -> method.getReturnType() == response ? response(0, 0, "NOT_IMPLEMENTED", "RadiantShop no usa bancos") : InvocationHandler.invokeDefault(proxy, method, in);
        };
    }

    /** (player, amount) or (player, world, amount). */
    private static double amount(Object[] in) {
        return (Double) in[in.length - 1];
    }

    private UUID known(Object player) {
        if (player instanceof OfflinePlayer offline) {
            return plugin.ledger().get(offline.getUniqueId()) == null ? null : offline.getUniqueId();
        }
        return player == null ? null : plugin.ledger().find(String.valueOf(player));
    }

    /** Players are known from their first join; a name nobody has used gets the account other plugins expect (NPCs, towns). */
    private Ledger.Account account(Object player) {
        UUID id = known(player);
        if (id != null) {
            return plugin.ledger().get(id);
        }
        if (player instanceof OfflinePlayer offline) {
            return plugin.ledger().open(offline.getUniqueId(), offline.getName());
        }
        String name = String.valueOf(player);
        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
        return plugin.ledger().open(cached != null ? cached.getUniqueId()
                : UUID.nameUUIDFromBytes(("RadiantShop:" + name.toLowerCase(Locale.ROOT)).getBytes(java.nio.charset.StandardCharsets.UTF_8)), name);
    }

    private boolean create(Object player) {
        boolean fresh = known(player) == null;
        account(player);
        return fresh;
    }

    private long balance(Object player) {
        UUID id = known(player);
        return id == null ? 0 : plugin.ledger().balance(id);
    }

    private Object change(Object player, double amount, boolean deposit) throws ReflectiveOperationException {
        long cents = Money.cents(amount);
        if (cents < 0 || player == null) {
            return response(0, player == null ? 0 : balance(player), "FAILURE", "Cantidad no válida");
        }
        Ledger.Account account = account(player);
        boolean done = cents == 0 || plugin.ledger().move("VAULT", caller(), account.id(), account.name(), deposit ? cents : -cents);
        return response(done ? amount : 0, account.balance(), done ? "SUCCESS" : "FAILURE", done ? "" : deposit ? "Saldo máximo alcanzado" : "Saldo insuficiente");
    }

    /** Name of the plugin that moved the money, for the audit log. */
    private String caller() {
        return StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE).walk(frames -> frames
                .map(frame -> frame.getDeclaringClass().getClassLoader())
                .filter(loader -> loader instanceof io.papermc.paper.plugin.provider.classloader.ConfiguredPluginClassLoader && loader != plugin.getClass().getClassLoader())
                .map(loader -> ((io.papermc.paper.plugin.provider.classloader.ConfiguredPluginClassLoader) loader).getConfiguration().getName())
                .filter(name -> !name.equals("Vault")).findFirst().orElse(""));
    }

    private Object response(double amount, double balance, String type, String error) throws ReflectiveOperationException {
        Object value = responseType.getMethod("valueOf", String.class).invoke(null, type);
        return response.getConstructor(double.class, double.class, responseType, String.class).newInstance(amount, balance, value, error);
    }
}
