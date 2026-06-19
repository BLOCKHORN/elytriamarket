package me.flancraft.flanmarket;

import org.bukkit.Material;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.MetadataValue;

public class MarketMobListener implements Listener {

    private final FlanMarket plugin;

    public MarketMobListener(FlanMarket plugin) {
        this.plugin = plugin;
    }

    private boolean isBear(LivingEntity entity) {
        if (entity.hasMetadata("MythicMobInternalName")) {
            for (MetadataValue value : entity.getMetadata("MythicMobInternalName")) {
                if (value.asString().equalsIgnoreCase("OsoBajista")) {
                    return true;
                }
            }
        }
        String name = entity.getCustomName();
        return name != null && name.contains("OSO BAJISTA");
    }

    @EventHandler
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        // Daño infligido al Oso (DPS)
        if (event.getEntity() instanceof LivingEntity && isBear((LivingEntity) event.getEntity())) {
            if (event.getDamager() instanceof Player) {
                Player p = (Player) event.getDamager();
                double damage = event.getFinalDamage();
                plugin.getBearDamageMap().merge(p.getUniqueId(), damage, Double::sum);
            }
        }

        // Daño recibido del Oso (Tanking)
        if (event.getDamager() instanceof LivingEntity && isBear((LivingEntity) event.getDamager())) {
            if (event.getEntity() instanceof Player) {
                Player p = (Player) event.getEntity();
                double damageReceived = event.getFinalDamage();
                // El daño recibido cuenta como participación (mitad del valor del DPS para balancear)
                plugin.getBearDamageMap().merge(p.getUniqueId(), damageReceived * 0.5, Double::sum);
            }
        }

        if (plugin.getCurrentClimate() == FlanMarket.MarketClimate.BEAR) {
            // Si un mob ataca a un jugador, +20% damage
            if (event.getDamager() instanceof LivingEntity && !(event.getDamager() instanceof Player) && event.getEntity() instanceof Player) {
                event.setDamage(event.getDamage() * 1.20);
            }
        }
    }

    @EventHandler
    public void onEntityDeath(EntityDeathEvent event) {
        if (isBear(event.getEntity())) {
            plugin.getEventsManager().setLastBearDeathTime(System.currentTimeMillis());
            plugin.getEventsManager().decreaseBearCount();
            plugin.getEventsManager().spawnBearRewardChests(event.getEntity().getLocation(), event.getEntity().getMaxHealth());
            plugin.getLogger().info("[DEBUG] Un OsoBajista ha muerto. Generando cofres de recompensa.");
            return;
        }

        // Botín de Pánico en Bear Market
        if (plugin.getCurrentClimate() == FlanMarket.MarketClimate.BEAR) {
            if (event.getEntity().getKiller() != null) {
                // 5% de probabilidad de drop extra valioso
                if (Math.random() <= 0.05) {
                    double r = Math.random();
                    Material drop = r < 0.5 ? Material.EMERALD : (r < 0.8 ? Material.GOLD_INGOT : Material.DIAMOND);
                    event.getDrops().add(new ItemStack(drop, 1));
                }
            }
        }
    }
}
