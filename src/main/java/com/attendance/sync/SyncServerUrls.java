package com.attendance.sync;

/**
 * Builds sync-server URLs as {@code https://{schoolCode}.schoolforschools.ai/api/v1/{path}}.
 * UI and logs show only the path after {@code v1/}; host through {@code v1} stays in the background.
 */
public final class SyncServerUrls {

    /** Visible path after v1 (end-user facing). */
    public static final String DEFAULT_PATH = "guests/StaffBiomatricPunch";
    private static final String HOST_TEMPLATE = "https://%s.schoolforschools.ai/api/v1/";

    private SyncServerUrls() {
    }

    public static String defaultFullUrl(String schoolCode) {
        return fullUrl(schoolCode, DEFAULT_PATH);
    }

    public static String fullUrl(String schoolCode, String pathAfterV1) {
        String code = sanitizeSchoolCode(schoolCode);
        String path = normalizePath(pathAfterV1);
        return String.format(HOST_TEMPLATE, code) + path;
    }

    /**
     * Visible portion for end users: path after {@code /v1/}.
     */
    public static String pathFromFullUrl(String fullUrl) {
        if (fullUrl == null || fullUrl.isBlank()) {
            return DEFAULT_PATH;
        }
        String trimmed = fullUrl.trim();
        // Strip query for path extraction
        int q = trimmed.indexOf('?');
        String noQuery = q >= 0 ? trimmed.substring(0, q) : trimmed;

        int v1 = indexOfIgnoreCase(noQuery, "/v1/");
        if (v1 >= 0) {
            return normalizePath(noQuery.substring(v1 + 4));
        }
        if (!noQuery.contains("://")) {
            return normalizePath(noQuery);
        }
        return DEFAULT_PATH;
    }

    /**
     * Log-safe URL: hides scheme/host/api/v1, keeps path after v1 + query.
     * Example: {@code guests/StaffBiomatricPunch?school_code=qa&attendancedata=...}
     */
    public static String redactForLog(String fullUrl) {
        if (fullUrl == null || fullUrl.isBlank()) {
            return "";
        }
        String trimmed = fullUrl.trim();
        String query = "";
        int q = trimmed.indexOf('?');
        if (q >= 0) {
            query = trimmed.substring(q);
            trimmed = trimmed.substring(0, q);
        }
        String path = pathFromFullUrl(trimmed);
        return path + query;
    }

    public static String sanitizeSchoolCode(String schoolCode) {
        if (schoolCode == null || schoolCode.isBlank()) {
            return "demo";
        }
        String code = schoolCode.trim().toLowerCase();
        code = code.replaceAll("[^a-z0-9-]", "");
        if (code.isEmpty()) {
            return "demo";
        }
        return code;
    }

    public static String normalizePath(String path) {
        if (path == null || path.isBlank()) {
            return DEFAULT_PATH;
        }
        String p = path.trim();
        while (p.startsWith("/")) {
            p = p.substring(1);
        }
        // If user still pasted v1/... strip it so UI stays after v1
        if (p.toLowerCase().startsWith("v1/")) {
            p = p.substring(3);
        } else if (p.equalsIgnoreCase("v1")) {
            return DEFAULT_PATH;
        }
        while (p.startsWith("/")) {
            p = p.substring(1);
        }
        if (p.isBlank()) {
            return DEFAULT_PATH;
        }
        return p;
    }

    private static int indexOfIgnoreCase(String haystack, String needle) {
        return haystack.toLowerCase().indexOf(needle.toLowerCase());
    }
}
