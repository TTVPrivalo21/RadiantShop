package dev.privalo.shop.core;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.block.Block;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.EntityType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/**
 * Spawners sold by the shop. Minecraft ignores the mob of a spawner item placed by a normal player, so it is set here; the
 * block remembers the item it came from, to give the same one back with silk touch. Any other spawner is left alone.
 */
public final class Spawners implements Listener {

    /** Mob of a spawner item sold by the shop. */
    static final NamespacedKey TYPE = new NamespacedKey("radiantshop", "spawner");
    /** The item itself, kept in the placed block. */
    private static final NamespacedKey ITEM = new NamespacedKey("radiantshop", "spawner_item");

    private final RadiantPlugin plugin;

    public Spawners(RadiantPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        ItemStack item = event.getItemInHand();
        if (event.getBlockPlaced().getType() != Material.SPAWNER || !item.hasItemMeta()) {
            return;
        }
        String id = item.getItemMeta().getPersistentDataContainer().get(TYPE, PersistentDataType.STRING);
        NamespacedKey key = id == null ? null : NamespacedKey.fromString(id);
        EntityType type = key == null ? null : Registry.ENTITY_TYPE.get(key);
        if (type == null) {
            return;
        }
        Block block = event.getBlockPlaced();
        byte[] saved = item.asQuantity(1).serializeAsBytes();
        // After the server has finished placing it, or its own data would overwrite this.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (block.getState() instanceof CreatureSpawner spawner) {
                spawner.setSpawnedType(type);
                spawner.getPersistentDataContainer().set(ITEM, PersistentDataType.BYTE_ARRAY, saved);
                spawner.update(true, false);
            }
        });
    }

    private static byte[] sold(Block block) {
        return block.getType() == Material.SPAWNER && block.getState() instanceof CreatureSpawner spawner
                ? spawner.getPersistentDataContainer().get(ITEM, PersistentDataType.BYTE_ARRAY) : null;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        byte[] item = sold(event.getBlock());
        if (item == null) {
            return;
        }
        // It was bought: breaking it must not give experience over and over.
        event.setExpToDrop(0);
        if (plugin.getConfig().getBoolean("shop.spawners.silk-touch", true) && event.isDropItems()
                && event.getPlayer().getGameMode() != org.bukkit.GameMode.CREATIVE
                && event.getPlayer().getInventory().getItemInMainHand().containsEnchantment(Enchantment.SILK_TOUCH)) {
            event.getBlock().getWorld().dropItemNaturally(event.getBlock().getLocation(), ItemStack.deserializeBytes(item));
        }
    }

    /** A cheap spawner plus an egg would be an expensive one. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEgg(PlayerInteractEvent event) {
        if (event.getAction() == Action.RIGHT_CLICK_BLOCK && event.getItem() != null && event.getClickedBlock() != null
                && event.getItem().getType().name().endsWith("_SPAWN_EGG") && !plugin.getConfig().getBoolean("shop.spawners.change-with-eggs", false)
                && sold(event.getClickedBlock()) != null) {
            event.setCancelled(true);
        }
    }
}
