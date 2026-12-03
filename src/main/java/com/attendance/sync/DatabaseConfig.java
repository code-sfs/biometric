package com.attendance.sync;

import com.attendance.sync.db.DbEngine;

import java.util.Properties;

/**
 * Database configuration holder (engine + connection).
 */
public class DatabaseConfig {
    private final DbEngine engine;
    private final String host;
    private final String port;
    private final String databaseName;
    private final String username;
    private final String password;

    public DatabaseConfig(Properties config) {
        this.engine = DbEngine.fromId(config.getProperty("db.type", "sqlserver"));
        this.host = config.getProperty("db.host", "localhost");
        String configuredPort = config.getProperty("db.port", "");
        this.port = (configuredPort == null || configuredPort.isBlank())
                ? engine.getDefaultPort()
                : configuredPort.trim();
        this.databaseName = config.getProperty("db.name", "Realtime");
        this.username = config.getProperty("db.username", "sa");
        this.password = config.getProperty("db.password", "");
    }

    public DatabaseConfig(DbEngine engine, String host, String port, String databaseName,
                          String username, String password) {
        this.engine = engine != null ? engine : DbEngine.SQLSERVER;
        this.host = host != null ? host : "localhost";
        this.port = (port == null || port.isBlank()) ? this.engine.getDefaultPort() : port.trim();
        this.databaseName = databaseName != null ? databaseName : "";
        this.username = username != null ? username : "";
        this.password = password != null ? password : "";
    }

    public DatabaseConfig withDatabaseName(String name) {
        return new DatabaseConfig(engine, host, port, name, username, password);
    }

    public DbEngine getEngine() {
        return engine;
    }

    public String getHost() {
        return host;
    }

    public String getPort() {
        return port;
    }

    public String getDatabaseName() {
        return databaseName;
    }

    public String getUsername() {
        return username;
    }

    public String getPassword() {
        return password;
    }
}
