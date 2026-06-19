package me.flancraft.flanmarket;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.flags.Flags;
import com.sk89q.worldguard.protection.regions.RegionQuery;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.*;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;

public class MarketEventsManager {

    private final FlanMarket plugin;
    private final Location arenaLocation;
    private int activeBears = 0;
    private BossBar bearBar;
    private Location lastBearLocation;
    private long lastBearDeathTime = 0;

    public MarketEventsManager(FlanMarket plugin) {
        this.plugin = plugin;
        World arenaWorld = Bukkit.getWorld("arena");
        if (arenaWorld == null) arenaWorld = Bukkit.getWorlds().get(0);
        this.arenaLocation = new Location(arenaWorld, -20.5, 64, -62.5);
        
        this.bearBar = Bukkit.createBossBar(
            LegacyComponentSerializer.legacySection().serialize(Component.text("⚠ EL OSO BAJISTA ESTÁ SUELTO ⚠", NamedTextColor.RED)),
            BarColor.RED,
            BarStyle.SOLID
        );
        this.bearBar.setVisible(false);
    }

    public void setLastBearDeathTime(long time) {
        this.lastBearDeathTime = time;
    }

    public void handlePump(Player player, String mineral, double amount, double impact) {
        Location loc = (player != null && player.isOnline()) ? player.getLocation() : arenaLocation;
        spawnPumpVisuals(loc);
        
        // Activar Aura de Influencer (1 hora)
        if (player != null) {
            plugin.getActiveInfluencers().put(player.getUniqueId(), System.currentTimeMillis() + (3600 * 1000));
        }

        Component message = Component.text()
            .append(Component.text("[BlockStreet] ", NamedTextColor.GOLD, TextDecoration.BOLD))
            .append(Component.text("¡COHETE DETECTADO! ", NamedTextColor.GREEN, TextDecoration.BOLD))
            .append(Component.text(player != null ? player.getName() : "Alguien", NamedTextColor.YELLOW))
            .append(Component.text(" ha disparado el precio de ", NamedTextColor.WHITE))
            .append(Component.text(mineral, NamedTextColor.GRAY))
            .append(Component.text(" (+" + String.format("%.1f", impact * 100) + "%). ", NamedTextColor.WHITE))
            .append(Component.text("\n¡HA EMPEZADO A LLOVER RIQUEZA! ", NamedTextColor.AQUA, TextDecoration.BOLD))
            .append(Component.text("[CLICK AQUÍ PARA IR]", NamedTextColor.LIGHT_PURPLE, TextDecoration.UNDERLINED)
                .clickEvent(ClickEvent.runCommand("/flanmarket tp-pump " + loc.getWorld().getName() + " " + loc.getBlockX() + " " + loc.getBlockY() + " " + loc.getBlockZ())))
            .build();
        
        Bukkit.broadcast(message);
        broadcastSound(Sound.ENTITY_PLAYER_LEVELUP, 1.0f);
        broadcastSound(Sound.ENTITY_ENDER_DRAGON_GROWL, 0.7f);

        Bukkit.getScheduler().runTask(plugin, () -> {
            int xpAmount = java.util.concurrent.ThreadLocalRandom.current().nextInt(100, 151);
            int diamondAmount = java.util.concurrent.ThreadLocalRandom.current().nextInt(15, 21);
            
            scatterInfluencerItems(loc, Material.EXPERIENCE_BOTTLE, xpAmount, player);
            scatterInfluencerItems(loc, Material.EMERALD, 32, player);
            scatterInfluencerItems(loc, Material.GOLD_INGOT, 64, player);
            scatterInfluencerItems(loc, Material.IRON_INGOT, 128, player);
            scatterInfluencerItems(loc, Material.DIAMOND, diamondAmount, player);
            scatterInfluencerItems(loc, Material.NETHERITE_INGOT, 5, player);
        });
    }

    private void scatterInfluencerItems(Location center, Material material, int amount, Player influencer) {
        for (int i = 0; i < amount; i++) {
            // Dispersión amplia (radio 15) y caída desde el cielo
            double offsetX = (Math.random() - 0.5) * 30;
            double offsetZ = (Math.random() - 0.5) * 30;
            double offsetY = 8 + (Math.random() * 7); // Cae desde 8-15 bloques de altura
            
            Location dropLoc = center.clone().add(offsetX, offsetY, offsetZ);
            org.bukkit.entity.Item droppedItem = center.getWorld().dropItemNaturally(dropLoc, new ItemStack(material, 1));
            
            // Soniditos al spawnear items
            if (i % 10 == 0) center.getWorld().playSound(dropLoc, Sound.ENTITY_ITEM_PICKUP, 0.5f, 2.0f);

            // Marcado anti-self-pickup
            if (influencer != null) {
                droppedItem.getPersistentDataContainer().set(FlanMarket.PUMP_KEY, org.bukkit.persistence.PersistentDataType.STRING, influencer.getUniqueId().toString());
            }
        }
    }

