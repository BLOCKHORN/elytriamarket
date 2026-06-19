package me.flancraft.flanmarket;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameRule;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.Map;

public class MarketClimateTask extends BukkitRunnable {

    private final FlanMarket plugin;

    public MarketClimateTask(FlanMarket plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        Map<String, Double> currentPrices = plugin.getLivePrices();
        if (currentPrices.isEmpty()) return;

        double totalGrowth = 0;
        int count = 0;

        try (Connection conn = plugin.getDatabaseManager().getConnection()) {
            // Buscamos el precio de apertura más antiguo en las últimas 24h para cada activo
            String sql = "SELECT mineral_id, open_price FROM market_ohlc_data " +
                         "WHERE (mineral_id, timestamp) IN (" +
                         "  SELECT mineral_id, MIN(timestamp) " +
                         "  FROM market_ohlc_data " +
                         "  WHERE timestamp >= NOW() - INTERVAL '24 hours' " +
                         "  GROUP BY mineral_id" +
                         ")";
            
            try (PreparedStatement ps = conn.prepareStatement(sql);
                 ResultSet rs = ps.executeQuery()) {
                
                while (rs.next()) {
                    String mineral = rs.getString("mineral_id");
                    double price24hAgo = rs.getDouble("open_price");
                    Double currentPrice = currentPrices.get(mineral);
                    
                    if (currentPrice != null && price24hAgo > 0) {
                        double growth = (currentPrice - price24hAgo) / price24hAgo;
                        totalGrowth += growth;
                        count++;
                    }
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Error calculando clima de mercado desde DB: " + e.getMessage());
            // Si falla la DB, no cambiamos el clima actual para evitar saltos bruscos
            return;
        }

        if (count == 0) return;
        double averageGrowth = totalGrowth / count;

        FlanMarket.MarketClimate oldClimate = plugin.getCurrentClimate();
        FlanMarket.MarketClimate newClimate = FlanMarket.MarketClimate.NEUTRAL;

        // Umbrales de tendencia (puedes ajustarlos)
        if (averageGrowth >= 0.15) {
            newClimate = FlanMarket.MarketClimate.BULL;
        } else if (averageGrowth <= -0.10) {
            newClimate = FlanMarket.MarketClimate.BEAR;
        }

        if (oldClimate != newClimate) {
            final FlanMarket.MarketClimate finalNew = newClimate;
            plugin.setCurrentClimate(newClimate);
            Bukkit.getScheduler().runTask(plugin, () -> updateGlobalClimate(finalNew, averageGrowth));
        }
    }

    private void updateGlobalClimate(FlanMarket.MarketClimate climate, double growth) {
        int tickSpeed = 3;
        Component announcement;

        switch (climate) {
            case BULL:
                tickSpeed = 9; // 3x aceleracion
                double multiplier = growth >= 0.50 ? 2.0 : (growth >= 0.30 ? 1.5 : 1.25);
                
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "axboosteradmin activateserver experience " + multiplier + " 1h");
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "axboosteradmin activateserver drop " + multiplier + " 1h");

                announcement = Component.text()
                    .append(Component.text("[BlockStreet] ", NamedTextColor.GOLD, TextDecoration.BOLD))
                    .append(Component.text("¡ESTADO DE BULL MARKET! ", NamedTextColor.GREEN, TextDecoration.BOLD))
                    .append(Component.text("Crecimiento 24h del +" + String.format("%.0f", growth * 100) + "%. ", NamedTextColor.WHITE))
                    .append(Component.text("¡CULTIVOS Y BOOSTERS x" + multiplier + "!", NamedTextColor.YELLOW, TextDecoration.BOLD))
                    .build();
                break;

            case BEAR:
                tickSpeed = 1; // Recesion de cultivos
                announcement = Component.text()
                    .append(Component.text("[BlockStreet] ", NamedTextColor.GOLD, TextDecoration.BOLD))
                    .append(Component.text("¡ESTADO DE BEAR MARKET! ", NamedTextColor.RED, TextDecoration.BOLD))
                    .append(Component.text("Caída 24h del " + String.format("%.0f", growth * 100) + "%. ", NamedTextColor.WHITE))
                    .append(Component.text("¡PELIGRO: MOBS MÁS FUERTES PERO CON BOTÍN DE PÁNICO!", NamedTextColor.AQUA, TextDecoration.BOLD))
                    .build();
                break;

            default:
                tickSpeed = 3;
                announcement = Component.text()
                    .append(Component.text("[BlockStreet] ", NamedTextColor.GOLD, TextDecoration.BOLD))
                    .append(Component.text("El clima de mercado ha vuelto a la ", NamedTextColor.WHITE))
                    .append(Component.text("ESTABILIDAD", NamedTextColor.GRAY, TextDecoration.BOLD))
                    .build();
                break;
        }

        // Aplicar Gamerule globalmente
        final int finalTickSpeed = tickSpeed;
        Bukkit.getWorlds().forEach(w -> w.setGameRule(GameRule.RANDOM_TICK_SPEED, finalTickSpeed));
        
        Bukkit.broadcast(announcement);
        for (Player p : Bukkit.getOnlinePlayers()) {
            Sound sound = climate == FlanMarket.MarketClimate.BULL ? Sound.UI_TOAST_CHALLENGE_COMPLETE : 
                         (climate == FlanMarket.MarketClimate.BEAR ? Sound.ENTITY_WITHER_SPAWN : Sound.UI_BUTTON_CLICK);
            p.playSound(p.getLocation(), sound, 1.0f, 1.0f);
        }
    }
}
