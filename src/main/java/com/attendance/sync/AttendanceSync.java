package com.attendance.sync;

import com.attendance.sync.db.DatabaseConnectionFactory;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.time.Duration;
import java.util.Calendar;
import java.util.Date;
import java.util.Properties;
import java.util.logging.FileHandler;
import java.util.logging.Formatter;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * Biometric attendance synchronization engine (multi-DB + schema mapping).
 */
public class AttendanceSync implements Runnable {

    private static final Logger logger = Logger.getLogger(AttendanceSync.class.getName());

    private Properties config;
    private DatabaseConfig dbConfig;
    private SchemaConfig schemaConfig;
    private SchoolConfig schoolConfig;
    private ApiConfig apiConfig;
    private AppConfig appConfig;
    private final HttpClient httpClient;
    private volatile boolean running = true;
    private static volatile boolean loggingInitialized = false;

    public AttendanceSync() {
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(30))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        setupLogging();
        loadConfiguration();
    }

    private void setupLogging() {
        if (loggingInitialized) {
            return;
        }
        synchronized (AttendanceSync.class) {
            if (loggingInitialized) {
                return;
            }
            try {
                ConfigManager.ensureDirectories();
                // Drop any handlers left from a previous JVM reload / mistaken double-init
                for (java.util.logging.Handler h : logger.getHandlers()) {
                    logger.removeHandler(h);
                    h.close();
                }
                FileHandler fileHandler = new FileHandler(ConfigManager.logFile().toString(), true);
                fileHandler.setFormatter(new Formatter() {
                    private final SimpleDateFormat ts =
                            new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");

                    @Override
                    public synchronized String format(LogRecord record) {
                        return ts.format(new Date(record.getMillis()))
                                + " [" + record.getLevel().getName() + "] "
                                + formatMessage(record)
                                + System.lineSeparator();
                    }
                });
                logger.addHandler(fileHandler);
                logger.setUseParentHandlers(false);
                logger.setLevel(Level.INFO);
                loggingInitialized = true;
            } catch (IOException e) {
                System.err.println("Failed to setup logging: " + e.getMessage());
            }
        }
    }

    private static void applyLogLevel(String configured) {
        if (configured == null || configured.isBlank()) {
            return;
        }
        try {
            logger.setLevel(Level.parse(configured.trim().toUpperCase()));
        } catch (IllegalArgumentException ignored) {
            logger.setLevel(Level.INFO);
        }
    }

    /** Request the sync loop to stop (used by GUI Stop/Restart). */
    public void requestStop() {
        running = false;
    }

    private void loadConfiguration() {
        try {
            ConfigManager.ensureDirectories();
            config = ConfigManager.loadProperties();
            if (!ConfigManager.configFile().toFile().exists()) {
                ConfigManager.saveProperties(ConfigManager.defaultProperties());
                config = ConfigManager.loadProperties();
            }
            dbConfig = new DatabaseConfig(config);
            schemaConfig = new SchemaConfig(config);
            schoolConfig = new SchoolConfig(config);
            apiConfig = new ApiConfig(config);
            appConfig = new AppConfig(config);

            applyLogLevel(appConfig.getLogLevel());
            logger.info(Constants.LOG_CONFIG_LOADED);
            logger.info(Constants.LOG_SCHOOL_PREFIX + schoolConfig.getSchoolName());
            logger.info("Database engine: " + dbConfig.getEngine().getDisplayName());
            logger.info(Constants.LOG_DATABASE_PREFIX + dbConfig.getHost() + ":" + dbConfig.getPort());
            logger.info("Schema table: " + schemaConfig.getTableName());
        } catch (Exception e) {
            logger.severe(Constants.ERROR_CONFIG_LOAD + e.getMessage());
            throw new IllegalStateException("Failed to load configuration", e);
        }
    }

    /** Reload config from disk (e.g. after Settings save). */
    public synchronized void reloadConfiguration() {
        loadConfiguration();
    }

    public Connection getConnection() {
        try {
            Connection con = DatabaseConnectionFactory.connect(dbConfig);
            logger.info(Constants.LOG_DB_CONNECTION_SUCCESS);
            return con;
        } catch (Exception e) {
            logger.severe(Constants.LOG_DB_CONNECTION_FAILED + e.getMessage());
            if (appConfig.isDebugEnabled()) {
                e.printStackTrace();
            }
            return null;
        }
    }

    public static void main(String[] args) {
        try {
            System.out.println(Constants.CONSOLE_APP_STARTING);
            AttendanceSync app = new AttendanceSync();

            if (args.length > 0) {
                switch (args[0]) {
                    case Constants.CMD_TEST_CONNECTION -> {
                        app.testConnection();
                        return;
                    }
                    case Constants.CMD_TEST_API -> {
                        app.testApi();
                        return;
                    }
                    case Constants.CMD_HELP -> {
                        app.showHelp();
                        return;
                    }
                    default -> {
                    }
                }
            }

            Thread t = new Thread(app, "attendance-sync-loop");
            t.start();
        } catch (Exception e) {
            System.err.println(Constants.ERROR_APP_STARTUP + e.getMessage());
            e.printStackTrace();
        }
    }

    public void testConnection() {
        System.out.println("Testing database connection (" + dbConfig.getEngine().getDisplayName() + ")...");
        Connection con = getConnection();
        if (con != null) {
            System.out.println("Database connection successful!");
            try {
                con.close();
            } catch (SQLException ignored) {
            }
        } else {
            System.out.println("Database connection failed!");
        }
    }

    public void testApi() {
        System.out.println("Testing API connectivity...");
        try {
            String url = apiConfig.getPrimaryUrl() + "?school_code=" + schoolConfig.getSchoolCode();
            String response = hitServer(url);
            System.out.println("API test completed. Response: " + response);
        } catch (Exception e) {
            System.out.println("API test failed: " + e.getMessage());
        }
    }

    public void showHelp() {
        System.out.println("AttendanceSync - Biometric Attendance Synchronization System");
        System.out.println("Usage:");
        System.out.println("  java -cp AttendanceSync.jar com.attendance.sync.AttendanceSync [--test-connection|--test-api|--help]");
        System.out.println("GUI launcher (default Main-Class):");
        System.out.println("  java -jar AttendanceSync.jar");
    }

    public synchronized void fetchRecord() throws SQLException {
        Connection con = null;
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            con = getConnection();
            if (con == null) {
                logger.severe(Constants.ERROR_DB_NULL);
                return;
            }

            Date todayStart = startOfDay(new Date());
            Date todayEnd = endOfDay(new Date());
            logger.info("AUTO SYNC: today only (" + todayStart + " to " + todayEnd + ")");

            ps = con.prepareStatement(schemaConfig.buildFetchUnprocessedSql());
            ps.setTimestamp(1, new Timestamp(todayStart.getTime()));
            ps.setTimestamp(2, new Timestamp(todayEnd.getTime()));
            rs = ps.executeQuery();

            int recordCount = 0;
            int successCount = 0;
            int failedCount = 0;
            while (rs.next()) {
                recordCount++;
                try {
                    if (processRecord(rs, con)) {
                        successCount++;
                    } else {
                        failedCount++;
                    }
                } catch (Exception e) {
                    failedCount++;
                    logger.severe("Error processing record: " + e.getMessage());
                    if (appConfig.isDebugEnabled()) {
                        e.printStackTrace();
                    }
                }
            }

            if (recordCount == 0) {
                logger.info("No unprocessed records found for today");
            }
            logger.info("Sync cycle finished: total=" + recordCount
                    + " success=" + successCount + " failed=" + failedCount);
        } catch (Exception e) {
            logger.severe("Exception in fetchRecord(): " + e.getMessage());
            if (appConfig.isDebugEnabled()) {
                e.printStackTrace();
            }
        } finally {
            closeQuietly(rs, ps, con);
        }
    }

    public synchronized ManualSyncResult manualSyncByDateRange(Date startDate, Date endDate) {
        ManualSyncResult result = new ManualSyncResult();
        Date rangeStart = startOfDay(startDate);
        Date rangeEnd = endOfDay(endDate);
        if (rangeStart.after(rangeEnd)) {
            result.setErrorMessage("Start date must be on or before end date.");
            return result;
        }

        logger.info("MANUAL SYNC: " + rangeStart + " to " + rangeEnd);

        Connection con = null;
        PreparedStatement ps = null;
        ResultSet rs = null;
        try {
            con = getConnection();
            if (con == null) {
                result.setErrorMessage("Database connection failed.");
                return result;
            }

            ps = con.prepareStatement(schemaConfig.buildFetchByDateRangeSql());
            ps.setTimestamp(1, new Timestamp(rangeStart.getTime()));
            ps.setTimestamp(2, new Timestamp(rangeEnd.getTime()));
            rs = ps.executeQuery();

            int success = 0;
            int failed = 0;
            int total = 0;

            while (rs.next()) {
                total++;
                if (processRecord(rs, con)) {
                    success++;
                } else {
                    failed++;
                }
            }

            result.setTotalRecords(total);
            result.setSuccessCount(success);
            result.setFailedCount(failed);
            logger.info("MANUAL SYNC finished: total=" + total + " success=" + success + " failed=" + failed);
        } catch (Exception e) {
            logger.severe("MANUAL SYNC failed: " + e.getMessage());
            if (appConfig.isDebugEnabled()) {
                e.printStackTrace();
            }
            result.setErrorMessage(e.getMessage());
        } finally {
            closeQuietly(rs, ps, con);
        }
        return result;
    }

    private static Date startOfDay(Date d) {
        Calendar c = Calendar.getInstance();
        c.setTime(d);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTime();
    }

    private static Date endOfDay(Date d) {
        Calendar c = Calendar.getInstance();
        c.setTime(d);
        c.set(Calendar.HOUR_OF_DAY, 23);
        c.set(Calendar.MINUTE, 59);
        c.set(Calendar.SECOND, 59);
        c.set(Calendar.MILLISECOND, 997);
        return c.getTime();
    }

    private boolean processRecord(ResultSet rs, Connection con) {
        String machineId;
        String cardNo;
        String punchDateTime;
        try {
            // SELECT order is always machine, card, punch_time
            machineId = rs.getString(1);
            cardNo = rs.getString(2);
            Timestamp ts = null;
            try {
                ts = rs.getTimestamp(3);
            } catch (SQLException ignored) {
            }
            if (ts != null) {
                punchDateTime = new SimpleDateFormat(Constants.INPUT_DATE_FORMAT).format(ts);
            } else {
                punchDateTime = rs.getString(3);
            }
        } catch (SQLException e) {
            logger.severe("Error reading punch row: " + e.getMessage());
            return false;
        }

        if (punchDateTime == null) {
            logger.severe("Missing punch datetime");
            return false;
        }

        Date dateObject;
        try {
            // Accept both timestamp string styles
            String normalized = punchDateTime.length() > 19 ? punchDateTime.substring(0, 19) : punchDateTime;
            normalized = normalized.replace('T', ' ');
            dateObject = new SimpleDateFormat(Constants.INPUT_DATE_FORMAT).parse(normalized);
        } catch (Exception e) {
            logger.severe("Bad punch datetime: " + punchDateTime + " — " + e.getMessage());
            return false;
        }

        String formattedDateTime = new SimpleDateFormat(Constants.OUTPUT_DATE_FORMAT).format(dateObject);
        String formattedCardNo;
        try {
            formattedCardNo = String.format(Constants.CARD_NUMBER_FORMAT, Integer.parseInt(cardNo.trim()));
        } catch (NumberFormatException e) {
            formattedCardNo = cardNo;
        }

        // school_code is required in attendancedata (academic session) and also on the query string
        JSONObject record = new JSONObject();
        record.put("datetime", formattedDateTime);
        record.put("school_code", schoolConfig.getSchoolCode());
        record.put("biomatric_code", formattedCardNo);

        JSONArray list = new JSONArray();
        list.add(record);

        JSONObject json = new JSONObject();
        json.put("data", list);

        try {
            String url = buildURL(machineId, json);
            if (appConfig.isDebugEnabled()) {
                logger.info("API request payload: " + json.toJSONString());
            }
            String response = hitServer(url);
            ApiOutcome outcome = analyzeResponse(response);
            if (outcome.success) {
                updateDatabase(con, punchDateTime, cardNo, machineId);
                String detail = summarizeSuccessDetail(outcome.detail);
                logger.info("API success: Record marked synced for Employee " + formattedCardNo
                        + (detail != null ? " " + detail : ""));
                return true;
            }
            String reason = firstNonBlank(outcome.detail, "unknown API error");
            logger.warning("API error: Record not synced for Employee " + formattedCardNo
                    + " as " + reason);
            return false;
        } catch (IllegalArgumentException e) {
            logger.warning("API error: Record not synced for Employee " + formattedCardNo
                    + " as " + e.getMessage());
            return false;
        } catch (Exception e) {
            logger.severe("API error: Record not synced for Employee " + formattedCardNo
                    + " as " + e.getMessage());
            if (appConfig.isDebugEnabled()) {
                e.printStackTrace();
            }
            return false;
        }
    }

    private static final class ApiOutcome {
        final boolean success;
        final String detail;

        ApiOutcome(boolean success, String detail) {
            this.success = success;
            this.detail = detail;
        }
    }

    /**
     * True only when nested data.status is success. IsSync must update only then.
     */
    private ApiOutcome analyzeResponse(String response) {
        if (response == null || response.isEmpty()) {
            return new ApiOutcome(false, "empty response");
        }
        if (response.startsWith("HTTP_ERROR_")
                || "CONNECTION_FAILED".equals(response)
                || "TIMEOUT".equals(response)
                || "ERROR".equals(response)) {
            return new ApiOutcome(false, response);
        }

        String outerMessage = extractJsonStringField(response, "message");
        String dataStatus = null;
        String dataMessage = null;
        String dataReason = null;
        int dataIdx = response.indexOf("\"data\"");
        if (dataIdx >= 0) {
            String dataPart = response.substring(dataIdx);
            dataStatus = extractJsonStringField(dataPart, "status");
            dataReason = extractJsonStringField(dataPart, "reason");
            dataMessage = extractJsonStringField(dataPart, "message");
        }

        if ("success".equalsIgnoreCase(dataStatus)
                || (dataStatus == null && response.contains("\"status\":\"success\""))) {
            return new ApiOutcome(true, firstNonBlank(dataMessage, dataReason, outerMessage));
        }

        if ("failed".equalsIgnoreCase(dataStatus)
                || (dataReason != null && dataReason.toLowerCase().contains("not found"))
                || response.contains("Employee not found")) {
            return new ApiOutcome(false, firstNonBlank(dataReason, dataMessage, outerMessage, "API rejected punch"));
        }

        if (appConfig.isDebugEnabled()) {
            logger.warning("API raw response: " + response);
        }
        return new ApiOutcome(false, firstNonBlank(outerMessage, "unexpected API response"));
    }

    /** Turn API success message into short trailing detail (name + times). */
    private static String summarizeSuccessDetail(String dataMessage) {
        if (dataMessage == null || dataMessage.isBlank()) {
            return null;
        }
        String m = dataMessage.trim();
        int forIdx = m.toLowerCase().indexOf(" for ");
        if (forIdx >= 0 && forIdx + 5 < m.length()) {
            return m.substring(forIdx + 5).trim();
        }
        return m;
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        }
        return null;
    }

    /** Best-effort extraction of a JSON string field value. */
    private static String extractJsonStringField(String json, String field) {
        if (json == null || field == null) {
            return null;
        }
        String key = "\"" + field + "\"";
        int i = json.indexOf(key);
        if (i < 0) {
            return null;
        }
        int colon = json.indexOf(':', i + key.length());
        if (colon < 0) {
            return null;
        }
        int start = json.indexOf('"', colon + 1);
        if (start < 0) {
            return null;
        }
        int end = json.indexOf('"', start + 1);
        if (end < 0) {
            return null;
        }
        return json.substring(start + 1, end);
    }

    private void updateDatabase(Connection con, String punchDateTime, String cardNo, String machineId)
            throws SQLException {
        try (PreparedStatement updatePs = con.prepareStatement(schemaConfig.buildUpdateSyncedSql())) {
            updatePs.setObject(1, parseSyncedValue(schemaConfig.getSyncedValue()));
            // Prefer timestamp binding when possible
            try {
                String normalized = punchDateTime.length() > 19 ? punchDateTime.substring(0, 19) : punchDateTime;
                normalized = normalized.replace('T', ' ');
                Date parsed = new SimpleDateFormat(Constants.INPUT_DATE_FORMAT).parse(normalized);
                updatePs.setTimestamp(2, new Timestamp(parsed.getTime()));
            } catch (Exception e) {
                updatePs.setString(2, punchDateTime);
            }
            updatePs.setString(3, cardNo);
            updatePs.setString(4, machineId);
            int rowsUpdated = updatePs.executeUpdate();
            logger.info(Constants.LOG_DATABASE_UPDATED + rowsUpdated);
        }
    }

    private static Object parseSyncedValue(String raw) {
        if (raw == null) {
            return 1;
        }
        String v = raw.trim();
        if ("true".equalsIgnoreCase(v) || "false".equalsIgnoreCase(v)) {
            return Boolean.parseBoolean(v);
        }
        try {
            return Integer.parseInt(v);
        } catch (NumberFormatException e) {
            return v;
        }
    }

    private String buildURL(String machineId, JSONObject json) throws Exception {
        if (machineId == null || machineId.isEmpty() || json == null) {
            throw new IllegalArgumentException("MachineId and JSON data cannot be null or empty");
        }

        String[] configuredIds = appConfig.getMachineIds();
        boolean found = false;
        for (String id : configuredIds) {
            if (id.trim().equals(machineId)) {
                found = true;
                break;
            }
        }
        if (!found) {
            throw new IllegalArgumentException("Unknown MachineId: " + machineId
                    + ". Configured IDs: " + String.join(",", configuredIds));
        }

        String baseUrl = apiConfig.getPrimaryUrl() + "?school_code=" + schoolConfig.getSchoolCode()
                + "&attendancedata=";
        return baseUrl + URLEncoder.encode(json.toString(), StandardCharsets.UTF_8);
    }

    public String hitServer(String url) {
        try {
            logger.info("API request: " + SyncServerUrls.redactForLog(url));
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofMillis(Math.max(1000, apiConfig.getTimeout())))
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            int code = response.statusCode();
            if (code >= 200 && code < 300) {
                // Full body logged only in debug; processRecord emits one success/error line
                if (appConfig.isDebugEnabled()) {
                    logger.info("HTTP status: " + code);
                    logger.info("API response: " + response.body());
                }
                return response.body();
            }
            if (appConfig.isDebugEnabled()) {
                logger.warning("HTTP Error " + code + " body: " + response.body());
            }
            return "HTTP_ERROR_" + code;
        } catch (java.net.http.HttpTimeoutException e) {
            if (appConfig.isDebugEnabled()) {
                logger.warning("Request timeout: " + e.getMessage());
            }
            return "TIMEOUT";
        } catch (java.net.ConnectException e) {
            if (appConfig.isDebugEnabled()) {
                logger.warning("Connection failed: " + e.getMessage());
            }
            return "CONNECTION_FAILED";
        } catch (Exception e) {
            if (appConfig.isDebugEnabled()) {
                logger.severe("Unexpected error: " + e.getMessage());
                e.printStackTrace();
            }
            return "ERROR";
        }
    }

    @Override
    public void run() {
        try {
            running = true;
            while (running) {
                logger.info("======== SYNC CYCLE START ========");
                fetchRecord();
                logger.info("======== SYNC CYCLE END ========");
                if (!running || Thread.currentThread().isInterrupted()) {
                    break;
                }
                Thread.sleep(appConfig.getSleepInterval());
            }
            logger.info("AttendanceSync sync loop stopped");
        } catch (InterruptedException e) {
            logger.info("Application interrupted, shutting down gracefully...");
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            logger.severe("Application error: " + e.getMessage());
            if (appConfig.isDebugEnabled()) {
                e.printStackTrace();
            }
        }
    }

    private static void closeQuietly(ResultSet rs, PreparedStatement ps, Connection con) {
        if (rs != null) {
            try {
                rs.close();
            } catch (SQLException ignored) {
            }
        }
        if (ps != null) {
            try {
                ps.close();
            } catch (SQLException ignored) {
            }
        }
        if (con != null) {
            try {
                con.close();
            } catch (SQLException ignored) {
            }
        }
    }
}
