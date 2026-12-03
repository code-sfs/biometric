import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;

/**
 * Dev-only helper for sample punch rows.
 * Not part of the school application build (lives under scripts/).
 *
 * Modes:
 *   preview — show latest rows only (no writes)
 *   update  — set IsSync=0 on existing sample machine/card rows (no insert)
 *   insert  — insert new sample rows (default)
 *   clear   — delete all rows from the punch table (asks YES)
 *
 * Usage:
 *   ./scripts/insert-sample-data.sh preview
 *   ./scripts/insert-sample-data.sh update
 *   ./scripts/insert-sample-data.sh insert
 *   ./scripts/insert-sample-data.sh clear
 *   ./scripts/insert-sample-data.sh preview /path/to/application.properties
 */
public final class SampleDataTool {

    private enum Mode { PREVIEW, UPDATE, INSERT, CLEAR }

    private static final Object[][] SAMPLE_ROWS = {
            {101, "10001", LocalDateTime.of(2026, 12, 3, 8, 8, 0)},
            {101, "10002", LocalDateTime.of(2026, 12, 3, 8, 8, 22)},
            {102, "10003", LocalDateTime.of(2026, 12, 3, 8, 7, 5)},
            {106, "00030184", LocalDateTime.of(2026, 12, 3, 8, 5, 18)},
    };

    public static void main(String[] args) throws Exception {
        ParsedArgs parsed = parseArgs(args);
        if (parsed.help) {
            printUsage();
            return;
        }

        Path propsPath = resolvePropertiesPath(parsed.propsPath);
        Properties p = loadProperties(propsPath);

        String type = p.getProperty("db.type", "sqlserver").trim().toLowerCase(Locale.ROOT);
        String host = p.getProperty("db.host", "localhost").trim();
        String port = p.getProperty("db.port", defaultPort(type)).trim();
        String dbName = p.getProperty("db.name", "Realtime").trim();
        String user = p.getProperty("db.username", "sa").trim();
        String configPass = p.getProperty("db.password", "");
        String table = p.getProperty("db.table", "Tran_MachineRawPunch").trim();
        String machineCol = p.getProperty("db.column.machine", "MachineNo").trim();
        String cardCol = p.getProperty("db.column.card", "CardNo").trim();
        String punchCol = p.getProperty("db.column.punch_time", "PunchDatetime").trim();
        String syncCol = p.getProperty("db.column.is_sync", "IsSync").trim();

        System.out.println("Mode   : " + parsed.mode.name().toLowerCase(Locale.ROOT));
        System.out.println("Config : " + propsPath.toAbsolutePath());
        System.out.println("Engine : " + type);
        System.out.println("Target : " + host + ":" + port + " / " + dbName + " / " + table);
        System.out.println("User   : " + user);
        System.out.println();

        String pass = promptPassword(user, configPass);

        loadDriver(type);
        String url = buildUrl(type, host, port, dbName);

        try (Connection con = DriverManager.getConnection(url, user, pass)) {
            switch (parsed.mode) {
                case PREVIEW -> {
                    preview(con, type, table, machineCol, cardCol, punchCol, syncCol);
                }
                case UPDATE -> {
                    con.setAutoCommit(false);
                    int updated = updateExistingSamples(con, type, table, machineCol, cardCol, punchCol, syncCol);
                    con.commit();
                    System.out.println("Updated " + updated + " existing row(s) → IsSync = 0 (no new rows).");
                    System.out.println();
                    preview(con, type, table, machineCol, cardCol, punchCol, syncCol);
                }
                case INSERT -> {
                    con.setAutoCommit(false);
                    int inserted = insertSamples(con, type, table, machineCol, cardCol, punchCol, syncCol);
                    con.commit();
                    System.out.println("Inserted " + inserted + " sample row(s) with IsSync = 0.");
                    System.out.println();
                    preview(con, type, table, machineCol, cardCol, punchCol, syncCol);
                }
                case CLEAR -> {
                    if (!confirmClear(table)) {
                        System.out.println("Clear cancelled.");
                        return;
                    }
                    con.setAutoCommit(false);
                    int deleted = clearAllRows(con, type, table);
                    con.commit();
                    System.out.println("Deleted " + deleted + " row(s) from " + table + ".");
                    System.out.println();
                    preview(con, type, table, machineCol, cardCol, punchCol, syncCol);
                }
            }
        }
    }

