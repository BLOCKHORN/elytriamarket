package me.flancraft.flanmarket;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.java.JavaPlugin;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.Component;

public class FlanMarket extends JavaPlugin {

    private DatabaseManager databaseManager;
    private final Map<String, Double> livePrices = new ConcurrentHashMap<>();
    private final Map<String, String> liveTrends = new ConcurrentHashMap<>();
    private final Map<String, Double> livePercents = new ConcurrentHashMap<>();
    private final Map<String, Map<String, PortfolioEntry>> portfolios = new ConcurrentHashMap<>();
    private final Map<String, Double> ammCoinPools = new ConcurrentHashMap<>();
    private final Map<String, Double> ammSharePools = new ConcurrentHashMap<>();

    private List<TopInvestor> topInvestors = new ArrayList<>();
    private List<TopTrader> topTraders = new ArrayList<>();
    
    private MarketEventsManager eventsManager;
    private WeeklyWolfTask wolfTask;
    private volatile boolean isFrozen = false;
    private final Set<String> activeTransactions = ConcurrentHashMap.newKeySet();
    private long nextMarketUpdate;

    public static org.bukkit.NamespacedKey PUMP_KEY;
    public static org.bukkit.NamespacedKey BEAR_CHEST_KEY;
    private final Map<UUID, Long> activeInfluencers = new ConcurrentHashMap<>();
    private final Map<UUID, Double> bearDamageMap = new ConcurrentHashMap<>();

    public enum MarketClimate {
        NEUTRAL, BULL, BEAR
    }
    private MarketClimate currentClimate = MarketClimate.NEUTRAL;

    public MarketClimate getCurrentClimate() { return currentClimate; }
    public void setCurrentClimate(MarketClimate climate) { this.currentClimate = climate; }

    public static class PortfolioEntry {
        public int shares;
        public double averagePrice;
        public PortfolioEntry(int shares, double averagePrice) {
            this.shares = shares;
            this.averagePrice = averagePrice;
        }
    }

    public static class TopInvestor {
        public final String name;
        public final double value;
        public final String topAsset;
        public TopInvestor(String name, double value, String topAsset) {
            this.name = name;
            this.value = value;
            this.topAsset = topAsset;
        }
    }

    public static class TopTrader {
        public final String name;
        public final double netProfit;
        public TopTrader(String name, double netProfit) {
            this.name = name;
            this.netProfit = netProfit;
        }
    }

    public static class TradeExecution {
        public final boolean success;
        public final double finalAmount;
        public final double fee;
        public final double newPrice;
        public final double executionPrice;
        public final double priceImpact;

        public TradeExecution(boolean success, double finalAmount, double fee, double newPrice, double executionPrice, double priceImpact) {
            this.success = success;
            this.finalAmount = finalAmount;
            this.fee = fee;
            this.newPrice = newPrice;
            this.executionPrice = executionPrice;
            this.priceImpact = priceImpact;
        }
    }

    @Override
    public void onEnable() {
        try {
            getLogger().info("--- INICIANDO FLANMARKET v1.3.0 ---");
            
            PUMP_KEY = new org.bukkit.NamespacedKey(this, "pump_item");
            BEAR_CHEST_KEY = new org.bukkit.NamespacedKey(this, "bear_chest");
            saveDefaultConfig();
            this.isFrozen = getConfig().getBoolean("market_frozen", false);
            
            this.databaseManager = new DatabaseManager(this);
            databaseManager.connect();
            getLogger().info("[OK] Conexion a Supabase establecida.");

            this.eventsManager = new MarketEventsManager(this);
            this.wolfTask = new WeeklyWolfTask(this);

            if (Bukkit.getPluginManager().getPlugin("MythicMobs") != null) {
                Bukkit.getPluginManager().registerEvents(new MarketMobListener(this), this);
                getLogger().info("[OK] Listener de MythicMobs registrado.");
            }

            // Registrar Listener Global de Eventos de Mercado
            Bukkit.getPluginManager().registerEvents(new MarketEventListener(this), this);

            Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
                try (Connection conn = databaseManager.getConnection();
                     PreparedStatement ps = conn.prepareStatement("UPDATE market_state SET is_active = true WHERE id = 1")) {
                    ps.executeUpdate();
                } catch (Exception e) {
                    getLogger().warning("No se pudo actualizar market_state: " + e.getMessage());
                }
            });
            
