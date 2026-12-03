package com.attendance.sync;

/**
 * Shared constants used by the sync engine.
 */
public final class Constants {

    public static final String INPUT_DATE_FORMAT = "yyyy-MM-dd HH:mm:ss";
    public static final String OUTPUT_DATE_FORMAT = "dd-MM-yyyy HH:mm:ss";
    public static final String CARD_NUMBER_FORMAT = "%08d";

    public static final String LOG_CONFIG_LOADED = "Configuration loaded successfully";
    public static final String LOG_SCHOOL_PREFIX = "School: ";
    public static final String LOG_DATABASE_PREFIX = "Database: ";
    public static final String LOG_DB_CONNECTION_SUCCESS = "Database connection successful!";
    public static final String LOG_DB_CONNECTION_FAILED = "Database connection failed: ";
    public static final String LOG_DATABASE_UPDATED = "Database updated successfully! Rows: ";

    public static final String ERROR_CONFIG_LOAD = "Error loading configuration: ";
    public static final String ERROR_DB_NULL = "Database connection is null, cannot proceed!";
    public static final String ERROR_APP_STARTUP = "Application startup failed: ";

    public static final String CONSOLE_APP_STARTING = "Starting AttendanceSync Application...";

    public static final String CMD_TEST_CONNECTION = "--test-connection";
    public static final String CMD_TEST_API = "--test-api";
    public static final String CMD_HELP = "--help";

    private Constants() {
        throw new UnsupportedOperationException("Constants class cannot be instantiated");
    }
}