    private static final class ParsedArgs {
        Mode mode = Mode.INSERT;
        String propsPath;
        boolean help;
    }

    private static ParsedArgs parseArgs(String[] args) {
        ParsedArgs parsed = new ParsedArgs();
        if (args == null) {
            return parsed;
        }
        for (String raw : args) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String a = raw.trim();
            String lower = a.toLowerCase(Locale.ROOT);
            if ("-h".equals(lower) || "--help".equals(lower) || "help".equals(lower)) {
                parsed.help = true;
                continue;
            }
            if ("preview".equals(lower) || "--preview".equals(lower) || "-p".equals(lower)) {
                parsed.mode = Mode.PREVIEW;
                continue;
            }
            if ("update".equals(lower) || "--update".equals(lower) || "-u".equals(lower)) {
                parsed.mode = Mode.UPDATE;
                continue;
            }
            if ("insert".equals(lower) || "--insert".equals(lower) || "-i".equals(lower)) {
                parsed.mode = Mode.INSERT;
                continue;
            }
            if ("clear".equals(lower) || "--clear".equals(lower) || "-c".equals(lower)) {
                parsed.mode = Mode.CLEAR;
                continue;
            }
            if (parsed.propsPath == null && !lower.startsWith("-")) {
                parsed.propsPath = a;
                continue;
            }
            throw new IllegalArgumentException(
                    "Unknown argument: " + a + " (use preview|update|insert|clear and optional properties path)");
        }
        return parsed;
    }

    private static void printUsage() {
        System.out.println("Usage: ./scripts/insert-sample-data.sh [preview|update|insert|clear] [application.properties]");
        System.out.println();
        System.out.println("  preview  Show latest rows only (no writes)");
        System.out.println("  update   Reset IsSync=0 on existing sample machine/card rows (no insert)");
        System.out.println("  insert   Insert new sample rows (default), then preview");
        System.out.println("  clear    Delete ALL rows from the punch table (type YES to confirm), then preview");
        System.out.println();
        System.out.println("Examples:");
        System.out.println("  ./scripts/insert-sample-data.sh preview");
        System.out.println("  ./scripts/insert-sample-data.sh update");
        System.out.println("  ./scripts/insert-sample-data.sh insert");
        System.out.println("  ./scripts/insert-sample-data.sh clear");
        System.out.println("  ./scripts/insert-sample-data.sh preview build/dist/linux/AttendanceSync/config/application.properties");
    }

    private static boolean confirmClear(String table) throws IOException {
        String prompt = "Type YES to delete ALL rows from '" + table + "': ";
        Console console = System.console();
        String answer;
        if (console != null) {
            answer = console.readLine("%s", prompt);
        } else {
            System.out.print(prompt);
            System.out.flush();
            answer = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).readLine();
        }
        return answer != null && "YES".equals(answer.trim());
    }

    private static int clearAllRows(Connection con, String type, String table) throws Exception {
        String sql = "DELETE FROM " + quoteIdent(type, table);
        try (Statement st = con.createStatement()) {
            return st.executeUpdate(sql);
        }
    }

    private static Path resolvePropertiesPath(String explicit) {
        if (explicit != null && !explicit.isBlank()) {
            return Path.of(explicit).toAbsolutePath().normalize();
        }
        Path cwd = Path.of("").toAbsolutePath();
        Path projectConfig = cwd.resolve("config/application.properties");
        if (Files.isRegularFile(projectConfig)) {
            return projectConfig;
        }
        Path distConfig = cwd.resolve("build/dist/linux/AttendanceSync/config/application.properties");
        if (Files.isRegularFile(distConfig)) {
            return distConfig;
        }
        throw new IllegalStateException(
                "Could not find application.properties. Pass the path as an argument.");
    }

    private static Properties loadProperties(Path path) throws IOException {
        if (!Files.isRegularFile(path)) {
            throw new IOException("Properties file not found: " + path);
        }
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(path)) {
            p.load(in);
        }
        return p;
    }

    private static String promptPassword(String username, String configPassword) throws IOException {
        boolean hasConfig = configPassword != null && !configPassword.isEmpty();
        String prompt = hasConfig
                ? "Database password for '" + username + "' [Enter = use config]: "
                : "Database password for '" + username + "': ";

        Console console = System.console();
        if (console != null) {
            char[] entered = console.readPassword("%s", prompt);
            if (entered == null) {
                throw new IOException("Password entry cancelled.");
            }
            try {
                if (entered.length == 0) {
                    if (hasConfig) {
                        return configPassword;
                    }
                    throw new IOException("Password is required (config has no db.password).");
                }
                return new String(entered);
            } finally {
                Arrays.fill(entered, '\0');
            }
        }

        System.out.print(prompt);
        System.out.flush();
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String line = reader.readLine();
        if (line == null) {
            throw new IOException("Password entry cancelled.");
        }
        if (line.isEmpty()) {
            if (hasConfig) {
                return configPassword;
            }
            throw new IOException("Password is required (config has no db.password).");
        }
        return line;
    }

    private static String defaultPort(String type) {
        return switch (type) {
            case "mysql" -> "3306";
            case "postgresql", "postgres" -> "5432";
            default -> "1433";
        };
    }

    private static void loadDriver(String type) throws ClassNotFoundException {
        String driver = switch (type) {
            case "mysql" -> "com.mysql.cj.jdbc.Driver";
            case "postgresql", "postgres" -> "org.postgresql.Driver";
            default -> "com.microsoft.sqlserver.jdbc.SQLServerDriver";
        };
        Class.forName(driver);
    }

    private static String buildUrl(String type, String host, String port, String dbName) {
        return switch (type) {
            case "mysql" -> String.format(
                    "jdbc:mysql://%s:%s/%s?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC",
                    host, port, dbName);
            case "postgresql", "postgres" -> String.format(
                    "jdbc:postgresql://%s:%s/%s", host, port, dbName);
            default -> String.format(
                    "jdbc:sqlserver://%s:%s;databaseName=%s;encrypt=false;trustServerCertificate=true;loginTimeout=30;",
                    host, port, dbName);
        };
    }

    private static String quoteIdent(String type, String name) {
        return switch (type) {
            case "mysql" -> "`" + name + "`";
            case "postgresql", "postgres" -> "\"" + name + "\"";
            default -> "[" + name + "]";
        };
    }

    private static int insertSamples(Connection con, String type, String table,
                                     String machineCol, String cardCol, String punchCol, String syncCol)
            throws Exception {
        String sql = "INSERT INTO " + quoteIdent(type, table) + " ("
                + quoteIdent(type, machineCol) + ", "
                + quoteIdent(type, cardCol) + ", "
                + quoteIdent(type, punchCol) + ", "
                + quoteIdent(type, syncCol) + ") VALUES (?, ?, ?, ?)";

        try (PreparedStatement ps = con.prepareStatement(sql)) {
            for (Object[] row : SAMPLE_ROWS) {
                ps.setObject(1, row[0]);
                ps.setString(2, String.valueOf(row[1]));
                ps.setTimestamp(3, Timestamp.valueOf((LocalDateTime) row[2]));
                ps.setInt(4, 0);
                ps.addBatch();
            }
            return sumBatch(ps.executeBatch());
        }
    }

    /**
     * Reset IsSync=0 on existing rows that match sample machine + card pairs.
     * Also refreshes PunchDatetime to the sample time for that pair (last sample wins).
     * Does not insert missing rows.
     */
    private static int updateExistingSamples(Connection con, String type, String table,
                                             String machineCol, String cardCol, String punchCol, String syncCol)
            throws Exception {
        String sql = "UPDATE " + quoteIdent(type, table)
                + " SET " + quoteIdent(type, syncCol) + " = ?, "
                + quoteIdent(type, punchCol) + " = ?"
                + " WHERE " + quoteIdent(type, machineCol) + " = ?"
                + " AND " + quoteIdent(type, cardCol) + " = ?";

        // Deduplicate by machine+card so we don't run redundant updates; keep last punch time
        Set<String> seen = new LinkedHashSet<>();
        int total = 0;
        try (PreparedStatement ps = con.prepareStatement(sql)) {
            for (int i = SAMPLE_ROWS.length - 1; i >= 0; i--) {
                Object[] row = SAMPLE_ROWS[i];
                String key = row[0] + "|" + row[1];
                if (!seen.add(key)) {
                    continue;
                }
                ps.setInt(1, 0);
                ps.setTimestamp(2, Timestamp.valueOf((LocalDateTime) row[2]));
                ps.setObject(3, row[0]);
                ps.setString(4, String.valueOf(row[1]));
                int n = ps.executeUpdate();
                System.out.println("  machine=" + row[0] + " card=" + row[1]
                        + " → rows updated: " + n);
                total += n;
            }
        }
        if (total == 0) {
            System.out.println("No matching existing rows found for sample machine/card values.");
            System.out.println("Use insert mode first, or check CardNo / MachineNo in the table.");
        }
        return total;
    }

    private static int sumBatch(int[] counts) {
        int total = 0;
        for (int c : counts) {
            if (c >= 0) {
                total += c;
            } else if (c == Statement.SUCCESS_NO_INFO) {
                total += 1;
            }
        }
        return total;
    }

    private static void preview(Connection con, String type, String table,
                                String machineCol, String cardCol, String punchCol, String syncCol)
            throws Exception {
        String selectCols = quoteIdent(type, machineCol) + ", "
                + quoteIdent(type, cardCol) + ", "
                + quoteIdent(type, punchCol) + ", "
                + quoteIdent(type, syncCol);
        String fromOrder = " FROM " + quoteIdent(type, table)
                + " ORDER BY " + quoteIdent(type, punchCol) + " DESC";
        String sql = ("mysql".equals(type) || "postgresql".equals(type) || "postgres".equals(type))
                ? "SELECT " + selectCols + fromOrder + " LIMIT 20"
                : "SELECT TOP 20 " + selectCols + fromOrder;

        System.out.println("Preview (latest 20 rows):");
        System.out.println("-".repeat(72));
        try (Statement st = con.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            ResultSetMetaData md = rs.getMetaData();
            int colCount = md.getColumnCount();
            StringBuilder header = new StringBuilder();
            for (int i = 1; i <= colCount; i++) {
                if (i > 1) {
                    header.append(" | ");
                }
                header.append(pad(md.getColumnLabel(i), colWidth(i)));
            }
            System.out.println(header);
            System.out.println("-".repeat(72));

            int rows = 0;
            while (rs.next()) {
                StringBuilder line = new StringBuilder();
                for (int i = 1; i <= colCount; i++) {
                    if (i > 1) {
                        line.append(" | ");
                    }
                    Object v = rs.getObject(i);
                    line.append(pad(v == null ? "NULL" : String.valueOf(v), colWidth(i)));
                }
                System.out.println(line);
                rows++;
            }
            if (rows == 0) {
                System.out.println("(no rows)");
            }
            System.out.println("-".repeat(72));
            System.out.println("Rows shown: " + rows);
        }
    }

    private static int colWidth(int index) {
        return switch (index) {
            case 1 -> 10;
            case 2 -> 12;
            case 3 -> 22;
            default -> 8;
        };
    }

    private static String pad(String s, int width) {
        if (s.length() >= width) {
            return s.substring(0, width);
        }
        return s + " ".repeat(width - s.length());
    }
}
