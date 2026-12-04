package com.attendance.sync.db;

import com.attendance.sync.DatabaseConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Windows-only helpers: detect SQL Server Express TCP state and optionally enable TCP:1433.
 * JDBC cannot use Shared Memory the way sqlcmd/SSMS often do on localhost.
 */
public final class SqlServerTcpHelper {

    public enum TcpState {
        UNKNOWN,
        DISABLED_OR_NO_PORT,
        ENABLED
    }

    public static final class Diagnosis {
        public final TcpState state;
        public final String instanceName;
        public final String instanceKey;
        public final String shortLabel;
        public final String detail;
        public final boolean canOfferAutoFix;

        public Diagnosis(TcpState state, String instanceName, String instanceKey,
                         String shortLabel, String detail, boolean canOfferAutoFix) {
            this.state = state;
            this.instanceName = instanceName;
            this.instanceKey = instanceKey;
            this.shortLabel = shortLabel;
            this.detail = detail;
            this.canOfferAutoFix = canOfferAutoFix;
        }
    }

    public static final class FixResult {
        public final boolean success;
        public final String message;

        public FixResult(boolean success, String message) {
            this.success = success;
            this.message = message;
        }
    }

    private SqlServerTcpHelper() {
    }

    public static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    /**
     * After a failed SQL Server JDBC connect, explain likely TCP/Shared-Memory mismatch.
     */
    public static Diagnosis diagnose(DatabaseConfig db, Throwable error) {
        String base = DatabaseConnectionFactory.shortConnectionFailure(error);
        if (db == null || db.getEngine() != DbEngine.SQLSERVER || !isWindows()) {
            return new Diagnosis(TcpState.UNKNOWN, null, null, base, base, false);
        }

        String instance = extractInstance(db.getHost());
        if (instance == null || instance.isBlank()) {
            instance = "SQLEXPRESS"; // most school Express installs
        }

        String instanceKey = regQueryValue(
                "HKLM\\SOFTWARE\\Microsoft\\Microsoft SQL Server\\Instance Names\\SQL",
                instance);
        if (instanceKey == null || instanceKey.isBlank()) {
            String detail = base + "\n\n"
                    + "This app connects with TCP (not Shared Memory).\n"
                    + "sqlcmd with HOST\\INSTANCE can work while the app fails if TCP is off.\n\n"
                    + "Check SQL Server TCP is enabled and listening on the Port you entered.";
            return new Diagnosis(TcpState.UNKNOWN, instance, null, base, detail, false);
        }

        String ipAll = "HKLM\\SOFTWARE\\Microsoft\\Microsoft SQL Server\\"
                + instanceKey + "\\MSSQLServer\\SuperSocketNetLib\\Tcp\\IPAll";
        String enabledRaw = regQueryValue(
                "HKLM\\SOFTWARE\\Microsoft\\Microsoft SQL Server\\"
                        + instanceKey + "\\MSSQLServer\\SuperSocketNetLib\\Tcp",
                "Enabled");
        String tcpPort = regQueryValue(ipAll, "TcpPort");
        String dynamic = regQueryValue(ipAll, "TcpDynamicPorts");

        boolean tcpOff = enabledRaw == null
                || "0".equals(enabledRaw)
                || "0x0".equalsIgnoreCase(enabledRaw);
        boolean noPort = (tcpPort == null || tcpPort.isBlank())
                && (dynamic == null || dynamic.isBlank() || "0".equals(dynamic.trim()));

        if (tcpOff || noPort) {
            String shortLabel = "Could not connect — SQL Server TCP/IP is not enabled (or has no port).";
            String detail = shortLabel + "\n\n"
                    + "Detected instance: " + instance + " (" + instanceKey + ")\n"
                    + "TCP Enabled: " + (enabledRaw == null ? "unknown" : enabledRaw) + "\n"
                    + "TcpPort: " + (tcpPort == null || tcpPort.isBlank() ? "(empty)" : tcpPort) + "\n"
                    + "TcpDynamicPorts: " + (dynamic == null || dynamic.isBlank() ? "(empty)" : dynamic) + "\n\n"
                    + "Why: SSMS/sqlcmd may use Shared Memory on this PC; this app needs TCP.\n\n"
                    + "Options:\n"
                    + "1) Click “Enable TCP on port 1433” below (run the app as Administrator), then test again\n"
                    + "   with Host=localhost and Port=1433.\n"
                    + "2) Or enable TCP manually in SQL Server Configuration Manager / registry, restart\n"
                    + "   SQL Server (" + instance + "), then use Host=localhost and Port=1433.";
            return new Diagnosis(TcpState.DISABLED_OR_NO_PORT, instance, instanceKey,
                    shortLabel, detail, true);
        }

        String shortLabel = base;
        String detail = base + "\n\n"
                + "TCP looks enabled for " + instance + ".\n"
                + "TcpPort=" + tcpPort + ", TcpDynamicPorts=" + dynamic + "\n\n"
                + "Try Host=localhost and Port="
                + (tcpPort != null && !tcpPort.isBlank() ? tcpPort : "the TcpPort above")
                + " (without \\" + instance + ").\n"
                + "Also confirm username/password (SQL login, not Windows auth).";
        return new Diagnosis(TcpState.ENABLED, instance, instanceKey, shortLabel, detail, false);
    }

