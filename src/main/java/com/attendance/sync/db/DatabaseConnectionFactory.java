package com.attendance.sync.db;

import com.attendance.sync.DatabaseConfig;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;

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
            case SQLSERVER -> sqlServerCandidateUrls(db.getHost(), db.getPort(), name).get(0);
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
            case SQLSERVER -> sqlServerCandidateUrls(db.getHost(), db.getPort(), "master").get(0);
            case MYSQL -> String.format(
                    "jdbc:mysql://%s:%s/?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC",
                    db.getHost(), db.getPort());
            case POSTGRESQL -> String.format(
                    "jdbc:postgresql://%s:%s/postgres",
                    db.getHost(), db.getPort());
        };
    }

    /**
     * Candidate JDBC URLs for SQL Server. Named instances are tried in several forms
     * because sqlcmd often uses Shared Memory on localhost while JDBC needs TCP + Browser
     * (or an explicit TCP port). On Windows we also read the instance TCP port from the registry.
     */
    static List<String> sqlServerCandidateUrls(String hostRaw, String portRaw, String databaseName) {
        String dbName = (databaseName == null || databaseName.isBlank()) ? "master" : databaseName.trim();
        String port = portRaw == null ? "" : portRaw.trim();

        ParsedHost parsed = parseHost(hostRaw);
        Set<String> hosts = new LinkedHashSet<>();
        hosts.add(parsed.host);
        // On the SQL box, computer\INSTANCE often fails in JDBC while localhost\INSTANCE works
        // (same as a successful sqlcmd -S localhost\SQLEXPRESS).
        if (parsed.instance != null) {
            hosts.add("localhost");
            hosts.add("127.0.0.1");
        }

        // Prefer explicit TCP ports first (no SQL Browser). User port + registry-discovered ports.
        Set<String> tcpPorts = new LinkedHashSet<>();
        if (!port.isEmpty() && !"1433".equals(port)) {
            tcpPorts.add(port);
        }
        if (parsed.instance != null) {
            for (String discovered : discoverSqlExpressTcpPorts(parsed.instance)) {
                tcpPorts.add(discovered);
            }
        }
        // Keep 1433 as a late fallback only
        if (!port.isEmpty()) {
            tcpPorts.add(port);
        }

        List<String> urls = new ArrayList<>();
        for (String host : hosts) {
            for (String tcpPort : tcpPorts) {
                urls.add(baseSqlServer(host + ":" + tcpPort)
                        + ";databaseName=" + dbName + sqlServerOptions());
            }
            if (parsed.instance != null) {
                urls.add(baseSqlServer(host) + ";instanceName=" + parsed.instance
                        + ";databaseName=" + dbName + sqlServerOptions());
                urls.add(baseSqlServer(host + "\\" + parsed.instance)
                        + ";databaseName=" + dbName + sqlServerOptions());
            }
        }
        if (urls.isEmpty()) {
            urls.add(baseSqlServer(parsed.host) + ";databaseName=" + dbName + sqlServerOptions());
        }
        return urls;
    }

    /**
     * Reads TCP port / dynamic port for a named instance from Windows registry.
     * Avoids depending on SQL Server Browser (which JDBC needs, but sqlcmd may not).
     */
    static List<String> discoverSqlExpressTcpPorts(String instanceName) {
        List<String> ports = new ArrayList<>();
        if (instanceName == null || instanceName.isBlank()) {
            return ports;
        }
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (!os.contains("win")) {
            return ports;
        }
        try {
            String instanceKey = regQueryValue(
                    "HKLM\\SOFTWARE\\Microsoft\\Microsoft SQL Server\\Instance Names\\SQL",
                    instanceName.trim());
            if (instanceKey == null || instanceKey.isBlank()) {
                return ports;
            }
            String ipAll = "HKLM\\SOFTWARE\\Microsoft\\Microsoft SQL Server\\"
                    + instanceKey + "\\MSSQLServer\\SuperSocketNetLib\\Tcp\\IPAll";
            String tcpPort = regQueryValue(ipAll, "TcpPort");
            String dynamic = regQueryValue(ipAll, "TcpDynamicPorts");
            if (tcpPort != null && !tcpPort.isBlank()) {
                for (String p : tcpPort.split(",")) {
                    if (!p.isBlank()) {
                        ports.add(p.trim());
                    }
                }
            }
            if (dynamic != null && !dynamic.isBlank()) {
                for (String p : dynamic.split(",")) {
                    if (!p.isBlank()) {
                        ports.add(p.trim());
                    }
                }
            }
        } catch (Exception ignored) {
            // Best-effort discovery only
        }
        return ports;
    }

    private static String regQueryValue(String key, String valueName) {
        try {
            ProcessBuilder pb = new ProcessBuilder(
                    "reg", "query", key, "/v", valueName);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            String output = new String(p.getInputStream().readAllBytes());
            int code = p.waitFor();
            if (code != 0) {
                return null;
            }
            // REG_SZ line looks like: "    TcpPort    REG_SZ    49242"
            for (String line : output.split("\\R")) {
                String trimmed = line.trim();
                if (trimmed.toLowerCase(Locale.ROOT).startsWith(valueName.toLowerCase(Locale.ROOT))) {
                    String[] parts = trimmed.split("\\s+");
                    if (parts.length >= 3) {
                        return parts[parts.length - 1].trim();
                    }
                }
            }
        } catch (Exception ignored) {
            return null;
        }
        return null;
    }

    private static String baseSqlServer(String server) {
        return "jdbc:sqlserver://" + server;
    }

    private static String sqlServerOptions() {
        return ";encrypt=false;trustServerCertificate=true;loginTimeout=15;";
    }

    private static ParsedHost parseHost(String hostRaw) {
        String host = hostRaw == null ? "" : hostRaw.trim().replace('/', '\\');
        String instance = null;
        int slash = host.indexOf('\\');
        if (slash > 0 && slash < host.length() - 1) {
            instance = host.substring(slash + 1).trim();
            host = host.substring(0, slash).trim();
        }
        return new ParsedHost(host, instance);
    }

    private static final class ParsedHost {
        final String host;
        final String instance;

        ParsedHost(String host, String instance) {
            this.host = host;
            this.instance = instance;
        }
    }

    public static Connection connect(DatabaseConfig db) throws SQLException {
        loadDriver(db.getEngine());
        if (db.getEngine() == DbEngine.SQLSERVER) {
            return openSqlServerWithFallback(db, db.getDatabaseName());
        }
        return open(db, buildUrl(db));
    }

    public static Connection connectServer(DatabaseConfig db) throws SQLException {
        loadDriver(db.getEngine());
        if (db.getEngine() == DbEngine.SQLSERVER) {
            return openSqlServerWithFallback(db, "master");
        }
        return open(db, buildServerUrl(db));
    }

    private static Connection openSqlServerWithFallback(DatabaseConfig db, String databaseName)
            throws SQLException {
        List<String> urls = sqlServerCandidateUrls(db.getHost(), db.getPort(), databaseName);
        SQLException last = null;
        for (String url : urls) {
            try {
                return open(db, url);
            } catch (SQLException ex) {
                last = ex;
            }
        }
        if (last != null) {
            throw last;
        }
        throw new SQLException("Could not connect to SQL Server");
    }

    private static Connection open(DatabaseConfig db, String url) throws SQLException {
        Properties props = new Properties();
        if (db.getUsername() != null) {
            props.setProperty("user", db.getUsername());
        }
        if (db.getPassword() != null) {
            props.setProperty("password", db.getPassword());
        }
        if (db.getEngine() == DbEngine.SQLSERVER) {
            props.setProperty("encrypt", "false");
            props.setProperty("trustServerCertificate", "true");
            props.setProperty("loginTimeout", "15");
        }
        return DriverManager.getConnection(url, props);
    }

    public static boolean testServerConnection(DatabaseConfig db) throws SQLException {
        try (Connection con = connectServer(db);
             Statement st = con.createStatement();
             ResultSet rs = st.executeQuery("SELECT 1")) {
            return rs.next();
        }
    }

    /**
     * One short line for the UI label under Test connection.
     */
    public static String shortConnectionFailure(Throwable error) {
        String raw = rootMessage(error);
        String lower = raw.toLowerCase(Locale.ROOT);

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
            return "Could not connect — username or password is wrong (use SQL login, not Windows).";
        }
        if (lower.contains("named instance") || lower.contains("instancename")
                || lower.contains("error locating server/instance")
                || lower.contains("server/instance specified")
                || lower.contains("sql server browser")
                || lower.contains("connection to the named instance")) {
            return "Could not connect — named instance not found via TCP. "
                    + "Use Host localhost\\SQLEXPRESS (same as sqlcmd), start SQL Server Browser, "
                    + "or put the Express TCP port in Port and Host=localhost only.";
        }
        if (lower.contains("cannot open database") || lower.contains("unknown database")
                || (lower.contains("does not exist") && lower.contains("database"))) {
            return "Could not connect — database name is wrong.";
        }
        if (lower.contains("driver") && lower.contains("not found")) {
            return "Could not connect — database driver missing for this engine.";
        }
        String clipped = raw.length() > 90 ? raw.substring(0, 90) + "…" : raw;
        return "Could not connect — " + clipped;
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
