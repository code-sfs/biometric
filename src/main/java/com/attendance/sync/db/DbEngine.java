package com.attendance.sync.db;

/**
 * Supported database engines (dynamic — school selects in setup).
 */
public enum DbEngine {
    SQLSERVER("sqlserver", "Microsoft SQL Server", "1433",
            "com.microsoft.sqlserver.jdbc.SQLServerDriver"),
    MYSQL("mysql", "MySQL / MariaDB", "3306",
            "com.mysql.cj.jdbc.Driver"),
    POSTGRESQL("postgresql", "PostgreSQL", "5432",
            "org.postgresql.Driver");

    private final String id;
    private final String displayName;
    private final String defaultPort;
    private final String driverClass;

    DbEngine(String id, String displayName, String defaultPort, String driverClass) {
        this.id = id;
        this.displayName = displayName;
        this.defaultPort = defaultPort;
        this.driverClass = driverClass;
    }

    public String getId() {
        return id;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getDefaultPort() {
        return defaultPort;
    }

    public String getDriverClass() {
        return driverClass;
    }

    public static DbEngine fromId(String id) {
        if (id == null || id.isBlank()) {
            return SQLSERVER;
        }
        String normalized = id.trim().toLowerCase();
        if ("mariadb".equals(normalized)) {
            return MYSQL;
        }
        for (DbEngine engine : values()) {
            if (engine.id.equals(normalized)) {
                return engine;
            }
        }
        return SQLSERVER;
    }

    @Override
    public String toString() {
        return displayName;
    }
}
