package com.attendance.sync.db;

import com.attendance.sync.DatabaseConfig;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Server/database discovery and idempotent create/alter for attendance punch tables.
 */
public final class DatabaseSchemaAdmin {

    public static final String NEW_DATABASE = "— New database —";
    public static final String NEW_TABLE = "— New table —";
    public static final String CREATE_COLUMN = "— Create new column —";

    private DatabaseSchemaAdmin() {
    }

    public static List<String> listDatabases(DatabaseConfig serverConfig) throws SQLException {
        try (Connection con = DatabaseConnectionFactory.connectServer(serverConfig);
             Statement st = con.createStatement()) {
            String sql = switch (serverConfig.getEngine()) {
                case SQLSERVER -> "SELECT name FROM sys.databases WHERE database_id > 4 ORDER BY name";
                case MYSQL -> "SHOW DATABASES";
                case POSTGRESQL -> "SELECT datname FROM pg_database WHERE datistemplate = false ORDER BY datname";
            };
            List<String> names = new ArrayList<>();
            try (ResultSet rs = st.executeQuery(sql)) {
                while (rs.next()) {
                    String name = rs.getString(1);
                    if (name != null && !name.isBlank() && !isSystemDatabase(serverConfig.getEngine(), name)) {
                        names.add(name);
                    }
                }
            }
            return names;
        }
    }

    public static List<String> listTables(DatabaseConfig dbConfig) throws SQLException {
        try (Connection con = DatabaseConnectionFactory.connect(dbConfig)) {
            String catalog = con.getCatalog();
            String schema = defaultSchema(dbConfig.getEngine());
            try (ResultSet rs = con.getMetaData().getTables(catalog, schema, "%", new String[]{"TABLE"})) {
                List<String> tables = new ArrayList<>();
                while (rs.next()) {
                    String name = rs.getString("TABLE_NAME");
                    if (name != null && !name.isBlank()) {
                        tables.add(name);
                    }
                }
                tables.sort(String.CASE_INSENSITIVE_ORDER);
                return tables;
            }
        }
    }

    public static List<String> listColumns(DatabaseConfig dbConfig, String table) throws SQLException {
        try (Connection con = DatabaseConnectionFactory.connect(dbConfig)) {
            String catalog = con.getCatalog();
            String schema = defaultSchema(dbConfig.getEngine());
            try (ResultSet rs = con.getMetaData().getColumns(catalog, schema, table, "%")) {
                List<String> cols = new ArrayList<>();
                while (rs.next()) {
                    String name = rs.getString("COLUMN_NAME");
                    if (name != null && !name.isBlank()) {
                        cols.add(name);
                    }
                }
                return cols;
            }
        }
    }

    /**
     * Create database if missing, create table if missing, add missing mapped columns.
     * Safe to call repeatedly — no-ops when objects already exist.
     */
    public static void ensureSchema(DatabaseConfig serverConfig,
                                    String databaseName,
                                    String tableName,
                                    ColumnSpec machine,
                                    ColumnSpec card,
                                    ColumnSpec punch,
                                    ColumnSpec sync) throws SQLException {
        ensureDatabase(serverConfig, databaseName);

        DatabaseConfig dbConfig = serverConfig.withDatabaseName(databaseName);
        try (Connection con = DatabaseConnectionFactory.connect(dbConfig)) {
            boolean tableExists = tableExists(con, dbConfig.getEngine(), tableName);
            if (!tableExists) {
                createTable(con, dbConfig.getEngine(), tableName, machine, card, punch, sync);
                return;
            }
            Set<String> existing = columnNamesLower(con, dbConfig.getEngine(), tableName);
            ensureColumn(con, dbConfig.getEngine(), tableName, machine, existing);
            ensureColumn(con, dbConfig.getEngine(), tableName, card, existing);
            ensureColumn(con, dbConfig.getEngine(), tableName, punch, existing);
            ensureColumn(con, dbConfig.getEngine(), tableName, sync, existing);
        }
    }

