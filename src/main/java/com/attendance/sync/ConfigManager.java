package com.attendance.sync;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Load/save application.properties and first-run setup marker.
 * Paths resolve under the application home (jpackage app root or folder containing the JAR).
 */
public final class ConfigManager {

    private static Path cachedHome;

    private ConfigManager() {
    }

    /**
     * Application install/home directory (contains config/ and logs/).
     */
    public static synchronized Path appHome() {
        if (cachedHome != null) {
            return cachedHome;
        }
        String override = System.getProperty("attendance.sync.home");
        if (override != null && !override.isBlank()) {
            cachedHome = Path.of(override).toAbsolutePath().normalize();
            return cachedHome;
        }
        cachedHome = detectAppHome().toAbsolutePath().normalize();
        return cachedHome;
    }

    private static Path detectAppHome() {
        try {
            URL loc = ConfigManager.class.getProtectionDomain().getCodeSource().getLocation();
            if (loc != null) {
                Path codePath = Path.of(URI.create(loc.toString())).toAbsolutePath().normalize();
                // Running from a JAR
                if (Files.isRegularFile(codePath) && codePath.getFileName().toString().endsWith(".jar")) {
                    Path parent = codePath.getParent(); // e.g. lib/app or package root
                    if (parent != null) {
                        Path lib = parent.getParent(); // lib (jpackage) or null
                        // jpackage layout: <home>/lib/app/App.jar
                        if (lib != null && "app".equalsIgnoreCase(parent.getFileName().toString())
                                && "lib".equalsIgnoreCase(lib.getFileName().toString())
                                && lib.getParent() != null) {
                            return lib.getParent();
                        }
                        // Fat JAR next to config/: <home>/AttendanceSync.jar
                        return parent;
                    }
                }
                // Running from classes directory during dev
                if (Files.isDirectory(codePath)) {
                    Path p = codePath;
                    for (int i = 0; i < 6 && p != null; i++) {
                        if (Files.isRegularFile(p.resolve("config/application.properties"))
                                || Files.isRegularFile(p.resolve("build.sh"))) {
                            return p;
                        }
                        p = p.getParent();
                    }
                }
            }
        } catch (Exception ignored) {
            // fall through
        }
        return Path.of(System.getProperty("user.dir", ".")).toAbsolutePath().normalize();
    }

    public static Path configDir() {
        return appHome().resolve("config");
    }

    public static Path configFile() {
        return configDir().resolve("application.properties");
    }

    public static Path setupMarkerFile() {
        return configDir().resolve(".setup-complete");
    }

    public static Path logsDir() {
        return appHome().resolve("logs");
    }

    public static Path logFile() {
        return logsDir().resolve("attendance-sync.log");
    }

    public static void ensureDirectories() throws IOException {
        Files.createDirectories(configDir());
        Files.createDirectories(logsDir());
    }

    public static boolean isSetupComplete() {
        Properties props = loadProperties();
        if ("true".equalsIgnoreCase(props.getProperty("setup.completed", "false"))) {
            return true;
        }
        return Files.isRegularFile(setupMarkerFile());
    }

    public static Properties loadProperties() {
        Properties props = new Properties();
        File file = configFile().toFile();
        if (!file.exists()) {
            return defaultProperties();
        }
        try (FileInputStream in = new FileInputStream(file)) {
            props.load(in);
        } catch (IOException e) {
            return defaultProperties();
        }
        return props;
    }

    public static void saveProperties(Properties props) throws IOException {
        ensureDirectories();
        try (FileOutputStream out = new FileOutputStream(configFile().toFile())) {
            props.store(out, "AttendanceSync Configuration");
        }
    }

    public static void markSetupComplete(Properties props) throws IOException {
        props.setProperty("setup.completed", "true");
        saveProperties(props);
        ensureDirectories();
        if (!Files.exists(setupMarkerFile())) {
            Files.writeString(setupMarkerFile(), "ok\n");
        }
    }

    public static Properties defaultProperties() {
        Properties p = new Properties();
        p.setProperty("db.type", "sqlserver");
        p.setProperty("db.host", "localhost");
        p.setProperty("db.port", "1433");
        p.setProperty("db.name", "Realtime");
        p.setProperty("db.username", "sa");
        p.setProperty("db.password", "");
        p.setProperty("db.table", "Tran_MachineRawPunch");
        p.setProperty("db.column.machine", "MachineNo");
        p.setProperty("db.column.card", "CardNo");
        p.setProperty("db.column.punch_time", "PunchDatetime");
        p.setProperty("db.column.is_sync", "IsSync");
        p.setProperty("db.column.is_sync.synced_value", "1");
        p.setProperty("db.column.is_sync.unsynced_values", "0,NULL");
        p.setProperty("school.code", "demo");
        p.setProperty("school.name", "Demo School");
        p.setProperty("api.primary.url", SyncServerUrls.defaultFullUrl("demo"));
        p.setProperty("api.fallback.url", "");
        p.setProperty("api.timeout", "30000");
        p.setProperty("app.sleep.interval", "60000");
        p.setProperty("app.debug.enabled", "true");
        p.setProperty("app.log.level", "INFO");
        p.setProperty("machine.ids", "101,102,103,104,105,106");
        p.setProperty("setup.completed", "false");
        return p;
    }
}
