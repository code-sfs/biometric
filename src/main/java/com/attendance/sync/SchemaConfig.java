package com.attendance.sync;

import java.util.Properties;

/**
 * Per-school table/column mapping for biometric punch sync.
 */
public class SchemaConfig {

    private final String tableName;
    private final String machineColumn;
    private final String cardColumn;
    private final String punchTimeColumn;
    private final String isSyncColumn;
    private final String syncedValue;
    private final String unsyncedValues;

    public SchemaConfig(Properties config) {
        this.tableName = config.getProperty("db.table", "Tran_MachineRawPunch");
        this.machineColumn = config.getProperty("db.column.machine", "MachineNo");
        this.cardColumn = config.getProperty("db.column.card", "CardNo");
        this.punchTimeColumn = config.getProperty("db.column.punch_time", "PunchDatetime");
        this.isSyncColumn = config.getProperty("db.column.is_sync", "IsSync");
        this.syncedValue = config.getProperty("db.column.is_sync.synced_value", "1");
        this.unsyncedValues = config.getProperty("db.column.is_sync.unsynced_values", "0,NULL");
    }

    public String getTableName() {
        return tableName;
    }

    public String getMachineColumn() {
        return machineColumn;
    }

    public String getCardColumn() {
        return cardColumn;
    }

    public String getPunchTimeColumn() {
        return punchTimeColumn;
    }

    public String getIsSyncColumn() {
        return isSyncColumn;
    }

    public String getSyncedValue() {
        return syncedValue;
    }

    /**
     * Quote identifier lightly for portability.
     * Schools configure identifiers; no free-form SQL.
     */
    public String quote(String identifier) {
        return identifier;
    }

    public String buildFetchUnprocessedSql() {
        String syncCol = quote(isSyncColumn);
        return "SELECT " + quote(machineColumn) + ", " + quote(cardColumn) + ", " + quote(punchTimeColumn)
                + " FROM " + quote(tableName)
                + " WHERE (" + buildUnsyncedPredicate(syncCol) + ")"
                + " AND " + quote(punchTimeColumn) + " >= ? AND " + quote(punchTimeColumn) + " <= ?"
                + " ORDER BY " + quote(punchTimeColumn) + " ASC";
    }

    public String buildFetchByDateRangeSql() {
        return "SELECT " + quote(machineColumn) + ", " + quote(cardColumn) + ", " + quote(punchTimeColumn)
                + " FROM " + quote(tableName)
                + " WHERE " + quote(punchTimeColumn) + " >= ? AND " + quote(punchTimeColumn) + " <= ?"
                + " ORDER BY " + quote(punchTimeColumn) + " ASC";
    }

    public String buildUpdateSyncedSql() {
        return "UPDATE " + quote(tableName) + " SET " + quote(isSyncColumn) + " = ?"
                + " WHERE " + quote(punchTimeColumn) + " = ? AND " + quote(cardColumn) + " = ?"
                + " AND " + quote(machineColumn) + " = ?";
    }

    public String buildPreviewSql() {
        return "SELECT " + quote(machineColumn) + ", " + quote(cardColumn) + ", " + quote(punchTimeColumn)
                + ", " + quote(isSyncColumn)
                + " FROM " + quote(tableName)
                + " ORDER BY " + quote(punchTimeColumn) + " DESC";
    }

    /** Builds OR clauses from {@code db.column.is_sync.unsynced_values} (e.g. {@code 0,NULL}). */
    private String buildUnsyncedPredicate(String syncCol) {
        String raw = unsyncedValues == null || unsyncedValues.isBlank() ? "0,NULL" : unsyncedValues;
        StringBuilder pred = new StringBuilder();
        for (String token : raw.split(",")) {
            String v = token.trim();
            if (v.isEmpty()) {
                continue;
            }
            if (pred.length() > 0) {
                pred.append(" OR ");
            }
            if ("NULL".equalsIgnoreCase(v)) {
                pred.append(syncCol).append(" IS NULL");
            } else if (v.matches("-?\\d+(\\.\\d+)?")) {
                // Match both numeric and string storage of the same flag (e.g. 0 and '0')
                pred.append(syncCol).append(" = ").append(v)
                        .append(" OR ").append(syncCol).append(" = '").append(v).append("'");
            } else {
                String safe = v.replace("'", "''");
                pred.append(syncCol).append(" = '").append(safe).append("'");
            }
        }
        if (pred.length() == 0) {
            return syncCol + " IS NULL OR " + syncCol + " = 0 OR " + syncCol + " = '0'";
        }
        return pred.toString();
    }
}
