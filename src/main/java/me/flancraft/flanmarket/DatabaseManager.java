package me.flancraft.flanmarket;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;

public class DatabaseManager {

    private final FlanMarket plugin;
    private HikariDataSource dataSource;

    public DatabaseManager(FlanMarket plugin) {
        this.plugin = plugin;
    }

public void connect() {
    HikariConfig config = new HikariConfig();
    config.setDriverClassName("org.postgresql.Driver");
    config.setJdbcUrl("jdbc:postgresql://" + plugin.getConfig().getString("database.host") + ":" + plugin.getConfig().getInt("database.port") + "/" + plugin.getConfig().getString("database.name"));
    config.setUsername(plugin.getConfig().getString("database.user"));
    config.setPassword(plugin.getConfig().getString("database.password"));
    
    config.setMaximumPoolSize(15);
    config.setMinimumIdle(5);
    config.setIdleTimeout(30000);
    config.setLeakDetectionThreshold(5000); // Detecta conexiones no cerradas
    
    config.addDataSourceProperty("cachePrepStmts", "true");
    config.addDataSourceProperty("prepStmtCacheSize", "250");
    config.addDataSourceProperty("reWriteBatchedInserts", "true");

    dataSource = new HikariDataSource(config);
}

    public void disconnect() {
        if (dataSource != null && !dataSource.isClosed()) {
            dataSource.close();
        }
    }

    public Connection getConnection() throws SQLException {
        return dataSource.getConnection();
    }
}