    public static void ensureDatabase(DatabaseConfig serverConfig, String databaseName) throws SQLException {
        if (databaseName == null || databaseName.isBlank()) {
            throw new SQLException("Database name is required");
        }
        if (!isSafeIdentifier(databaseName)) {
            throw new SQLException("Invalid database name");
        }
        List<String> existing = listDatabases(serverConfig);
        for (String name : existing) {
            if (name.equalsIgnoreCase(databaseName)) {
                return;
            }
        }
        try (Connection con = DatabaseConnectionFactory.connectServer(serverConfig);
             Statement st = con.createStatement()) {
            String sql = switch (serverConfig.getEngine()) {
                case SQLSERVER -> "CREATE DATABASE [" + databaseName + "]";
                case MYSQL -> "CREATE DATABASE `" + databaseName + "`";
                case POSTGRESQL -> "CREATE DATABASE \"" + databaseName + "\"";
            };
            st.executeUpdate(sql);
        }
    }

    private static void createTable(Connection con, DbEngine engine, String table,
                                    ColumnSpec machine, ColumnSpec card, ColumnSpec punch, ColumnSpec sync)
            throws SQLException {
        if (!isSafeIdentifier(table)
                || !isSafeIdentifier(machine.name)
                || !isSafeIdentifier(card.name)
                || !isSafeIdentifier(punch.name)
                || !isSafeIdentifier(sync.name)) {
            throw new SQLException("Invalid table or column name");
        }
        String sql = switch (engine) {
            case SQLSERVER -> "CREATE TABLE [" + table + "] ("
                    + "[" + machine.name + "] " + sqlServerType(machine.role) + ", "
                    + "[" + card.name + "] " + sqlServerType(card.role) + ", "
                    + "[" + punch.name + "] " + sqlServerType(punch.role) + ", "
                    + "[" + sync.name + "] " + sqlServerType(sync.role) + ")";
            case MYSQL -> "CREATE TABLE `" + table + "` ("
                    + "`" + machine.name + "` " + mysqlType(machine.role) + ", "
                    + "`" + card.name + "` " + mysqlType(card.role) + ", "
                    + "`" + punch.name + "` " + mysqlType(punch.role) + ", "
                    + "`" + sync.name + "` " + mysqlType(sync.role) + ")";
            case POSTGRESQL -> "CREATE TABLE \"" + table + "\" ("
                    + "\"" + machine.name + "\" " + postgresType(machine.role) + ", "
                    + "\"" + card.name + "\" " + postgresType(card.role) + ", "
                    + "\"" + punch.name + "\" " + postgresType(punch.role) + ", "
                    + "\"" + sync.name + "\" " + postgresType(sync.role) + ")";
        };
        try (Statement st = con.createStatement()) {
            st.executeUpdate(sql);
        }
    }

    private static void ensureColumn(Connection con, DbEngine engine, String table,
                                     ColumnSpec column, Set<String> existingLower) throws SQLException {
        if (existingLower.contains(column.name.toLowerCase(Locale.ROOT))) {
            return;
        }
        if (!isSafeIdentifier(table) || !isSafeIdentifier(column.name)) {
            throw new SQLException("Invalid table or column name");
        }
        String sql = switch (engine) {
            case SQLSERVER -> "ALTER TABLE [" + table + "] ADD [" + column.name + "] "
                    + sqlServerType(column.role);
            case MYSQL -> "ALTER TABLE `" + table + "` ADD `" + column.name + "` "
                    + mysqlType(column.role);
            case POSTGRESQL -> "ALTER TABLE \"" + table + "\" ADD \"" + column.name + "\" "
                    + postgresType(column.role);
        };
        try (Statement st = con.createStatement()) {
            st.executeUpdate(sql);
        }
        existingLower.add(column.name.toLowerCase(Locale.ROOT));
    }

