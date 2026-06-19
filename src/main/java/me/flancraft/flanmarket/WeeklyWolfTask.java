package me.flancraft.flanmarket;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.scheduler.BukkitRunnable;
import su.nightexpress.coinsengine.api.CoinsEngineAPI;
import su.nightexpress.coinsengine.api.currency.Currency;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.util.UUID;

public class WeeklyWolfTask extends BukkitRunnable {

    private final FlanMarket plugin;
    private String currentWolfUuid = null;

    public WeeklyWolfTask(FlanMarket plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        LocalDateTime now = LocalDateTime.now();
        
        // Verificar si es Domingo a las 20:00 (Hora Española)
        if (now.getDayOfWeek() == DayOfWeek.SUNDAY && now.getHour() == 20 && now.getMinute() == 0) {
            determineAndRewardWolf();
        }
    }

    private void determineAndRewardWolf() {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try (Connection conn = plugin.getDatabaseManager().getConnection()) {
                
                // 1. Encontrar al Top Trader de los últimos 7 días
                String topTraderQuery = "SELECT uuid, player_name, SUM(CASE WHEN transaction_type = 'SELL' THEN total_coins_exchanged ELSE 0 END) - " +
                                       "SUM(CASE WHEN transaction_type = 'BUY' THEN total_coins_exchanged ELSE 0 END) AS net_profit " +
                                       "FROM market_transactions_ledger " +
                                       "WHERE timestamp >= NOW() - INTERVAL '7 days' " +
                                       "GROUP BY uuid, player_name " +
                                       "ORDER BY net_profit DESC LIMIT 1";
                
                String winnerUuid = null;
                String winnerName = "Nadie";
                double profit = 0;

                try (PreparedStatement ps = conn.prepareStatement(topTraderQuery);
                     ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        winnerUuid = rs.getString("uuid");
                        winnerName = rs.getString("player_name");
                        profit = rs.getDouble("net_profit");
                    }
                }

                if (winnerUuid == null || profit <= 0) return;

                // 2. Calcular el 50% de las Fees de la semana
                double totalFees = 0;
                try (PreparedStatement psFees = conn.prepareStatement("SELECT SUM(fee_paid) FROM market_transactions_ledger WHERE timestamp >= NOW() - INTERVAL '7 days'")) {
                    ResultSet rsFees = psFees.executeQuery();
                    if (rsFees.next()) totalFees = rsFees.getDouble(1);
                }

                double reward = totalFees * 0.5;
                this.currentWolfUuid = winnerUuid;

                // 3. Entregar premio y anunciar
                final String finalWinnerUuid = winnerUuid;
                final String finalWinnerName = winnerName;
                final double finalReward = reward;
                final double finalProfit = profit;

                Bukkit.getScheduler().runTask(plugin, () -> {
                    OfflinePlayer op = Bukkit.getOfflinePlayer(UUID.fromString(finalWinnerUuid));
                    Currency c = CoinsEngineAPI.getCurrency("coins");
                    if (c != null) {
                        CoinsEngineAPI.addBalance(op.getUniqueId(), c, finalReward);
                    }

                    // Anuncio Épico
                    Component announcement = Component.text()
                        .append(Component.text("\n[BlockStreet] ", NamedTextColor.GOLD, TextDecoration.BOLD))
                        .append(Component.text("¡HABEMUS LOBO! ", NamedTextColor.DARK_PURPLE, TextDecoration.BOLD))
                        .append(Component.text("\n" + finalWinnerName, NamedTextColor.YELLOW, TextDecoration.BOLD))
                        .append(Component.text(" ha sido el tiburón de la semana con un profit de ", NamedTextColor.WHITE))
                        .append(Component.text(String.format("%.0f", finalProfit) + " ⛃", NamedTextColor.GREEN))
                        .append(Component.text("\nSe lleva el 50% de las comisiones globales: ", NamedTextColor.WHITE))
                        .append(Component.text("+" + String.format("%.0f", finalReward) + " ⛃", NamedTextColor.GOLD, TextDecoration.BOLD))
                        .append(Component.text("\n¡Luce su TAG con orgullo hasta el próximo domingo!", NamedTextColor.LIGHT_PURPLE))
                        .build();

                    Bukkit.broadcast(announcement);
                    for (org.bukkit.entity.Player p : Bukkit.getOnlinePlayers()) {
                        p.playSound(p.getLocation(), Sound.ENTITY_WOLF_HOWL, 1.0f, 1.0f);
                        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 1.0f);
                    }
                });

            } catch (Exception e) {
                e.printStackTrace();
            }
        });
    }

    public String getCurrentWolfUuid() {
        return currentWolfUuid;
    }
}
