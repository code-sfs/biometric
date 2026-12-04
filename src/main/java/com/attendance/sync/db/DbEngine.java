package com.attendance.sync.db;

/**
 * Supported database engines (dynamic — school selects in setup).
 */
public enum DbEngine {
    SQLSERVER("sqlserver", "Microsoft SQL Server", "1433", "sa",
            "com.microsoft.sqlserver.jdbc.SQLServerDriver"),
    MYSQL("mysql", "MySQL / MariaDB", "3306", "root",
            "com.mysql.cj.jdbc.Driver"),
    POSTGRESQL("postgresql", "PostgreSQL", "5432", "postgres",
            "org.postgresql.Driver");

    private final String id;
    private final String displayName;
    private final String defaultPort;
    private final String defaultUsername;
    private final String driverClass;

    DbEngine(String id, String displayName, String defaultPort, String defaultUsername,
             String driverClass) {
        this.id = id;
        this.displayName = displayName;
        this.defaultPort = defaultPort;
        this.defaultUsername = defaultUsername;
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

    public String getDefaultUsername() {
        return defaultUsername;
    }

    public String getDriverClass() {
        return driverClass;
    }

    /** Short setup tip shown in the UI when this engine is selected. */
    public String getConnectionHint() {
        return switch (this) {
            case SQLSERVER -> "If sqlcmd works with localhost\\SQLEXPRESS, use that Host here (not the computer name). "
                    + "Needs SQL login (sa). Express needs SQL Server Browser or the real TCP port.";
            case MYSQL -> "Defaults: host=localhost, port=3306, user=root. "
                    + "Use the MySQL/MariaDB server password for that user.";
            case POSTGRESQL -> "Defaults: host=localhost, port=5432, user=postgres. "
                    + "Use the PostgreSQL password for that role.";
        };
    }

    /** True if the value matches any engine's default port. */
    public static boolean isKnownDefaultPort(String port) {
        if (port == null || port.isBlank()) {
            return true;
        }
        String p = port.trim();
        for (DbEngine engine : values()) {
            if (engine.defaultPort.equals(p)) {
                return true;
            }
        }
        return false;
    }

    /** True if the value matches any engine's default username (or blank). */
    public static boolean isKnownDefaultUsername(String username) {
        if (username == null || username.isBlank()) {
            return true;
        }
        String u = username.trim();
        for (DbEngine engine : values()) {
            if (engine.defaultUsername.equalsIgnoreCase(u)) {
                return true;
            }
        }
        return false;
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