    private void spawnPumpVisuals(Location loc) {
        for (int i = 0; i < 5; i++) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                Location fwLoc = loc.clone().add((Math.random() - 0.5) * 10, 0, (Math.random() - 0.5) * 10);
                Firework fw = (Firework) fwLoc.getWorld().spawnEntity(fwLoc, EntityType.FIREWORK_ROCKET);
                FireworkMeta fwm = fw.getFireworkMeta();
                fwm.addEffect(FireworkEffect.builder()
                    .withColor(Color.GREEN, Color.YELLOW, Color.WHITE)
                    .withFade(Color.LIME)
                    .with(FireworkEffect.Type.BALL_LARGE)
                    .trail(true)
                    .flicker(true)
                    .build());
                fwm.setPower(1);
                fw.setFireworkMeta(fwm);
            }, i * 10L);
        }
    }

    public void handleDump(Player player, String mineral, double amount, double impact) {
        // Lógica de limitación estricta: Solo 1 oso global
        if (activeBears >= 1) {
            plugin.getLogger().info("[DUMP] Ya hay un Oso vivo. No se spawnea otro.");
            return;
        }

        Location loc = calculateSafeSpawnLocation(player);
        this.lastBearLocation = loc;
        
        loc.getWorld().strikeLightning(loc);
        broadcastSound(Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.5f);

        Component message = Component.text()
            .append(Component.text("[BlockStreet] ", NamedTextColor.GOLD, TextDecoration.BOLD))
            .append(Component.text("¡CRASH DE MERCADO! ", NamedTextColor.RED, TextDecoration.BOLD))
            .append(Component.text("El Oso Bajista ha despertado en ", NamedTextColor.WHITE))
            .append(Component.text(loc.getWorld().getName() + " (" + loc.getBlockX() + ", " + loc.getBlockZ() + ")", NamedTextColor.YELLOW))
            .append(Component.text(". ¡Escribe /boss para cazarlo!", NamedTextColor.AQUA, TextDecoration.UNDERLINED)
                .clickEvent(ClickEvent.runCommand("/boss")))
            .build();
        
        Bukkit.broadcast(message);
        updateBossBar(true);

        Bukkit.getScheduler().runTask(plugin, () -> {
            try {
                Class<?> mythicBukkitClass = Class.forName("io.lumine.mythic.bukkit.MythicBukkit");
                Method instMethod = mythicBukkitClass.getMethod("inst");
                Object mythicBukkit = instMethod.invoke(null);
                Method getMobManagerMethod = mythicBukkit.getClass().getMethod("getMobManager");
                Object mobManager = getMobManagerMethod.invoke(mythicBukkit);
                Method spawnMobMethod = mobManager.getClass().getMethod("spawnMob", String.class, Location.class);
                
                Object activeMob = spawnMobMethod.invoke(mobManager, "OsoBajista", loc);
                
                if (activeMob != null) {
                    activeBears = 1;
                    plugin.getLogger().info("[OK] OsoBajista spawneado en " + loc.toString());
                } else {
                    // Force Command Fallback
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "mm m spawn -f OsoBajista 1 " + loc.getWorld().getName() + "," + loc.getBlockX() + "," + loc.getBlockY() + "," + loc.getBlockZ());
                    activeBears = 1;
                }
            } catch (Exception e) {
                activeBears = 1;
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "mm m spawn -f OsoBajista 1 " + loc.getWorld().getName() + "," + loc.getBlockX() + "," + loc.getBlockY() + "," + loc.getBlockZ());
            }
        });
    }

    private Location calculateSafeSpawnLocation(Player player) {
        if (player != null && player.isOnline()) {
            Location pLoc = player.getLocation();
            if (isPvpEnabled(pLoc)) return pLoc;
        }
        
        // Si el jugador esta en zona safe o desconectado, lugar aleatorio en el mundo principal
        World world = Bukkit.getWorlds().get(0);
        double x = (Math.random() - 0.5) * 2000; // Radio de 1000 bloques
        double z = (Math.random() - 0.5) * 2000;
        return world.getHighestBlockAt((int)x, (int)z).getLocation().add(0, 1, 0);
    }

    private boolean isPvpEnabled(Location loc) {
        if (Bukkit.getPluginManager().getPlugin("WorldGuard") == null) return true;
        try {
            RegionQuery query = WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery();
            return query.testState(BukkitAdapter.adapt(loc), null, Flags.PVP);
        } catch (Exception e) {
            return false;
        }
    }

    public void updateBossBar(boolean visible) {
        if (visible) {
            Bukkit.getOnlinePlayers().forEach(bearBar::addPlayer);
            bearBar.setVisible(true);
        } else {
            bearBar.removeAll();
            bearBar.setVisible(false);
        }
    }

    public void addPlayerToBossBar(Player p) {
        if (activeBears > 0 && bearBar != null) {
            bearBar.addPlayer(p);
        }
    }

    public void teleportToBear(Player p) {
        boolean recentlyDead = (System.currentTimeMillis() - lastBearDeathTime) <= (5 * 60 * 1000);
        
        if (lastBearLocation != null && (activeBears > 0 || recentlyDead)) {
            // Añadir un offset seguro de 12 bloques para que no caigan encima
            double angle = Math.random() * 2 * Math.PI;
            double radius = 12.0;
            Location safeLoc = lastBearLocation.clone().add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
            safeLoc = safeLoc.getWorld().getHighestBlockAt(safeLoc).getLocation().add(0, 1, 0);
            
            p.teleport(safeLoc);
            
            if (activeBears > 0) {
                p.sendMessage(Component.text("¡Te has teletransportado cerca del epicentro! Cuidado con el Oso.", NamedTextColor.GREEN));
            } else {
                p.sendMessage(Component.text("¡Has llegado tarde al combate! Pero el cuerpo aún sigue caliente.", NamedTextColor.YELLOW));
            }
            
            p.playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1.0f, 1.0f);
        } else {
            p.sendMessage(Component.text("El Oso Bajista no ha sido localizado o su rastro ya ha desaparecido.", NamedTextColor.RED));
        }
    }

    public void killBear() {
        if (activeBears > 0) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "mm mobs kill OsoBajista");
            decreaseBearCount();
            plugin.getBearDamageMap().clear();
        }
    }

    public void decreaseBearCount() {
        activeBears = 0;
        updateBossBar(false);
    }

    public int getActiveBears() {
        return activeBears;
    }

    public void spawnBearRewardChests(Location location, double maxHealth) {
        Map<UUID, Double> damageMap = plugin.getBearDamageMap();
        if (damageMap.isEmpty()) return;

        double totalDamageDealt = damageMap.values().stream().mapToDouble(Double::doubleValue).sum();
        int chestCount = 0;

        for (Map.Entry<UUID, Double> entry : damageMap.entrySet()) {
            double participation = entry.getValue() / totalDamageDealt;
            
            // Mínimo 5% de participación (DPS + Tanking) para recibir cofre
            if (participation >= 0.05) {
                Player p = Bukkit.getPlayer(entry.getKey());
                String playerName = (p != null) ? p.getName() : "Valiente Guerrero";
                
                // Calcular ubicación circular alrededor del centro
                double angle = chestCount * (2 * Math.PI / Math.max(1, damageMap.size()));
                double radius = 3.0;
                Location chestLoc = location.clone().add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
                chestLoc = chestLoc.getWorld().getHighestBlockAt(chestLoc).getLocation().add(0, 1, 0);
                
                spawnPersonalizedChest(chestLoc, entry.getKey(), playerName);
                chestCount++;
            }
        }
        
        damageMap.clear(); // Limpiar para el próximo boss
    }

    private void spawnPersonalizedChest(Location loc, UUID ownerUuid, String ownerName) {
        loc.getBlock().setType(Material.CHEST);
        if (loc.getBlock().getState() instanceof org.bukkit.block.Chest) {
            org.bukkit.block.Chest chest = (org.bukkit.block.Chest) loc.getBlock().getState();
            chest.getPersistentDataContainer().set(FlanMarket.BEAR_CHEST_KEY, org.bukkit.persistence.PersistentDataType.STRING, ownerUuid.toString());
            chest.update();

            org.bukkit.inventory.Inventory inv = chest.getInventory();
            
            // Recompensas FIJAS DE ALTA CALIDAD (Fair Play)
            inv.addItem(new ItemStack(Material.EXPERIENCE_BOTTLE, 100));
            inv.addItem(new ItemStack(Material.EMERALD, 32));
            inv.addItem(new ItemStack(Material.GOLD_INGOT, 64));
            inv.addItem(new ItemStack(Material.IRON_INGOT, 64));
            inv.addItem(new ItemStack(Material.DIAMOND, 12));
            inv.addItem(new ItemStack(Material.NETHERITE_INGOT, 2));

            // Holograma simple usando ArmorStand
            org.bukkit.entity.ArmorStand hologram = (org.bukkit.entity.ArmorStand) loc.getWorld().spawnEntity(loc.clone().add(0.5, -0.5, 0.5), EntityType.ARMOR_STAND);
            hologram.setVisible(false);
            hologram.setGravity(false);
            hologram.setCustomNameVisible(true);
            hologram.setCustomName("§6§lTESORO DE §e" + ownerName.toUpperCase());

            // Auto-destrucción en 10 minutos
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (loc.getBlock().getType() == Material.CHEST) {
                    loc.getBlock().setType(Material.AIR);
                    hologram.remove();
                }
            }, 20L * 60 * 10);
        }
    }

    private void broadcastSound(Sound sound, float pitch) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.playSound(p.getLocation(), sound, 1.0f, pitch);
        }
    }
}
