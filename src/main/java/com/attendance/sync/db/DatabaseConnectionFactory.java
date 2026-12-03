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
        String host = db.getHost();
        String port = db.getPort();
        String name = db.getDatabaseName();

        return switch (engine) {
            case SQLSERVER -> String.format(
                    "jdbc:sqlserver://%s:%s;databaseName=%s;encrypt=false;trustServerCertificate=true;loginTimeout=30;",
                    host, port, name);
            case MYSQL -> String.format(
                    "jdbc:mysql://%s:%s/%s?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC",
                    host, port, name);
            case POSTGRESQL -> String.format(
                    "jdbc:postgresql://%s:%s/%s",
                    host, port, name);
        };
    }

    /** Server-level URL (no school database) for listing / creating databases. */
    public static String buildServerUrl(DatabaseConfig db) {
        DbEngine engine = db.getEngine();
        String host = db.getHost();
        String port = db.getPort();

        return switch (engine) {
            case SQLSERVER -> String.format(
                    "jdbc:sqlserver://%s:%s;databaseName=master;encrypt=false;trustServerCertificate=true;loginTimeout=30;",
                    host, port);
            case MYSQL -> String.format(
                    "jdbc:mysql://%s:%s/?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC",
                    host, port);
            case POSTGRESQL -> String.format(
                    "jdbc:postgresql://%s:%s/postgres",
                    host, port);
        };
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

    private static void loadDriver(DbEngine engine) throws SQLException {
        try {
            Class.forName(engine.getDriverClass());
        } catch (ClassNotFoundException e) {
            throw new SQLException("JDBC driver not found for " + engine.getDisplayName()
                    + ": " + e.getMessage(), e);
        }
    }
}
