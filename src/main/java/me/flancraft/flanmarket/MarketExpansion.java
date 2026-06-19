package me.flancraft.flanmarket;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import java.util.Map;
import java.util.UUID;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

public class MarketExpansion extends PlaceholderExpansion {

    private final FlanMarket plugin;

    public MarketExpansion(FlanMarket plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "flanmarket";
    }

    @Override
    public String getAuthor() {
        return "Flancraft";
    }

    @Override
    public String getVersion() {
        return "1.1";
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        if (params.startsWith("price_")) {
            String mineral = params.replace("price_", "");
            Double price = plugin.getLivePrices().get(mineral);
            if (price == null) return "Cargando...";
            return String.format("%.2f", price);
        }

        if (params.startsWith("trend_")) {
            String mineral = params.replace("trend_", "");
            String trend = plugin.getLiveTrends().get(mineral);
            if (trend == null) return "&7-";
            if (trend.equals("UP")) return "&a^";
            if (trend.equals("DOWN")) return "&cv";
            return "&e>";
        }

        if (params.startsWith("percent_")) {
            String mineral = params.replace("percent_", "");
            Double percent = plugin.getLivePercents().get(mineral);
            if (percent == null) return "&70.0%";
            String color = percent >= 0 ? "&a+" : "&c";
            return color + String.format("%.1f", percent * 100) + "%";
        }

        if (params.startsWith("shares_")) {
            if (player == null || player.getUniqueId() == null) return "0";
            String mineral = params.replace("shares_", "");
            int shares = plugin.getShares(player.getUniqueId().toString(), mineral);
            return String.valueOf(shares);
        }

        if (params.equals("portfolio_value")) {
            if (player == null || player.getUniqueId() == null) return "0.00";
            return String.format("%.2f", getPlayerPortfolioValue(player.getUniqueId()));
        }

        if (params.equals("tier_name")) {
            if (player == null) return "Ciudadano";
            double val = getPlayerPortfolioValue(player.getUniqueId());
            if (val >= 5000) return "&#FBBF24&lMagnate";
            if (val >= 1500) return "&#E5E7EB&lInversor";
            if (val >= 300) return "&#D1D5DBAccionista";
            return "&7Ciudadano";
        }

        if (params.equals("tier_benefits")) {
            if (player == null) return "&7Ninguno";
            double val = getPlayerPortfolioValue(player.getUniqueId());
            if (val >= 5000) return "&aHaste II + Luck";
            if (val >= 1500) return "&aHaste II";
            if (val >= 300) return "&aHaste I";
            return "&7Ninguno";
        }

        if (params.equals("climate")) {
            FlanMarket.MarketClimate c = plugin.getCurrentClimate();
            if (c == FlanMarket.MarketClimate.BULL) return "&a&lBULL MARKET 🚀";
            if (c == FlanMarket.MarketClimate.BEAR) return "&c&lBEAR MARKET 📉";
            return "&e&lNEUTRAL ⚖";
        }

        if (params.equals("boss_status")) {
            return plugin.getEventsManager().getActiveBears() > 0 ? "&c&lACTIVO ⚠" : "&aTRANQUILO ✅";
        }

        if (params.equals("influencer_name")) {
            long now = System.currentTimeMillis();
            for (Map.Entry<UUID, Long> entry : plugin.getActiveInfluencers().entrySet()) {
                if (entry.getValue() > now) {
                    Player p = Bukkit.getPlayer(entry.getKey());
                    if (p != null) return p.getName();
                }
            }
            return "Nadie";
        }

        if (params.startsWith("top_name_")) {
            try {
                int pos = Integer.parseInt(params.replace("top_name_", "")) - 1;
                if (pos >= 0 && pos < plugin.getTopInvestors().size()) {
                    return plugin.getTopInvestors().get(pos).name;
                }
            } catch (NumberFormatException ignored) {}
            return "Nadie";
        }

        if (params.startsWith("top_value_")) {
            try {
                int pos = Integer.parseInt(params.replace("top_value_", "")) - 1;
                if (pos >= 0 && pos < plugin.getTopInvestors().size()) {
                    return String.format("%.2f", plugin.getTopInvestors().get(pos).value);
                }
            } catch (NumberFormatException ignored) {}
            return "0.00";
        }

        if (params.equals("time_left")) {
            long left = plugin.getNextMarketUpdate() - System.currentTimeMillis();
            if (left <= 0) return "&c00:00";
            long m = (left / 1000) / 60;
            long s = (left / 1000) % 60;
            String timeStr = String.format("%02d:%02d", m, s);
            return m == 0 ? "&#FF5555" + timeStr : "&#FBBF24" + timeStr;
        }

        if (params.equals("is_wolf")) {
            if (player == null) return "";
            String wolfUuid = plugin.getWolfTask().getCurrentWolfUuid();
            if (wolfUuid != null && wolfUuid.equals(player.getUniqueId().toString())) {
                return "&8[&6&lLobo&8]";
            }
            return "";
        }

        if (params.equals("airdrop_pot")) {
            try (Connection conn = plugin.getDatabaseManager().getConnection();
                 PreparedStatement ps = conn.prepareStatement("SELECT current_pot FROM market_airdrop_pot WHERE id = 1");
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return String.format("%.0f", rs.getDouble("current_pot"));
            } catch (Exception e) {}
            return "0";
        }

        if (params.equals("airdrop_winner")) {
            try (Connection conn = plugin.getDatabaseManager().getConnection();
                 PreparedStatement ps = conn.prepareStatement("SELECT last_winner_name FROM market_airdrop_pot WHERE id = 1");
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String w = rs.getString("last_winner_name");
                    return w != null ? w : "Nadie";
                }
            } catch (Exception e) {}
            return "Nadie";
        }

        return null;
    }

    private double getPlayerPortfolioValue(UUID uuid) {
        double total = 0.0;
        Map<String, Double> prices = plugin.getLivePrices();
        for (String min : prices.keySet()) {
            int count = plugin.getShares(uuid.toString(), min);
            if (count > 0) {
                Double currentPrice = prices.get(min);
                if (currentPrice != null) {
                    total += (count * currentPrice);
                }
            }
        }
        return total;
    }
}