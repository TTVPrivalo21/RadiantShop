package dev.privalo.shop.core;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** Asks a player to type a value in the chat (60 s; "cancel" / "cancelar" aborts). The message is never broadcast. */
public final class ChatInput implements Listener {

    private record Request(Consumer<String> answer, Runnable cancelled) {
    }

    private final RadiantPlugin plugin;
    private final Map<UUID, Request> pending = new ConcurrentHashMap<>();

    ChatInput(RadiantPlugin plugin) {
        this.plugin = plugin;
    }

    /** {@code prompt} is an already formatted MiniMessage text. */
    public void ask(Player player, String prompt, Consumer<String> answer, Runnable cancelled) {
        Request request = new Request(answer, cancelled);
        pending.put(player.getUniqueId(), request);
        player.closeInventory();
        plugin.msg().send(player, "input", "prompt", prompt);
        plugin.later(1200, () -> {
            if (pending.remove(player.getUniqueId(), request) && player.isOnline()) {
                plugin.msg().send(player, "input-timeout");
            }
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent event) {
        Request request = pending.remove(event.getPlayer().getUniqueId());
        if (request == null) {
            return;
        }
        event.setCancelled(true);
        String text = PlainTextComponentSerializer.plainText().serialize(event.originalMessage()).trim();
        plugin.sync(() -> {
            if (!event.getPlayer().isOnline()) {
                return;
            }
            if (text.equalsIgnoreCase("cancel") || text.equalsIgnoreCase("cancelar")) {
                plugin.msg().send(event.getPlayer(), "input-cancelled");
                if (request.cancelled() != null) {
                    request.cancelled().run();
                }
            } else {
                request.answer().accept(text);
            }
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        pending.remove(event.getPlayer().getUniqueId());
    }
}
