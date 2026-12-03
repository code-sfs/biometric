package com.attendance.sync;

import java.util.Properties;

/**
 * API configuration holder
 */
public class ApiConfig {
    private String primaryUrl;
    private int timeout;

    public ApiConfig(Properties config) {
        this.primaryUrl = config.getProperty("api.primary.url", "");
        this.timeout = Integer.parseInt(config.getProperty("api.timeout", "30000"));
    }

    public String getPrimaryUrl() { return primaryUrl; }
    public int getTimeout() { return timeout; }
}