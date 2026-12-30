package dev.privalo.shop.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.configuration.Configuration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Asynchronous update checker (GitHub Releases or SpigotMC through Spiget) with a 5 s timeout. Every value of
 * config.yml → update-checker falls back to the jar default when it is missing or invalid (also after a reload),
 * every check clears the previous notice first, and network errors or HTTP 404 (no releases yet) are ignored
 * silently (FINE log only).
 */
public final class UpdateChecker implements Listener {

    private static final Duration TIMEOUT = Duration.ofSeconds(5);
    private static final Pattern REPO = Pattern.compile("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+");
    private static final Pattern AUTHOR = Pattern.compile("authors/(?:[^/]*\\.)?(\\d+)/?");

    /** What the last successful check found. */
    public record Result(String installed, String latest, String url, String source) {
    }

    private final RadiantPlugin plugin;
    private final AtomicInteger generation = new AtomicInteger();
    private volatile Result available;

    public UpdateChecker(RadiantPlugin plugin) {
        this.plugin = plugin;
    }

    /** Update found by the last check, or null when up to date / unknown / disabled. */
    public Result available() {
        return available;
    }

    /** Jar default of a key (config.yml shipped inside the plugin). */
    private String jarDefault(String path, String fallback) {
        Configuration defaults = plugin.getConfig().getDefaults();
        String value = defaults == null ? null : defaults.getString(path);
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    /** config.yml value; missing, blank or rejected by {@code valid} → jar default. */
    private String setting(String path, String fallback, Pattern valid) {
        String value = plugin.getConfig().getString(path);
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.isEmpty() || (valid != null && !valid.matcher(trimmed).find())) {
            if (!trimmed.isEmpty()) {
                plugin.getLogger().fine("update-checker: '" + path + "' inválido ('" + trimmed + "'); se usa el valor del .jar.");
            }
            return jarDefault(path, fallback);
        }
        return trimmed;
    }

    private boolean flag(String path) {
        return plugin.getConfig().getBoolean(path);
    }

