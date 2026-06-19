package me.flancraft.flanmarket;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.scheduler.BukkitRunnable;
import su.nightexpress.coinsengine.api.CoinsEngineAPI;
import su.nightexpress.coinsengine.api.currency.Currency;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.UUID;

public class WebOrderProcessor extends BukkitRunnable {

    private final FlanMarket plugin;

    public WebOrderProcessor(FlanMarket plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        if (plugin.isFrozen()) {
            return;
        }

        try (Connection conn = plugin.getDatabaseManager().getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT * FROM web_pending_orders WHERE status = 'PENDING' ORDER BY created_at ASC");
             ResultSet rs = ps.executeQuery()) {

            while (rs.next()) {
                String id = rs.getString("id");
                String uuidStr = rs.getString("uuid_jugador");
                String playerName = rs.getString("player_name");
                String mineral = rs.getString("mineral_id").toUpperCase();
                String type = rs.getString("transaction_type");
                int amount = rs.getInt("amount");

                if (!plugin.getLivePrices().containsKey(mineral)) {
                    marcarOrdenAsync(id, "INVALID_MINERAL");
                    continue;
                }

                if (amount <= 0 || amount > 1000) {
                    marcarOrdenAsync(id, "INVALID_AMOUNT");
                    continue;
                }

                if (!plugin.lockUser(uuidStr)) {
                    continue;
                }

                Bukkit.getScheduler().runTask(plugin, () -> {
                    try {
                        OfflinePlayer op = Bukkit.getOfflinePlayer(UUID.fromString(uuidStr.trim()));
                        String targetName = op.getName() != null ? op.getName() : playerName;

                        synchronized (mineral.intern()) {
                            if (type.equals("BUY")) {
                                double liveBalance = obtenerSaldoEnVivo(op);
                                FlanMarket.TradeExecution tr = plugin.executeAMMTrade(mineral, "BUY", amount);
                                
                                if (!tr.success) {
                                    marcarOrdenAsync(id, "LIQUIDITY_ERROR");
                                    plugin.unlockUser(uuidStr);
                                    return;
                                }

                                if (liveBalance >= tr.finalAmount) {
                                    boolean cobroExitoso = retirarSaldoEnVivo(op, tr.finalAmount);
                                    if (cobroExitoso) {
                                        procesarCompraExitosaAsync(id, uuidStr, mineral, amount, tr, targetName, op);
                                    } else {
                                        marcarOrdenAsync(id, "FAILED_TRANSACTION");
                                        plugin.unlockUser(uuidStr);
                                    }
                                } else {
                                    marcarOrdenAsync(id, "INSUFFICIENT_FUNDS");
                                    plugin.unlockUser(uuidStr);
                                }
                            } else if (type.equals("SELL")) {
                                int owned = plugin.getShares(uuidStr, mineral);
                                if (owned >= amount) {
                                    FlanMarket.TradeExecution tr = plugin.executeAMMTrade(mineral, "SELL", amount);
                                    if (!tr.success) {
                                        marcarOrdenAsync(id, "LIQUIDITY_ERROR");
                                        plugin.unlockUser(uuidStr);
                                        return;
                                    }
                                    darSaldoEnVivo(op, tr.finalAmount);
                                    procesarVentaExitosaAsync(id, uuidStr, mineral, amount, tr, targetName, op);
                                } else {
                                    marcarOrdenAsync(id, "INSUFFICIENT_SHARES");
                                    plugin.unlockUser(uuidStr);
                                }
                            } else if (type.equals("BURN")) {
                                if (!mineral.equals("NETHERITE_INGOT")) {
                                    marcarOrdenAsync(id, "INVALID_MINERAL");
                                    plugin.unlockUser(uuidStr);
                                    return;
                                }
                                int owned = plugin.getShares(uuidStr, mineral);
                                if (owned >= amount) {
                                    plugin.removeShares(uuidStr, mineral, amount);
                                    plugin.burnNetheriteAsync(uuidStr, targetName, amount);
                                    marcarOrdenAsync(id, "COMPLETED");

                                    String chat = "§8[§6§lBlockStreet§8] §4§l[QUEMA] §f¡§e" + targetName + " §fsacrificó " + amount + "x NETHERITE desde la Forja Web! La oferta global baja y obtiene poder cósmico.";
                                    String web = "¡" + targetName + " quemó " + amount + "x Netherite en la Forja reduciendo la oferta de mercado!";
                                    plugin.broadcastGlobalMarketEvent("INFO", "NETHERITE_INGOT", chat, web, org.bukkit.Sound.ENTITY_GENERIC_BURN, 1.0f);

                                    if (op.isOnline() && op.getPlayer() != null) {
                                        Bukkit.getScheduler().runTask(plugin, () -> {
                                            op.getPlayer().sendMessage(net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection().deserialize("§8[§6§lLa Forja§8] §dHas sacrificado " + amount + "x Netherite desde la web."));
                                            op.getPlayer().playSound(op.getPlayer().getLocation(), org.bukkit.Sound.ITEM_TOTEM_USE, 1.0f, 1.0f);
                                        });
                                    }
                                } else {
                                    marcarOrdenAsync(id, "INSUFFICIENT_SHARES");
                                }
                                plugin.unlockUser(uuidStr);
                            }
                        }
                    } catch (Exception e) {
                        e.printStackTrace();
                        marcarOrdenAsync(id, "FAILED");
                        plugin.unlockUser(uuidStr);
                    }
                });
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void procesarCompraExitosaAsync(String id, String uuidStr, String mineral, int amount, FlanMarket.TradeExecution tr, String targetName, OfflinePlayer op) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            // addShares ahora maneja el cálculo del promedio y la persistencia en DB automáticamente
            plugin.addShares(uuidStr, mineral, amount, tr.executionPrice);
            
            try (Connection conn = plugin.getDatabaseManager().getConnection()) {
                actualizarSaldoEspejoBD(conn, uuidStr, op);
            } catch (Exception e) {
                e.printStackTrace();
            }

            plugin.logTransactionAsync(uuidStr, targetName, mineral, "BUY", amount, tr.executionPrice, tr.fee, tr.finalAmount);
            plugin.updateTopInvestors();
            marcarOrdenAsync(id, "COMPLETED");

            // Manifestación Física (PUMP)
            if (tr.priceImpact >= 0.05 && tr.finalAmount >= 1000.0) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    plugin.getEventsManager().handlePump(op.isOnline() ? op.getPlayer() : null, mineral, tr.finalAmount, tr.priceImpact);
                });
            } else if (tr.finalAmount >= 5000.0) {
                String chat = "§8[§6§lBlockStreet§8] §b§l[BALLENA] §fAlerta de liquidez: §e" + targetName + " §facaba de comprar §b+" + String.format(java.util.Locale.US, "%.0f", tr.finalAmount) + " ⛃ §fen §7" + mineral + "§f.";
                String web = "¡" + targetName + " inyectó " + String.format(java.util.Locale.US, "%.0f", tr.finalAmount) + " ⛃ en " + mineral + " impulsando el precio!";
                plugin.broadcastGlobalMarketEvent("WHALE", mineral, chat, web, org.bukkit.Sound.ENTITY_ENDER_DRAGON_GROWL, 0.5f);
            }