    private static boolean tableExists(Connection con, DbEngine engine, String table) throws SQLException {
        String catalog = con.getCatalog();
        String schema = defaultSchema(engine);
        try (ResultSet rs = con.getMetaData().getTables(catalog, schema, table, new String[]{"TABLE"})) {
            if (rs.next()) {
                return true;
            }
        }
        // SQL Server / some drivers are case-sensitive on pattern — scan
        try (ResultSet rs = con.getMetaData().getTables(catalog, schema, "%", new String[]{"TABLE"})) {
            while (rs.next()) {
                String name = rs.getString("TABLE_NAME");
                if (name != null && name.equalsIgnoreCase(table)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Set<String> columnNamesLower(Connection con, DbEngine engine, String table) throws SQLException {
        Set<String> cols = new LinkedHashSet<>();
        String catalog = con.getCatalog();
        String schema = defaultSchema(engine);
        try (ResultSet rs = con.getMetaData().getColumns(catalog, schema, table, "%")) {
            while (rs.next()) {
                String name = rs.getString("COLUMN_NAME");
                if (name != null) {
                    cols.add(name.toLowerCase(Locale.ROOT));
                }
            }
        }
        if (!cols.isEmpty()) {
            return cols;
        }
        try (ResultSet rs = con.getMetaData().getColumns(catalog, schema, "%", "%")) {
            while (rs.next()) {
                String tbl = rs.getString("TABLE_NAME");
                if (tbl != null && tbl.equalsIgnoreCase(table)) {
                    String name = rs.getString("COLUMN_NAME");
                    if (name != null) {
                        cols.add(name.toLowerCase(Locale.ROOT));
                    }
                }
            }
        }
        return cols;
    }

    private static String defaultSchema(DbEngine engine) {
        return switch (engine) {
            case SQLSERVER -> "dbo";
            case MYSQL -> null;
            case POSTGRESQL -> "public";
        };
    }

    private static boolean isSystemDatabase(DbEngine engine, String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return switch (engine) {
            case SQLSERVER -> n.equals("master") || n.equals("tempdb") || n.equals("model")
                    || n.equals("msdb") || n.equals("resource");
            case MYSQL -> n.equals("information_schema") || n.equals("mysql")
                    || n.equals("performance_schema") || n.equals("sys");
            case POSTGRESQL -> n.equals("postgres") || n.equals("template0") || n.equals("template1");
        };
    }

    public static boolean isSafeIdentifier(String name) {
        return name != null && name.matches("[A-Za-z_][A-Za-z0-9_]*");
    }

    private static String sqlServerType(ColumnRole role) {
        return switch (role) {
            case MACHINE, CARD -> "NVARCHAR(64) NULL";
            case PUNCH_TIME -> "DATETIME NULL";
            case SYNC -> "INT NULL";
        };
    }

    private static String mysqlType(ColumnRole role) {
        return switch (role) {
            case MACHINE, CARD -> "VARCHAR(64) NULL";
            case PUNCH_TIME -> "DATETIME NULL";
            case SYNC -> "INT NULL";
        };
    }

    private static String postgresType(ColumnRole role) {
        return switch (role) {
            case MACHINE, CARD -> "VARCHAR(64)";
            case PUNCH_TIME -> "TIMESTAMP";
            case SYNC -> "INTEGER";
        };
    }

    /** Pick best matching column name from existing list for a default. */
    public static String guessColumn(List<String> columns, String... candidates) {
        if (columns == null || columns.isEmpty()) {
            return candidates.length > 0 ? candidates[0] : "";
        }
        for (String candidate : candidates) {
            for (String col : columns) {
                if (col.equalsIgnoreCase(candidate)) {
                    return col;
                }
            }
        }
        return columns.get(0);
    }

    public enum ColumnRole { MACHINE, CARD, PUNCH_TIME, SYNC }

    public record ColumnSpec(String name, ColumnRole role) {
    }
}