    /**
     * Enables TCP, sets IPAll TcpPort=1433, clears dynamic ports, restarts the instance service.
     * Requires Administrator rights.
     */
    public static FixResult enableTcpPort1433(String instanceName) {
        if (!isWindows()) {
            return new FixResult(false, "TCP auto-fix is only available on Windows.");
        }
        String instance = (instanceName == null || instanceName.isBlank()) ? "SQLEXPRESS" : instanceName.trim();
        String instanceKey = regQueryValue(
                "HKLM\\SOFTWARE\\Microsoft\\Microsoft SQL Server\\Instance Names\\SQL",
                instance);
        if (instanceKey == null || instanceKey.isBlank()) {
            return new FixResult(false, "Could not find SQL instance '" + instance
                    + "' in the registry. Is SQL Server Express installed on this PC?");
        }

        String tcpKey = "HKLM\\SOFTWARE\\Microsoft\\Microsoft SQL Server\\"
                + instanceKey + "\\MSSQLServer\\SuperSocketNetLib\\Tcp";
        String ipAll = tcpKey + "\\IPAll";
        String service = "MSSQL$" + instance;

        List<String> steps = new ArrayList<>();
        steps.add(runOk("reg", "add", tcpKey, "/v", "Enabled", "/t", "REG_DWORD", "/d", "1", "/f"));
        steps.add(runOk("reg", "add", ipAll, "/v", "TcpPort", "/t", "REG_SZ", "/d", "1433", "/f"));
        steps.add(runOk("reg", "add", ipAll, "/v", "TcpDynamicPorts", "/t", "REG_SZ", "/d", "", "/f"));

        for (String step : steps) {
            if (step != null) {
                return new FixResult(false, "Could not update registry (run AttendanceSync as Administrator).\n"
                        + step);
            }
        }

        String stop = runCapture("net", "stop", service);
        String start = runCapture("net", "start", service);
        if (start != null && start.toLowerCase(Locale.ROOT).contains("successfully")) {
            return new FixResult(true,
                    "TCP enabled on port 1433 and service " + service + " restarted.\n\n"
                            + "In the form use:\n"
                            + "  Host: localhost\n"
                            + "  Port: 1433\n"
                            + "  Username: sa (SQL login)\n"
                            + "Then click Test connection again.");
        }
        return new FixResult(false,
                "Registry updated, but service restart may have failed.\n"
                        + "Stop/start output:\n" + nullToEmpty(stop) + "\n" + nullToEmpty(start)
                        + "\nRestart SQL Server (" + instance + ") manually, then test with Host=localhost Port=1433.");
    }

    private static String extractInstance(String hostRaw) {
        if (hostRaw == null) {
            return null;
        }
        String host = hostRaw.trim().replace('/', '\\');
        int slash = host.indexOf('\\');
        if (slash > 0 && slash < host.length() - 1) {
            return host.substring(slash + 1).trim();
        }
        return null;
    }

    private static String regQueryValue(String key, String valueName) {
        try {
            ProcessBuilder pb = new ProcessBuilder("reg", "query", key, "/v", valueName);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            String output = new String(p.getInputStream().readAllBytes());
            int code = p.waitFor();
            if (code != 0) {
                return null;
            }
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

    /** @return null on success, error text on failure */
    private static String runOk(String... cmd) {
        String out = runCapture(cmd);
        // reg add prints "The operation completed successfully."
        if (out != null && out.toLowerCase(Locale.ROOT).contains("successfully")) {
            return null;
        }
        if (out == null || out.isBlank()) {
            return "Command failed: " + String.join(" ", cmd);
        }
        return out.trim();
    }

    private static String runCapture(String... cmd) {
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            String output = new String(p.getInputStream().readAllBytes());
            p.waitFor();
            return output;
        } catch (Exception e) {
            return e.getMessage();
        }
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s.trim();
    }
}