            if (op.isOnline() && op.getPlayer() != null) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    op.getPlayer().sendMessage(net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection().deserialize("§8[§6§lBlockStreet§8] §aHas comprado " + amount + "x participaciones de " + mineral + " por " + String.format(java.util.Locale.US, "%,.2f", tr.finalAmount) + " ⛃"));
                    op.getPlayer().playSound(op.getPlayer().getLocation(), org.bukkit.Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 2.0f);
                });
            }
            plugin.unlockUser(uuidStr);
        });
    }

    private void procesarVentaExitosaAsync(String id, String uuidStr, String mineral, int amount, FlanMarket.TradeExecution tr, String targetName, OfflinePlayer op) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            // Necesitamos el promedio antes de remover las shares para las noticias de profit/loss
            double avgPurchase = 0;
            // Se asume que el cache ya está cargado en el plugin
            // Buscamos el PortfolioEntry en el plugin
            // Pero como portfolios es privado en FlanMarket y no tiene un getPortfolioEntry, 
            // tendríamos que añadirlo o consultar a la DB.
            // Por simplicidad consultamos a la DB o usamos un método que crearemos en FlanMarket.
            
            try (Connection conn = plugin.getDatabaseManager().getConnection()) {
                actualizarSaldoEspejoBD(conn, uuidStr, op);
                try (PreparedStatement avgPs = conn.prepareStatement("SELECT average_purchase_price FROM market_portfolios WHERE uuid = ? AND mineral_id = ?")) {
                    avgPs.setString(1, uuidStr);
                    avgPs.setString(2, mineral);
                    try (ResultSet avgRs = avgPs.executeQuery()) {
                        if (avgRs.next()) {
                            avgPurchase = avgRs.getDouble("average_purchase_price");
                        }
                    }
                }
            } catch (Exception e) {
                e.printStackTrace();
            }

            plugin.removeShares(uuidStr, mineral, amount);
            plugin.logTransactionAsync(uuidStr, targetName, mineral, "SELL", amount, tr.executionPrice, tr.fee, tr.finalAmount);
            plugin.updateTopInvestors();
            marcarOrdenAsync(id, "COMPLETED");

            if (avgPurchase > 0) {
                double profitMargin = (tr.executionPrice - avgPurchase) / avgPurchase;

                if (tr.priceImpact <= -0.15 && tr.finalAmount >= 1000.0) {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        plugin.getEventsManager().handleDump(op.isOnline() ? op.getPlayer() : null, mineral, tr.finalAmount, tr.priceImpact);
                    });
                } else if (profitMargin >= 0.15 && tr.finalAmount >= 1000.0) {
                    String chat = "§8[§6§lBlockStreet§8] §c§l[DUMP] §e" + targetName + " §fliquidó §7" + mineral + " §fen la cima llevándose §a+" + String.format(java.util.Locale.US, "%,.0f", tr.finalAmount) + " ⛃§f. ¡El precio colapsa!";
                    String web = "¡" + targetName + " liquidó " + String.format(java.util.Locale.US, "%,.0f", tr.finalAmount) + " ⛃ de " + mineral + " con ganancias masivas!";
                    plugin.broadcastGlobalMarketEvent("CRASH", mineral, chat, web, org.bukkit.Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.8f);
                } else if (profitMargin <= -0.15 && (amount * avgPurchase) >= 1000.0) {
                    double loss = (avgPurchase * amount) - tr.finalAmount;
                    String chat = "§8[§6§lBlockStreet§8] §4§l[REKT] §fPapelitos de cristal. §e" + targetName + " §fvendió §7" + mineral + " §fen pánico total perdiendo §c-" + String.format(java.util.Locale.US, "%,.0f", loss) + " ⛃§f.";
                    String web = targetName + " vendió " + mineral + " en pérdidas asumiendo un golpe de -" + String.format(java.util.Locale.US, "%,.0f", loss) + " ⛃.";
                    plugin.broadcastGlobalMarketEvent("INFO", mineral, chat, web, org.bukkit.Sound.ENTITY_VILLAGER_DEATH, 1.0f);
                } else if (tr.finalAmount >= 5000.0) {
                    String chat = "§8[§6§lBlockStreet§8] §b§l[BALLENA] §e" + targetName + " §fdescargó §b" + String.format(java.util.Locale.US, "%,.0f", tr.finalAmount) + " ⛃ §fde §7" + mineral + "§f al mercado.";
                    String web = "Movimiento inusual: " + targetName + " liquidó " + String.format(java.util.Locale.US, "%.0f", tr.finalAmount) + " ⛃ de " + mineral + ".";
                    plugin.broadcastGlobalMarketEvent("WHALE", mineral, chat, web, org.bukkit.Sound.ENTITY_ENDER_DRAGON_GROWL, 0.5f);
                }
            }

            if (op.isOnline() && op.getPlayer() != null) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    op.getPlayer().sendMessage(net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection().deserialize("§8[§6§lBlockStreet§8] §cHas liquidado " + amount + "x participaciones de " + mineral + " por " + String.format(java.util.Locale.US, "%,.2f", tr.finalAmount) + " ⛃"));
                    op.getPlayer().playSound(op.getPlayer().getLocation(), org.bukkit.Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0f, 1.0f);
                });
            }
            plugin.unlockUser(uuidStr);
        });
    }

    private void marcarOrdenAsync(String id, String status) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try (Connection conn = plugin.getDatabaseManager().getConnection();
                 PreparedStatement updatePs = conn.prepareStatement("UPDATE web_pending_orders SET status = ?, resolved_at = NOW() WHERE id = CAST(? AS uuid)")) {
                updatePs.setString(1, status);
                updatePs.setString(2, id);
                updatePs.executeUpdate();
            } catch (Exception e) {
                e.printStackTrace();
            }
        });
    }

    private void actualizarSaldoEspejoBD(Connection conn, String uuid, OfflinePlayer op) {
        String serverName = plugin.getConfig().getString("server.name", "survival");
        double saldoReal = obtenerSaldoEnVivo(op);
        try (PreparedStatement updateBal = conn.prepareStatement("UPDATE monedas_actuales SET coins = ?, ultima_sync = NOW() WHERE uuid = ? AND servidor = ?")) {
            updateBal.setDouble(1, saldoReal);
            updateBal.setString(2, uuid);
            updateBal.setString(3, serverName);
            updateBal.executeUpdate();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private double obtenerSaldoEnVivo(OfflinePlayer op) {
        Currency currency = CoinsEngineAPI.getCurrency("coins");
        if (currency == null) return 0.0;
        return CoinsEngineAPI.getBalance(op.getUniqueId(), currency);
    }

    private boolean retirarSaldoEnVivo(OfflinePlayer op, double cantidad) {
        Currency currency = CoinsEngineAPI.getCurrency("coins");
        if (currency == null) return false;
        double balanceActual = CoinsEngineAPI.getBalance(op.getUniqueId(), currency);
        if (balanceActual >= cantidad) {
            CoinsEngineAPI.removeBalance(op.getUniqueId(), currency, cantidad);
            return true;
        }
        return false;
    }

    private void darSaldoEnVivo(OfflinePlayer op, double cantidad) {
        Currency currency = CoinsEngineAPI.getCurrency("coins");
        if (currency == null) return;
        CoinsEngineAPI.addBalance(op.getUniqueId(), currency, cantidad);
    }
}
