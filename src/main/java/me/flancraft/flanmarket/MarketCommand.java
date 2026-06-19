package me.flancraft.flanmarket;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import su.nightexpress.coinsengine.api.CoinsEngineAPI;
import su.nightexpress.coinsengine.api.currency.Currency;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class MarketCommand implements CommandExecutor {

    private final FlanMarket plugin;
    private final Map<UUID, Long> cooldowns = new ConcurrentHashMap<>();

    public MarketCommand(FlanMarket plugin) { this.plugin = plugin; }

    private double obtenerSaldoEnVivo(OfflinePlayer player) {
        Currency c = CoinsEngineAPI.getCurrency("coins");
        return c == null ? 0.0 : CoinsEngineAPI.getBalance(player.getUniqueId(), c);
    }

    private boolean retirarSaldoEnVivo(OfflinePlayer player, double cantidad) {
        Currency c = CoinsEngineAPI.getCurrency("coins");
        if (c != null && CoinsEngineAPI.getBalance(player.getUniqueId(), c) >= cantidad) {
            CoinsEngineAPI.removeBalance(player.getUniqueId(), c, cantidad); return true;
        }
        return false;
    }

    private void darSaldoEnVivo(OfflinePlayer player, double cantidad) {
        Currency c = CoinsEngineAPI.getCurrency("coins");
        if (c != null) CoinsEngineAPI.addBalance(player.getUniqueId(), c, cantidad);
    }

    private void actualizarSaldoEspejoBD(OfflinePlayer op) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            String serverName = plugin.getConfig().getString("server.name", "survival");
            double saldoReal = obtenerSaldoEnVivo(op);
            try (Connection conn = plugin.getDatabaseManager().getConnection();
                 PreparedStatement ps = conn.prepareStatement("UPDATE monedas_actuales SET coins = ?, ultima_sync = NOW() WHERE uuid = ? AND servidor = ?")) {
                ps.setDouble(1, saldoReal); ps.setString(2, op.getUniqueId().toString()); ps.setString(3, serverName); ps.executeUpdate();
            } catch (Exception e) {
                e.printStackTrace();
            }
        });
    }

    private void broadcastConSonido(String msg, Sound sonido) {
        Component component = LegacyComponentSerializer.legacySection().deserialize(msg);
        Bukkit.broadcast(component);
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.playSound(p.getLocation(), sonido, 1.0f, 1.0f);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length > 4 && args[0].equalsIgnoreCase("tp-pump")) {
            if (!(sender instanceof Player)) return true;
            Player p = (Player) sender;
            try {
                org.bukkit.World w = Bukkit.getWorld(args[1]);
                if (w == null) return true;
                double x = Double.parseDouble(args[2]);
                double y = Double.parseDouble(args[3]);
                double z = Double.parseDouble(args[4]);
                
                // Añadir un offset seguro de 8 bloques para evitar lag de carga
                double angle = Math.random() * 2 * Math.PI;
                double radius = 8.0;
                org.bukkit.Location safeLoc = new org.bukkit.Location(w, x + Math.cos(angle) * radius, y, z + Math.sin(angle) * radius);
                safeLoc = safeLoc.getWorld().getHighestBlockAt(safeLoc).getLocation().add(0, 1, 0);
                
                p.teleport(safeLoc);
                p.sendMessage(Component.text("¡Te has teletransportado cerca de la lluvia de riqueza!", net.kyori.adventure.text.format.NamedTextColor.GREEN));
                p.playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1.0f, 1.0f);
            } catch (Exception ignored) {}
            return true;
        }

        if (args.length > 1 && args[0].equalsIgnoreCase("oso") && args[1].equalsIgnoreCase("tp")) {
            if (!(sender instanceof Player)) return true;
            plugin.getEventsManager().teleportToBear((Player) sender);
            return true;
        }

        if (args.length > 0 && args[0].equalsIgnoreCase("freeze")) {
// ... rest of code
            if (sender.hasPermission("flanmarket.admin")) {
                plugin.setFrozen(!plugin.isFrozen());
                broadcastConSonido(plugin.isFrozen() ? "§c§l[!] §cEl mercado ha sido congelado." : "§a§l[!] §aEl mercado ha reabierto.", Sound.BLOCK_ANVIL_LAND);
            }
            return true;
        }

        if (args.length >= 1 && args[0].equalsIgnoreCase("burn")) {
            if (!(sender instanceof Player)) return true;
            Player player = (Player) sender;
            String uuidStr = player.getUniqueId().toString();
            String mineral = (args.length >= 2) ? args[1].toUpperCase() : "NETHERITE_INGOT";

            if (!mineral.equals("NETHERITE_INGOT")) {
                player.sendMessage(LegacyComponentSerializer.legacySection().deserialize("§c§l[!] §cSolo se puede quemar NETHERITE_INGOT."));
                return true;
            }

            if (plugin.isFrozen() || !plugin.lockUser(uuidStr)) return true;

            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                boolean isLinked = false;
                try (Connection conn = plugin.getDatabaseManager().getConnection();
                     PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM usuarios WHERE uuid = CAST(? AS uuid)")) {
                    ps.setString(1, uuidStr);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) isLinked = true;
                    }
                } catch (Exception e) { e.printStackTrace(); }

                if (!isLinked) {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        player.sendMessage(LegacyComponentSerializer.legacySection().deserialize("§c§l[!] §cPrimero debes vincular tu cuenta para recibir Flanite."));
                        player.sendMessage(LegacyComponentSerializer.legacySection().deserialize("§e§l[TIP] §fUsa §6/vincular §fpara registrarte al instante."));
                        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1.0f, 0.5f);
                        plugin.unlockUser(uuidStr);
                    });
                    return;
                }

                Bukkit.getScheduler().runTask(plugin, () -> {
                    try {
                        if (plugin.getShares(uuidStr, "NETHERITE_INGOT") >= 1) {
                            double currentPrice = plugin.getLivePrices().getOrDefault("NETHERITE_INGOT", 350.0);
                            long reward = Math.round(currentPrice / 4.0);
                            plugin.removeShares(uuidStr, "NETHERITE_INGOT", 1);
                            plugin.burnNetheriteAsync(uuidStr, player.getName(), 1);
                            
                            String chat = "§8[§6§lBlockStreet§8] §4§l[QUEMA] §f¡§e" + player.getName() + " §fsacrificó NETHERITE! La oferta global baja y obtiene Flanite.";
                            String web = "¡" + player.getName() + " ha quemado Netherite en la forja reduciendo la oferta de mercado!";
                            plugin.broadcastGlobalMarketEvent("INFO", "NETHERITE_INGOT", chat, web, Sound.ENTITY_GENERIC_BURN, 1.0f);
                            
                            player.playSound(player.getLocation(), Sound.ITEM_TOTEM_USE, 1.0f, 1.0f);
                            player.sendMessage(LegacyComponentSerializer.legacySection().deserialize("§a¡Has recibido +" + reward + " de Flanite en la web!"));
                        } else {
                            player.sendMessage(LegacyComponentSerializer.legacySection().deserialize("§cNo tienes acciones de Netherite para quemar."));
                        }
                    } finally { plugin.unlockUser(uuidStr); }
                });
            });
            return true;
        }

        if (args.length >= 4 && (args[0].equalsIgnoreCase("buy") || args[0].equalsIgnoreCase("sell"))) {
            if (plugin.isFrozen()) return true;
            Player target = Bukkit.getPlayer(args[1]);
            if (target == null) return true;
            long now = System.currentTimeMillis();
            if (cooldowns.containsKey(target.getUniqueId()) && (now - cooldowns.get(target.getUniqueId())) < 1000) return true;
            cooldowns.put(target.getUniqueId(), now);
            String mineral = args[2].toUpperCase();
            if (!plugin.getLivePrices().containsKey(mineral)) return true;
            int amount;
            try { amount = Integer.parseInt(args[3]); } catch (Exception e) { return true; }
            String uuidStr = target.getUniqueId().toString();
            if (!plugin.lockUser(uuidStr)) return true;

            try {
                synchronized (mineral.intern()) {
                    FlanMarket.TradeExecution tr = plugin.executeAMMTrade(mineral, args[0].toUpperCase(), amount);
                    if (!tr.success) {
                        target.sendMessage(LegacyComponentSerializer.legacySection().deserialize("§cFalta de liquidez en la pool."));
                        target.playSound(target.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1.0f, 0.5f);
                        return true;
                    }

                    if (args[0].equalsIgnoreCase("buy")) {
                        if (obtenerSaldoEnVivo(target) < tr.finalAmount || !retirarSaldoEnVivo(target, tr.finalAmount)) {
                            target.playSound(target.getLocation(), Sound.ENTITY_VILLAGER_NO, 1.0f, 1.0f); return true;
                        }
                        plugin.addShares(uuidStr, mineral, amount, tr.executionPrice);
                        plugin.logTransactionAsync(uuidStr, target.getName(), mineral, "BUY", amount, tr.executionPrice, tr.fee, tr.finalAmount);
                        actualizarSaldoEspejoBD(target);
                        
                        // EVENTO PUMP
                        if (tr.priceImpact >= 0.05 && tr.finalAmount >= 1000.0) {
                            plugin.getEventsManager().handlePump(target, mineral, tr.finalAmount, tr.priceImpact);
                        } else if (tr.finalAmount >= 5000.0) {
                            String chat = "§8[§6§lBlockStreet§8] §b§l[BALLENA] §fAlerta de liquidez: §e" + target.getName() + " §facaba de comprar §b+" + String.format(java.util.Locale.US, "%.0f", tr.finalAmount) + " ⛃ §fen §7" + mineral + "§f.";
                            String web = "¡" + target.getName() + " inyectó " + String.format(java.util.Locale.US, "%.0f", tr.finalAmount) + " ⛃ en " + mineral + " impulsando el precio!";
                            plugin.broadcastGlobalMarketEvent("WHALE", mineral, chat, web, org.bukkit.Sound.ENTITY_ENDER_DRAGON_GROWL, 0.5f);
                        }

                        Title title = Title.title(Component.text("§a§l+" + amount + " " + mineral), Component.text("§7-" + String.format(java.util.Locale.US, "%.0f", tr.finalAmount) + " Coins"), Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(2000), Duration.ofMillis(500)));
                        target.showTitle(title);
                        target.playSound(target.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 2.0f);
                    } else {
                        if (plugin.getShares(uuidStr, mineral) < amount) return true;
                        darSaldoEnVivo(target, tr.finalAmount);
                        plugin.removeShares(uuidStr, mineral, amount);
                        plugin.logTransactionAsync(uuidStr, target.getName(), mineral, "SELL", amount, tr.executionPrice, tr.fee, tr.finalAmount);
                        actualizarSaldoEspejoBD(target);

                        // EVENTO DUMP
                        if (tr.priceImpact <= -0.15 && tr.finalAmount >= 1000.0) {
                            plugin.getEventsManager().handleDump(target, mineral, tr.finalAmount, tr.priceImpact);
                        } else if (tr.finalAmount >= 5000.0) {
                            String chat = "§8[§6§lBlockStreet§8] §b§l[BALLENA] §e" + target.getName() + " §fdescargó §b" + String.format(java.util.Locale.US, "%.0f", tr.finalAmount) + " ⛃ §fde §7" + mineral + "§f al mercado.";
                            String web = "Movimiento inusual: " + target.getName() + " liquidó " + String.format(java.util.Locale.US, "%.0f", tr.finalAmount) + " ⛃ de " + mineral + ".";
                            plugin.broadcastGlobalMarketEvent("WHALE", mineral, chat, web, org.bukkit.Sound.ENTITY_ENDER_DRAGON_GROWL, 0.5f);
                        }

                        Title title = Title.title(Component.text("§6§l-" + amount + " " + mineral), Component.text("§a+" + String.format(java.util.Locale.US, "%.0f", tr.finalAmount) + " Coins"), Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(2000), Duration.ofMillis(500)));
                        target.showTitle(title);
                        target.playSound(target.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0f, 1.0f);
                    }
                }
            } finally { plugin.unlockUser(uuidStr); }
        }
        return true;
    }
}
