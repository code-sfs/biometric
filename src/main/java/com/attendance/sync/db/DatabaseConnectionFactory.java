package com.attendance.sync.db;

import com.attendance.sync.DatabaseConfig;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/**
 * Builds JDBC URLs and connections for the selected database engine.
 */
public final class DatabaseConnectionFactory {

    private DatabaseConnectionFactory() {
    }

    public static String buildUrl(DatabaseConfig db) {
        DbEngine engine = db.getEngine();
        String name = db.getDatabaseName();

        return switch (engine) {
            case SQLSERVER -> buildSqlServerUrl(db.getHost(), db.getPort(), name);
            case MYSQL -> String.format(
                    "jdbc:mysql://%s:%s/%s?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC",
                    db.getHost(), db.getPort(), name);
            case POSTGRESQL -> String.format(
                    "jdbc:postgresql://%s:%s/%s",
                    db.getHost(), db.getPort(), name);
        };
    }

    /** Server-level URL (no school database) for listing / creating databases. */
    public static String buildServerUrl(DatabaseConfig db) {
        DbEngine engine = db.getEngine();

        return switch (engine) {
            case SQLSERVER -> buildSqlServerUrl(db.getHost(), db.getPort(), "master");
            case MYSQL -> String.format(
                    "jdbc:mysql://%s:%s/?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC",
                    db.getHost(), db.getPort());
            case POSTGRESQL -> String.format(
                    "jdbc:postgresql://%s:%s/postgres",
                    db.getHost(), db.getPort());
        };
    }

    /**
     * Supports default instance ({@code host:port}) and named instances
     * ({@code HOST\\SQLEXPRESS}) common on school SQL Express installs.
     */
    static String buildSqlServerUrl(String hostRaw, String portRaw, String databaseName) {
        String host = hostRaw == null ? "" : hostRaw.trim();
        String port = portRaw == null ? "" : portRaw.trim();
        String dbName = (databaseName == null || databaseName.isBlank()) ? "master" : databaseName.trim();

        String instance = null;
        int slash = host.indexOf('\\');
        if (slash < 0) {
            slash = host.indexOf('/');
        }
        if (slash > 0 && slash < host.length() - 1) {
            instance = host.substring(slash + 1).trim();
            host = host.substring(0, slash).trim();
        }

        StringBuilder url = new StringBuilder("jdbc:sqlserver://");
        url.append(host);
        // Named instance: prefer instanceName (SQL Browser). Port only if user set a non-default.
        if (instance != null && !instance.isEmpty()) {
            if (!port.isEmpty() && !"1433".equals(port)) {
                url.append(':').append(port);
            }
            url.append(";instanceName=").append(instance);
        } else if (!port.isEmpty()) {
            url.append(':').append(port);
        }
        url.append(";databaseName=").append(dbName);
        url.append(";encrypt=false;trustServerCertificate=true;loginTimeout=30;");
        return url.toString();
    }

    public static Connection connect(DatabaseConfig db) throws SQLException {
        loadDriver(db.getEngine());
        return DriverManager.getConnection(buildUrl(db), db.getUsername(), db.getPassword());
    }

    public static Connection connectServer(DatabaseConfig db) throws SQLException {
        loadDriver(db.getEngine());
        return DriverManager.getConnection(buildServerUrl(db), db.getUsername(), db.getPassword());
    }

    public static boolean testServerConnection(DatabaseConfig db) throws SQLException {
        try (Connection con = connectServer(db)) {
            return con != null && con.isValid(5);
        }
    }

    /**
     * One short line for the UI label under Test connection
     * (e.g. host/port wrong, login wrong).
     */
    public static String shortConnectionFailure(Throwable error) {
        String raw = rootMessage(error);
        String lower = raw.toLowerCase();

        if (lower.contains("unknown host") || lower.contains("nodename nor servname")
                || lower.contains("name or service not known")) {
            return "Could not connect — host is wrong or not reachable.";
        }
        if (lower.contains("connect timed out") || lower.contains("connection timed out")) {
            return "Could not connect — host/port timed out (wrong host, port, or firewall).";
        }
        if (lower.contains("connection refused") || lower.contains("connect refused")
                || lower.contains("no listener") || lower.contains("failed to connect")
                || lower.contains("the tcp/ip connection to the host")
                || lower.contains("network is unreachable")
                || lower.contains("connection reset")) {
            return "Could not connect — host or port is wrong (or DB service is not running).";
        }
        if (lower.contains("login failed") || lower.contains("password authentication failed")
                || lower.contains("access denied") || lower.contains("authentication failed")
                || lower.contains("auth failed") || lower.contains("invalid authorization")) {
            return "Could not connect — username or password is wrong.";
        }
        if (lower.contains("cannot open database") || lower.contains("unknown database")
                || (lower.contains("does not exist") && lower.contains("database"))) {
            return "Could not connect — database name is wrong.";
        }
        if (lower.contains("driver") && lower.contains("not found")) {
            return "Could not connect — database driver missing for this engine.";
        }
        // Keep it short; avoid dumping JDBC stack text into the label
        return "Could not connect — check host, port, username, and password.";
    }

    private static String rootMessage(Throwable error) {
        if (error == null) {
            return "Unknown connection error";
        }
        Throwable cur = error;
        String last = error.getMessage();
        while (cur != null) {
            if (cur.getMessage() != null && !cur.getMessage().isBlank()) {
                last = cur.getMessage();
            }
            cur = cur.getCause();
        }
        return last == null || last.isBlank() ? error.toString() : last.trim();
    }

    private static void loadDriver(DbEngine engine) throws SQLException {
        try {
            Class.forName(engine.getDriverClass());
        } catch (ClassNotFoundException e) {
            throw new SQLException("JDBC driver not found for " + engine.getDisplayName()
                    + ": " + e.getMessage(), e);
        }
    }
}
