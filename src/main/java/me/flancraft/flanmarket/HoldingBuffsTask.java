package me.flancraft.flanmarket;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.Map;
import java.util.HashMap;
import java.util.UUID;

public class HoldingBuffsTask extends BukkitRunnable {

    private final FlanMarket plugin;
    private final Map<UUID, String> lastTiers = new HashMap<>();

    public HoldingBuffsTask(FlanMarket plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            double portfolioValue = calculatePortfolioValue(player.getUniqueId().toString());
            UUID uuid = player.getUniqueId();

            String currentTier = null;
            int hasteAmp = -1;
            boolean hasLuck = false;

            if (portfolioValue >= 5000) {
                currentTier = "Tier III: Magnate";
                hasteAmp = 1;
                hasLuck = true;
            } else if (portfolioValue >= 1500) {
                currentTier = "Tier II: Inversor";
                hasteAmp = 1;
            } else if (portfolioValue >= 300) {
                currentTier = "Tier I: Accionista";
                hasteAmp = 0;
            }

            // Aplicar Buffs de forma silenciosa
            if (hasteAmp >= 0) {
                player.addPotionEffect(new PotionEffect(PotionEffectType.HASTE, 300, hasteAmp, true, false, true));
            }
            if (hasLuck) {
                player.addPotionEffect(new PotionEffect(PotionEffectType.LUCK, 300, 0, true, false, true));
            }

            // Feedback NO INTRUSIVO: Solo cuando cambia de Tier
            String lastTier = lastTiers.get(uuid);
            if (currentTier != null && !currentTier.equals(lastTier)) {
                Component msg = Component.text()
                    .append(Component.text("[BlockStreet] ", NamedTextColor.GOLD))
                    .append(Component.text("Has alcanzado el ", NamedTextColor.GRAY))
                    .append(Component.text(currentTier, NamedTextColor.YELLOW, TextDecoration.BOLD))
                    .append(Component.text(". ¡Beneficios aplicados!", NamedTextColor.GRAY))
                    .build();
                player.sendMessage(msg);
                lastTiers.put(uuid, currentTier);
            } else if (currentTier == null && lastTier != null) {
                lastTiers.remove(uuid);
            }
        }
    }

    private double calculatePortfolioValue(String uuid) {
        double total = 0.0;
        Map<String, Double> prices = plugin.getLivePrices();
        for (String mineral : prices.keySet()) {
            int shares = plugin.getShares(uuid, mineral);
            if (shares > 0) total += shares * prices.get(mineral);
        }
        return total;
    }
}