    /** Starts a new asynchronous check (on enable and on /shop admin reload); clears any previous notice first. */
    public void check() {
        int run = generation.incrementAndGet();
        available = null;
        if (!flag("update-checker.enabled")) {
            return;
        }
        String source = setting("update-checker.source", "github", null).toLowerCase(Locale.ROOT);
        if (!source.equals("github") && !source.equals("spigot")) {
            plugin.getLogger().fine("update-checker: source '" + source + "' desconocida; se usa el valor del .jar.");
            source = jarDefault("update-checker.source", "github").toLowerCase(Locale.ROOT);
        }
        String installed = plugin.getPluginMeta().getVersion();
        String userAgent = "RadiantShop/" + installed + " (update-checker)";
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();

        CompletableFuture<Result> future = source.equals("spigot")
                ? spigot(client, installed, userAgent)
                : github(client, installed, userAgent);
        future.whenComplete((result, error) -> {
            if (run != generation.get()) {
                return;
            }
            if (error != null || result == null) {
                plugin.getLogger().fine("update-checker: no se pudo comprobar ("
                        + (error == null ? "respuesta sin versión" : rootMessage(error)) + ").");
                return;
            }
            if (!Versions.isNewer(result.latest(), installed)) {
                plugin.getLogger().fine("update-checker: RadiantShop " + installed + " está al día (última: " + result.latest() + ").");
                return;
            }
            available = result;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (run == generation.get()) {
                    announce(result);
                }
            });
        });
    }

    private CompletableFuture<Result> github(HttpClient client, String installed, String userAgent) {
        String repo = setting("update-checker.github-repo", "TTVPrivalo21/RadiantShop", Pattern.compile("^" + REPO.pattern() + "$"));
        URI api = URI.create("https://api.github.com/repos/" + repo + "/releases/latest");
        String fallback = "https://github.com/" + repo + "/releases/latest";
        return fetch(client, api, userAgent, "application/vnd.github+json").thenApply(json -> {
            String tag = string(json, "tag_name");
            String url = string(json, "html_url");
            return tag == null ? null : new Result(installed, Versions.normalize(tag),
                    url != null && url.startsWith("https://") ? url : fallback, "GitHub");
        });
    }

    private CompletableFuture<Result> spigot(HttpClient client, String installed, String userAgent) {
        int id = plugin.getConfig().getInt("update-checker.spigot-resource-id");
        if (id < 0) {
            id = 0;
        }
        CompletableFuture<Integer> resourceId;
        if (id > 0) {
            resourceId = CompletableFuture.completedFuture(id);
        } else {
            // No resource id yet: the resource is looked up by name among the author's resources (Spiget).
            String authorUrl = setting("update-checker.spigot-author-url",
                    "https://www.spigotmc.org/resources/authors/thekillerv2.1619961/", AUTHOR);
            int author = authorId(authorUrl);
            URI list = URI.create("https://api.spiget.org/v2/authors/" + author + "/resources?size=100&fields=id,name");
            resourceId = fetch(client, list, userAgent, "application/json").thenApply(UpdateChecker::findOwnResource);
        }
        return resourceId.thenCompose(resource -> {
            if (resource == null || resource <= 0) {
                return CompletableFuture.completedFuture(null);
            }
            URI api = URI.create("https://api.spiget.org/v2/resources/" + resource + "/versions/latest");
            String download = "https://www.spigotmc.org/resources/" + resource + "/";
            return fetch(client, api, userAgent, "application/json").thenApply(json -> {
                String name = string(json, "name");
                return name == null ? null : new Result(installed, Versions.normalize(name), download, "SpigotMC");
            });
        });
    }

    /** GET with timeout + User-Agent; completes exceptionally for any non-200 answer (404 = no releases yet). */
    private static CompletableFuture<JsonElement> fetch(HttpClient client, URI uri, String userAgent, String accept) {
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(TIMEOUT)
                .header("User-Agent", userAgent)
                .header("Accept", accept)
                .GET()
                .build();
        return client.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .orTimeout(TIMEOUT.toSeconds() * 2, TimeUnit.SECONDS)
                .thenApply(response -> {
                    if (response.statusCode() != 200) {
                        throw new IllegalStateException("HTTP " + response.statusCode());
                    }
                    return JsonParser.parseString(response.body());
                });
    }

    /** "https://www.spigotmc.org/resources/authors/name.1619961/" → 1619961 (0 when not found). */
    static int authorId(String url) {
        Matcher matcher = AUTHOR.matcher(url == null ? "" : url);
        if (!matcher.find()) {
            return 0;
        }
        try {
            return Integer.parseInt(matcher.group(1));
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    /** Id of the resource named like this plugin in a Spiget resource list, or null. */
    private static Integer findOwnResource(JsonElement json) {
        if (json == null || !json.isJsonArray()) {
            return null;
        }
        for (JsonElement element : json.getAsJsonArray()) {
            String name = string(element, "name");
            String id = string(element, "id");
            if (name != null && id != null && name.toLowerCase(Locale.ROOT).replace(" ", "").contains("radiantshop")) {
                try {
                    return Integer.parseInt(id);
                } catch (NumberFormatException ex) {
                    return null;
                }
            }
        }
        return null;
    }

    private static String string(JsonElement json, String key) {
        if (json == null || !json.isJsonObject()) {
            return null;
        }
        JsonObject object = json.getAsJsonObject();
        JsonElement value = object.get(key);
        if (value == null || value.isJsonNull() || !value.isJsonPrimitive()) {
            return null;
        }
        String text = value.getAsString().trim();
        return text.isEmpty() ? null : text;
    }

    private static String rootMessage(Throwable error) {
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String message = root.getMessage();
        return root.getClass().getSimpleName() + (message == null ? "" : ": " + message);
    }

    private void announce(Result result) {
        if (!plugin.isEnabled()) {
            return;
        }
        plugin.getLogger().warning("============================================================");
        plugin.getLogger().warning(" ¡Hay una nueva versión de RadiantShop disponible! (" + result.source() + ")");
        plugin.getLogger().warning("   Versión instalada : " + result.installed());
        plugin.getLogger().warning("   Nueva versión     : " + result.latest());
        plugin.getLogger().warning("   Descarga          : " + result.url());
        plugin.getLogger().warning("============================================================");
        if (flag("update-checker.notify-admins-on-join")) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                notify(player, result);
            }
        }
    }

    private void notify(Player player, Result result) {
        if (!player.hasPermission("radiantshop.admin")) {
            return;
        }
        plugin.msg().send(player, "update-available", "installed", result.installed(), "latest", result.latest(),
                "url", result.url(), "source", result.source());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Result result = available;
        if (result == null || !flag("update-checker.enabled") || !flag("update-checker.notify-admins-on-join")) {
            return;
        }
        Player player = event.getPlayer();
        if (!player.hasPermission("radiantshop.admin")) {
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline() && available == result) {
                notify(player, result);
            }
        }, 60L);
    }
}