            getCommand("flanmarket").setExecutor(new MarketCommand(this));
            getCommand("boss").setExecutor(new BossCommand(this));

            loadInitialCache();

            if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) {
                new MarketExpansion(this).register();
                getLogger().info("[OK] Placeholders registrados.");
            }

            calculateNextUpdate();
            
            Bukkit.getScheduler().runTaskTimerAsynchronously(this, this::updateTopInvestors, 100L, 6000L);
            Bukkit.getScheduler().runTaskTimerAsynchronously(this, this::updateTopTraders, 200L, 6000L);
            new WebOrderProcessor(this).runTaskTimerAsynchronously(this, 20L, 20L);

            // Módulos de Gamificación
            new HoldingBuffsTask(this).runTaskTimer(this, 200L, 200L);
            new MarketClimateTask(this).runTaskTimerAsynchronously(this, 1200L, 18000L); // 15 min
            wolfTask.runTaskTimer(this, 1200L, 1200L); 
            
            // Tarea de Airdrop horario
            Bukkit.getScheduler().runTaskTimerAsynchronously(this, () -> {
                if (System.currentTimeMillis() >= nextMarketUpdate) {
                    calculateNextUpdate();
                    processDiamondAirdrop();
                }
            }, 20L, 20L);

            // Tarea de Aura de Influencer
            Bukkit.getScheduler().runTaskTimer(this, () -> {
                long now = System.currentTimeMillis();
                activeInfluencers.entrySet().removeIf(entry -> entry.getValue() < now);
                
                for (UUID uuid : activeInfluencers.keySet()) {
                    org.bukkit.entity.Player p = Bukkit.getPlayer(uuid);
                    if (p != null && p.isOnline()) {
                        try {
                            // Intentar nombres modernos primero, fallback a antiguos
                            org.bukkit.Particle happy, totem;
                            try {
                                happy = org.bukkit.Particle.valueOf("VILLAGER_HAPPY");
                            } catch (Exception e) {
                                happy = org.bukkit.Particle.valueOf("HAPPY_VILLAGER");
                            }
                            
                            try {
                                totem = org.bukkit.Particle.valueOf("TOTEM");
                            } catch (Exception e) {
                                totem = org.bukkit.Particle.valueOf("TOTEM_OF_UNDYING");
                            }

                            p.getWorld().spawnParticle(happy, p.getLocation().add(0, 1, 0), 5, 0.5, 0.5, 0.5, 0.05);
                            p.getWorld().spawnParticle(totem, p.getLocation().add(0, 1, 0), 3, 0.3, 0.3, 0.3, 0.02);
                        } catch (Exception ignored) {}
                    }
                }
            }, 20L, 20L);

            // Tarea de Sincronizacion de Balances (ESENCIAL)
            Bukkit.getScheduler().runTaskTimerAsynchronously(this, () -> {
                String serverName = getConfig().getString("server.name", "survival");
                su.nightexpress.coinsengine.api.currency.Currency c = su.nightexpress.coinsengine.api.CoinsEngineAPI.getCurrency("coins");
                if (c == null) return;
                
                try (Connection conn = databaseManager.getConnection();
                     PreparedStatement ps = conn.prepareStatement(
                         "UPDATE monedas_actuales SET coins = ?, ultima_sync = NOW() WHERE uuid = ? AND servidor = ?")) {
                    
                    for (org.bukkit.entity.Player p : Bukkit.getOnlinePlayers()) {
                        double balance = su.nightexpress.coinsengine.api.CoinsEngineAPI.getBalance(p.getUniqueId(), c);
                        ps.setDouble(1, balance);
                        ps.setString(2, p.getUniqueId().toString());
                        ps.setString(3, serverName);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                    
                } catch (Exception e) {
                    getLogger().warning("Error sincronizando balances: " + e.getMessage());
                }
            }, 200L, 200L); 

            // Tarea de Historial OHLC
            Bukkit.getScheduler().runTaskTimerAsynchronously(this, () -> {
                try (Connection conn = databaseManager.getConnection();
                     PreparedStatement ps = conn.prepareStatement(
                         "INSERT INTO market_ohlc_data (mineral_id, open_price, high_price, low_price, close_price, volume, timestamp) " +
                         "SELECT mineral_id, current_coin_price, current_coin_price, current_coin_price, current_coin_price, 0, NOW() " +
                         "FROM market_live_prices")) {
                    ps.executeUpdate();
                } catch (Exception e) {
                    getLogger().warning("Error generando OHLC: " + e.getMessage());
                }
            }, 0L, 18000L);

            // Tarea de Estado Global para la Web
            Bukkit.getScheduler().runTaskTimerAsynchronously(this, () -> {
                try (Connection conn = databaseManager.getConnection();
                     PreparedStatement ps = conn.prepareStatement(
                         "INSERT INTO market_global_status (id, climate, boss_active, current_influencer, last_updated) " +
                         "VALUES (1, ?, ?, ?, NOW()) ON CONFLICT (id) DO UPDATE SET " +
                         "climate = EXCLUDED.climate, boss_active = EXCLUDED.boss_active, current_influencer = EXCLUDED.current_influencer, last_updated = NOW()")) {
                    
                    ps.setString(1, currentClimate.name());
                    ps.setBoolean(2, eventsManager.getActiveBears() > 0);
                    
                    String infName = "Nadie";
                    long now = System.currentTimeMillis();
                    for (Map.Entry<UUID, Long> entry : activeInfluencers.entrySet()) {
                        if (entry.getValue() > now) {
                            OfflinePlayer op = Bukkit.getOfflinePlayer(entry.getKey());
                            infName = op.getName() != null ? op.getName() : "Inversor";
                            break;
                        }
                    }
                    ps.setString(3, infName);
                    ps.executeUpdate();
                    
                } catch (Exception e) {
                    getLogger().warning("Error actualizando market_global_status: " + e.getMessage());
                }
            }, 100L, 200L); 

            getLogger().info("--- FLANMARKET ACTIVADO CORRECTAMENTE ---");

        } catch (Exception e) {
            getLogger().severe("ERROR CRITICO DURANTE EL ARRANQUE:");
            e.printStackTrace();
            Bukkit.getPluginManager().disablePlugin(this);
        }
    }

    @Override
    public void onDisable() {
        Bukkit.getScheduler().cancelTasks(this);

        if (databaseManager != null) {
            try (Connection conn = databaseManager.getConnection()) {
                try (PreparedStatement ps = conn.prepareStatement("UPDATE market_state SET is_active = false WHERE id = 1")) {
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = conn.prepareStatement("UPDATE market_amm_pools SET coin_pool = ?, share_pool = ? WHERE mineral_id = ?")) {
                    for (String mineral : ammCoinPools.keySet()) {
                        ps.setDouble(1, ammCoinPools.get(mineral));
                        ps.setDouble(2, ammSharePools.get(mineral));
                        ps.setString(3, mineral);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                try (PreparedStatement ps = conn.prepareStatement("UPDATE market_live_prices SET current_coin_price = ?, last_updated = NOW() WHERE mineral_id = ?")) {
                    for (String mineral : livePrices.keySet()) {
                        ps.setDouble(1, livePrices.get(mineral));
                        ps.setString(2, mineral);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
            } catch (Exception e) {
                getLogger().severe("ERROR CRITICO GUARDANDO EL MERCADO!");
                e.printStackTrace();
            }
            databaseManager.disconnect();
        }
    }

    private void calculateNextUpdate() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime next = now.plusHours(1).withMinute(0).withSecond(0).withNano(0);
        this.nextMarketUpdate = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    public boolean isFrozen() { return isFrozen; }
    
    public void setFrozen(boolean frozen) {
        this.isFrozen = frozen;
        getConfig().set("market_frozen", frozen);
        saveConfig();
    }

    public boolean lockUser(String uuid) {
        return activeTransactions.add(uuid);
    }

    public void unlockUser(String uuid) {
        activeTransactions.remove(uuid);
    }

    public void broadcastGlobalMarketEvent(String type, String mineral, String chatMessage, String webMessage, org.bukkit.Sound sound, float pitch) {
        Bukkit.getScheduler().runTask(this, () -> {
            Component comp = net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection().deserialize(chatMessage);
            Bukkit.broadcast(comp);
            for (org.bukkit.entity.Player p : Bukkit.getOnlinePlayers()) {
                p.playSound(p.getLocation(), sound, 1.0f, pitch);
            }
        });

        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            try (Connection conn = databaseManager.getConnection();
                 PreparedStatement ps = conn.prepareStatement("INSERT INTO market_news (mineral_id, type, message, target_multiplier, execute_at, executed) VALUES (?, ?, ?, 1.0, NOW(), true)")) {
                ps.setString(1, mineral);
                ps.setString(2, type);
                ps.setString(3, webMessage);
                ps.executeUpdate();
            } catch (Exception e) {
                getLogger().warning("Error enviando noticia al mercado: " + e.getMessage());
            }
        });
    }

    private void loadInitialCache() {
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            try (Connection conn = databaseManager.getConnection()) {
                try (PreparedStatement ps = conn.prepareStatement("SELECT mineral_id, coin_pool, share_pool FROM market_amm_pools");
                     ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String mineral = rs.getString("mineral_id");
                        double cPool = rs.getDouble("coin_pool");
                        double sPool = rs.getDouble("share_pool");
                        ammCoinPools.put(mineral, cPool);
                        ammSharePools.put(mineral, sPool);
                        double price = cPool / sPool;
                        livePrices.put(mineral, price);
                        liveTrends.put(mineral, "FLAT");
                        livePercents.put(mineral, 0.0);
                    }
                    getLogger().info("[OK] Cache de precios cargado: " + livePrices.size() + " activos.");
                }
                try (PreparedStatement ps = conn.prepareStatement("SELECT uuid, mineral_id, shares, average_purchase_price FROM market_portfolios");
                     ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String uuid = rs.getString("uuid");
                        String mineral = rs.getString("mineral_id");
                        int shares = rs.getInt("shares");
                        double avgPrice = rs.getDouble("average_purchase_price");
                        portfolios.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>()).put(mineral, new PortfolioEntry(shares, avgPrice));
                    }
                    getLogger().info("[OK] Cache de portafolios cargado.");
                }
                updateTopInvestors();
                updateTopTraders();
            } catch (Exception e) {
                getLogger().severe("Error cargando cache inicial: " + e.getMessage());
                e.printStackTrace();
            }
        });
    }

    public synchronized TradeExecution executeAMMTrade(String mineral, String type, int amount) {
        double coinPool = ammCoinPools.getOrDefault(mineral, 0.0);
        double sharePool = ammSharePools.getOrDefault(mineral, 0.0);
        
        if (coinPool == 0 || sharePool == 0) return new TradeExecution(false, 0, 0, 0, 0, 0);

        AutomatedMarketMaker.AMMResult result;
        double feePercent = 0.05;
        if (mineral.equals("NETHERITE_INGOT")) feePercent = 0.01;
        else if (mineral.equals("DIAMOND")) feePercent = 0.02;

        // Drive Volume: 50% de descuento en comisiones durante Bear Market (Compra el dip)
        if (currentClimate == MarketClimate.BEAR) {
            feePercent /= 2.0;
        }

        double finalAmount, fee;

        if (type.equals("BUY")) {
            result = AutomatedMarketMaker.calculateBuy(coinPool, sharePool, amount);
            if (result == null) return new TradeExecution(false, 0, 0, 0, 0, 0);
            fee = result.coinsExchanged * feePercent;
            finalAmount = result.coinsExchanged + fee;
        } else {
            result = AutomatedMarketMaker.calculateSell(coinPool, sharePool, amount);
            if (result == null) return new TradeExecution(false, 0, 0, 0, 0, 0);
            fee = result.coinsExchanged * feePercent;
            finalAmount = result.coinsExchanged - fee;
        }

        ammCoinPools.put(mineral, result.newCoinPool);
        ammSharePools.put(mineral, result.newSharePool);
        
        double newPrice = result.newCoinPool / result.newSharePool;
        updateLivePriceAsync(mineral, newPrice, result.newCoinPool, result.newSharePool, amount);
        
        if (feePercent == 0.05) {
            addFeesToAirdropAsync(fee);
        }

        return new TradeExecution(true, finalAmount, fee, newPrice, result.executionPrice, result.priceImpact);
    }

    public void burnNetheriteAsync(String uuid, String playerName, int amount) {
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            try (Connection conn = databaseManager.getConnection()) {
                double currentPrice = livePrices.getOrDefault("NETHERITE_INGOT", 350.0);
                long flaniteRewardPerUnit = Math.round(currentPrice / 4.0);
                long totalReward = flaniteRewardPerUnit * amount;
                try (PreparedStatement ps = conn.prepareStatement("UPDATE usuarios SET flanpoints = flanpoints + ? WHERE uuid = CAST(? AS uuid)")) {
                    ps.setLong(1, totalReward); ps.setString(2, uuid); ps.executeUpdate();
                }
                try (PreparedStatement psLog = conn.prepareStatement("INSERT INTO flanpoints_movimientos (uuid_jugador, amount, motivo, fuente) VALUES (CAST(? AS uuid), ?, ?, ?)")) {
                    psLog.setString(1, uuid); psLog.setLong(2, totalReward); psLog.setString(3, "Quema de Netherite x" + amount); psLog.setString(4, "forja"); psLog.executeUpdate();
                }
                double coinPool = ammCoinPools.get("NETHERITE_INGOT");
                double sharePool = ammSharePools.get("NETHERITE_INGOT");
                double newSharePool = sharePool - amount;
                if(newSharePool > 0) {
                    ammSharePools.put("NETHERITE_INGOT", newSharePool);
                    double newPrice = coinPool / newSharePool;
                    updateLivePriceAsync("NETHERITE_INGOT", newPrice, coinPool, newSharePool, amount);
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        });
    }

    private void processDiamondAirdrop() {
        try (Connection conn = databaseManager.getConnection()) {
            double pot = 0;
            try (PreparedStatement ps = conn.prepareStatement("SELECT current_pot FROM market_airdrop_pot WHERE id = 1")) {
                ResultSet rs = ps.executeQuery();
                if (rs.next()) pot = rs.getDouble("current_pot");
            }
            if (pot < 10) return;
            List<String> candidates = new ArrayList<>();
            List<Double> weights = new ArrayList<>();
            candidates.add("GREMIO");
            weights.add(300.0);
            double totalWeight = 300.0;
            for (Map.Entry<String, Map<String, PortfolioEntry>> entry : portfolios.entrySet()) {
                PortfolioEntry pe = entry.getValue().get("DIAMOND");
                int shares = pe != null ? pe.shares : 0;
                if (shares > 0) {
                    double weight = Math.log10(shares + 1) * 100;
                    candidates.add(entry.getKey()); weights.add(weight); totalWeight += weight;
                }
            }
            double random = Math.random() * totalWeight;
            double cumulative = 0;
            String winnerUuid = candidates.get(0);
            for (int i = 0; i < candidates.size(); i++) {
                cumulative += weights.get(i);
                if (random <= cumulative) { winnerUuid = candidates.get(i); break; }
            }
            if (winnerUuid.equals("GREMIO")) {
                try (PreparedStatement ps = conn.prepareStatement("UPDATE market_airdrop_pot SET last_payout = NOW(), last_winner_name = 'Nadie (Acumulado)' WHERE id = 1")) {
                    ps.executeUpdate();
                }
                final double currentPot = pot;
                Bukkit.getScheduler().runTask(this, () -> {
                    String msg = "§8[§6§lBlockStreet§8] §b§l[TRIBUTO DIAMANTE] §fEl bote de §a+" + String.format(java.util.Locale.US, "%,.0f", currentPot) + " Coins§f se acumula.";
                    Bukkit.broadcast(net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection().deserialize(msg));
                });
                return;
            }
            OfflinePlayer op = Bukkit.getOfflinePlayer(UUID.fromString(winnerUuid));
            String winnerName = op.getName() != null ? op.getName() : "Inversor Oculto";
            try (PreparedStatement ps = conn.prepareStatement("UPDATE market_airdrop_pot SET current_pot = 0, last_payout = NOW(), last_winner_name = ? WHERE id = 1")) {
                ps.setString(1, winnerName); ps.executeUpdate();
            }
            final double finalPot = pot;
            final String finalWinner = winnerUuid;
            Bukkit.getScheduler().runTask(this, () -> {
                su.nightexpress.coinsengine.api.currency.Currency c = su.nightexpress.coinsengine.api.CoinsEngineAPI.getCurrency("coins");
                if (c != null) su.nightexpress.coinsengine.api.CoinsEngineAPI.addBalance(op.getUniqueId(), c, finalPot);
                Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
                   try (Connection conn2 = databaseManager.getConnection();
                        PreparedStatement updateBal = conn2.prepareStatement("UPDATE monedas_actuales SET coins = coins + ? WHERE uuid = ? AND servidor = ?")) {
                       updateBal.setDouble(1, finalPot); updateBal.setString(2, finalWinner); updateBal.setString(3, getConfig().getString("server.name", "survival")); updateBal.executeUpdate();
                   } catch (Exception e) { e.printStackTrace(); }
                });
                String msg = "§8[§6§lBlockStreet§8] §b§l[DIVIDENDOS] §f¡§e" + winnerName + " §freclamó §a+" + String.format(java.util.Locale.US, "%,.0f", finalPot) + " Coins§f!";
                Bukkit.broadcast(net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection().deserialize(msg));
            });
        } catch (Exception e) { e.printStackTrace(); }
    }

    private void addFeesToAirdropAsync(double amount) {
        if (amount <= 0) return;
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            try (Connection conn = databaseManager.getConnection();
                 PreparedStatement ps = conn.prepareStatement("UPDATE market_airdrop_pot SET current_pot = current_pot + ? WHERE id = 1")) {
                ps.setDouble(1, amount); ps.executeUpdate();
            } catch (Exception e) { e.printStackTrace(); }
        });
    }

    public void updateLivePriceAsync(String mineral, double newPrice, double newCoinPool, double newSharePool, double volumeExchanged) {
        double oldPrice = livePrices.getOrDefault(mineral, newPrice);
        double actualPercent = oldPrice == 0 ? 0 : (newPrice - oldPrice) / oldPrice;
        String trend = actualPercent > 0.001 ? "UP" : (actualPercent < -0.001 ? "DOWN" : "FLAT");
        livePrices.put(mineral, newPrice); liveTrends.put(mineral, trend); livePercents.put(mineral, actualPercent);
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            try (Connection conn = databaseManager.getConnection()) {
                try (PreparedStatement ps = conn.prepareStatement("UPDATE market_amm_pools SET coin_pool = ?, share_pool = ? WHERE mineral_id = ?")) {
                    ps.setDouble(1, newCoinPool); ps.setDouble(2, newSharePool); ps.setString(3, mineral); ps.executeUpdate();
                }
                try (PreparedStatement ps = conn.prepareStatement(
                     "INSERT INTO market_live_prices (mineral_id, current_coin_price, trend_arrow, last_percent, last_updated) " +
                     "VALUES (?, ?, ?, ?, NOW()) ON CONFLICT (mineral_id) DO UPDATE SET current_coin_price = EXCLUDED.current_coin_price, trend_arrow = EXCLUDED.trend_arrow, last_percent = EXCLUDED.last_percent, last_updated = NOW()")) {
                    ps.setString(1, mineral); ps.setDouble(2, newPrice); ps.setString(3, trend); ps.setDouble(4, actualPercent); ps.executeUpdate();
                }
            } catch (Exception e) { e.printStackTrace(); }
        });
    }

    public void updateTopInvestors() {
        List<TopInvestor> tempTop = new ArrayList<>();
        for (String uuidStr : portfolios.keySet()) {
            double total = 0.0; String bestMineral = "NONE"; double maxMineralValue = 0.0;
            Map<String, PortfolioEntry> p = portfolios.get(uuidStr);
            if (p != null) {
                for (Map.Entry<String, PortfolioEntry> entry : p.entrySet()) {
                    Double price = livePrices.get(entry.getKey());
                    if (price != null) {
                        double mineralTotal = entry.getValue().shares * price; total += mineralTotal;
                        if (mineralTotal > maxMineralValue) { maxMineralValue = mineralTotal; bestMineral = entry.getKey(); }
                    }
                }
            }
            if (total > 0) {
                try {
                    OfflinePlayer op = Bukkit.getOfflinePlayer(UUID.fromString(uuidStr));
                    String name = op.getName() != null ? op.getName() : "Desconocido";
                    tempTop.add(new TopInvestor(name, total, bestMineral));
                } catch (Exception e) {}
            }
        }
        tempTop.sort((a, b) -> Double.compare(b.value, a.value));
        if (tempTop.size() > 10) tempTop = tempTop.subList(0, 10);
        this.topInvestors = tempTop;
    }

    public void updateTopTraders() {
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            List<TopTrader> tempTop = new ArrayList<>();
            try (Connection conn = databaseManager.getConnection();
                 PreparedStatement ps = conn.prepareStatement("SELECT player_name, SUM(CASE WHEN transaction_type = 'SELL' THEN total_coins_exchanged ELSE 0 END) - SUM(CASE WHEN transaction_type = 'BUY' THEN total_coins_exchanged ELSE 0 END) AS net_profit FROM market_transactions_ledger GROUP BY uuid, player_name HAVING (SUM(CASE WHEN transaction_type = 'SELL' THEN total_coins_exchanged ELSE 0 END) - SUM(CASE WHEN transaction_type = 'BUY' THEN total_coins_exchanged ELSE 0 END)) != 0 ORDER BY net_profit DESC LIMIT 10");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) tempTop.add(new TopTrader(rs.getString("player_name"), rs.getDouble("net_profit")));
            } catch (Exception e) { e.printStackTrace(); }
            this.topTraders = tempTop;
        });
    }

    public void addShares(String uuid, String mineral, int amount, double purchasePrice) {
        Map<String, PortfolioEntry> p = portfolios.computeIfAbsent(uuid, k -> new ConcurrentHashMap<>());
        PortfolioEntry entry = p.getOrDefault(mineral, new PortfolioEntry(0, 0.0));
        
        // Actualizar precio promedio de compra
        double totalValue = (entry.averagePrice * entry.shares) + (purchasePrice * amount);
        entry.shares += amount;
        if (entry.shares > 0) {
            entry.averagePrice = totalValue / entry.shares;
        }
        
        p.put(mineral, entry); 
        saveSharesAsync(uuid, mineral, entry.shares, entry.averagePrice);
    }

    public void removeShares(String uuid, String mineral, int amount) {
        Map<String, PortfolioEntry> p = portfolios.get(uuid);
        if (p != null) {
            PortfolioEntry entry = p.get(mineral);
            if (entry != null) {
                entry.shares = Math.max(0, entry.shares - amount);
                saveSharesAsync(uuid, mineral, entry.shares, entry.averagePrice);
            }
        }
    }

    public int getShares(String uuid, String mineral) {
        Map<String, PortfolioEntry> p = portfolios.get(uuid);
        if (p == null) return 0;
        PortfolioEntry entry = p.get(mineral);
        return entry != null ? entry.shares : 0;
    }

    private void saveSharesAsync(String uuid, String mineral, int amount, double avgPrice) {
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            try (Connection conn = databaseManager.getConnection();
                 PreparedStatement ps = conn.prepareStatement("INSERT INTO market_portfolios (uuid, mineral_id, shares, average_purchase_price) VALUES (?, ?, ?, ?) ON CONFLICT (uuid, mineral_id) DO UPDATE SET shares = EXCLUDED.shares, average_purchase_price = EXCLUDED.average_purchase_price")) {
                ps.setString(1, uuid); ps.setString(2, mineral); ps.setInt(3, amount); ps.setDouble(4, avgPrice); ps.executeUpdate();
            } catch (Exception e) { e.printStackTrace(); }
        });
    }

    public void logTransactionAsync(String uuid, String name, String mineral, String type, int shares, double pricePerShare, double fee, double totalExchanged) {
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            try (Connection conn = databaseManager.getConnection();
                 PreparedStatement ps = conn.prepareStatement("INSERT INTO market_transactions_ledger (uuid, player_name, mineral_id, transaction_type, shares, price_per_share, fee_paid, total_coins_exchanged) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
                ps.setString(1, uuid); ps.setString(2, name); ps.setString(3, mineral); ps.setString(4, type); ps.setInt(5, shares); ps.setDouble(6, pricePerShare); ps.setDouble(7, fee); ps.setDouble(8, totalExchanged); ps.executeUpdate();
                updateTopTraders();
            } catch (Exception e) { e.printStackTrace(); }
        });
    }

    public Map<UUID, Double> getBearDamageMap() { return bearDamageMap; }
    public Map<UUID, Long> getActiveInfluencers() { return activeInfluencers; }
    public MarketEventsManager getEventsManager() { return eventsManager; }
    public WeeklyWolfTask getWolfTask() { return wolfTask; }
    public DatabaseManager getDatabaseManager() { return databaseManager; }
    public Map<String, Double> getLivePrices() { return livePrices; }
    public Map<String, String> getLiveTrends() { return liveTrends; }
    public Map<String, Double> getLivePercents() { return livePercents; }
    public List<TopInvestor> getTopInvestors() { return topInvestors; }
    public List<TopTrader> getTopTraders() { return topTraders; }
    public long getNextMarketUpdate() { return nextMarketUpdate; }
}
