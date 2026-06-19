package me.flancraft.flanmarket;

import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.persistence.PersistentDataType;

public class MarketEventListener implements Listener {

    private final FlanMarket plugin;

    public MarketEventListener(FlanMarket plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        plugin.getEventsManager().addPlayerToBossBar(event.getPlayer());
    }

    @EventHandler
    public void onPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player)) return;
        Player player = (Player) event.getEntity();
        
        if (event.getItem().getPersistentDataContainer().has(FlanMarket.PUMP_KEY, PersistentDataType.STRING)) {
            String influencerUuid = event.getItem().getPersistentDataContainer().get(FlanMarket.PUMP_KEY, PersistentDataType.STRING);
            if (player.getUniqueId().toString().equals(influencerUuid)) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void onChestOpen(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Block block = event.getClickedBlock();
        if (block == null || block.getType() != org.bukkit.Material.CHEST) return;

        if (block.getState() instanceof Chest) {
            Chest chest = (Chest) block.getState();
            if (chest.getPersistentDataContainer().has(FlanMarket.BEAR_CHEST_KEY, PersistentDataType.STRING)) {
                String ownerUuid = chest.getPersistentDataContainer().get(FlanMarket.BEAR_CHEST_KEY, PersistentDataType.STRING);
                Player player = event.getPlayer();
                
                if (!player.getUniqueId().toString().equals(ownerUuid)) {
                    event.setCancelled(true);
                    player.sendMessage("§c§l[!] §cEste tesoro pertenece a otro guerrero por su valentía contra el Oso.");
                    player.playSound(player.getLocation(), org.bukkit.Sound.ENTITY_VILLAGER_NO, 1.0f, 1.0f);
                }
            }
        }
    }
}
