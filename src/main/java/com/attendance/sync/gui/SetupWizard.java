package com.attendance.sync.gui;

import com.attendance.sync.ConfigManager;
import com.attendance.sync.DatabaseConfig;
import com.attendance.sync.SchemaConfig;
import com.attendance.sync.SyncServerUrls;
import com.attendance.sync.db.DatabaseConnectionFactory;
import com.attendance.sync.db.DatabaseSchemaAdmin;
import com.attendance.sync.db.DatabaseSchemaAdmin.ColumnRole;
import com.attendance.sync.db.DatabaseSchemaAdmin.ColumnSpec;
import com.attendance.sync.db.DbEngine;
import com.attendance.sync.db.SqlServerTcpHelper;
import com.attendance.sync.gui.theme.AppTheme;
import com.attendance.sync.gui.theme.Branding;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * First-run / Settings wizard with modern step-based UI.
 */
public class SetupWizard extends JDialog {

    public enum Mode { FIRST_RUN, SETTINGS }

    private final Mode mode;
    private final CardLayout cards = new CardLayout();
    private final JPanel cardPanel = new JPanel(cards);
    private final Properties props;

    private int step = 0;
    private final String[] stepNames = {
            "Welcome", "Database", "Schema", "School & API", "Review"
    };

    private JLabel stepPill;
    private JButton backButton;
    private JButton nextButton;

    // Step 2 — server connection (no database name)
    private JComboBox<DbEngine> dbTypeCombo;
    private JTextField dbHostField;
    private JTextField dbPortField;
    private JTextField dbUserField;
    private JPasswordField dbPassField;
    private JLabel dbEngineHintLabel;
    private JLabel dbTestLabel;
    private boolean serverConnected;
    private boolean schemaPreviewOk;
    private boolean apiTestOk;

    // Step 3 — database + table + mapping
    private JComboBox<String> dbSelectCombo;
    private JTextField newDbNameField;
    private JComboBox<String> tableSelectCombo;
    private JTextField newTableNameField;
    private ColumnPicker machinePicker;
    private ColumnPicker cardPicker;
    private ColumnPicker punchPicker;
    private ColumnPicker syncPicker;
    private JTextField syncedValueField;
    private JLabel schemaPreviewLabel;
    private JLabel schemaStatusLabel;

    /** Idempotency: skip DDL if this signature was already applied in this wizard session. */
    private String lastProvisionSignature = "";

    // School / API
    private JTextField schoolCodeField;
    private JTextField schoolNameField;
    private JTextField apiPrimaryField;
    private JTextField apiTimeoutField;
    private JTextField sleepField;
    private JTextField machinesField;
    private JCheckBox debugBox;
    private JLabel apiTestLabel;

    private boolean completed;
    private boolean suppressDbEvents;
    private boolean suppressTableEvents;
    private boolean suppressApiInvalidate;

    public SetupWizard(Window owner, Mode mode) {
        super(owner, mode == Mode.FIRST_RUN ? "AttendanceSync Setup" : "AttendanceSync Settings",
                ModalityType.APPLICATION_MODAL);
        this.mode = mode;
        this.props = ConfigManager.loadProperties();
        setIconImages(AppIcon.createIconList());
        buildUi();
        loadFieldsFromProps();
        setSize(780, 680);
        setMinimumSize(new Dimension(700, 580));
        setLocationRelativeTo(owner);
        showStep(0);
    }

    public boolean isCompleted() {
        return completed;
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(AppTheme.SURFACE);

        root.add(buildHeader(), BorderLayout.NORTH);

        cardPanel.setOpaque(false);
        cardPanel.setBorder(new EmptyBorder(8, 28, 8, 28));
        cardPanel.add(buildWelcomeStep(), "0");
        cardPanel.add(buildDatabaseStep(), "1");
        cardPanel.add(buildSchemaStep(), "2");
        cardPanel.add(buildSchoolApiStep(), "3");
        cardPanel.add(buildReviewStep(), "4");
        root.add(cardPanel, BorderLayout.CENTER);

        root.add(buildFooter(), BorderLayout.SOUTH);
        setContentPane(root);
    }

    private JPanel buildHeader() {
        stepPill = Branding.pill("Step 1 of " + stepNames.length + " · Welcome");
        return Branding.slimHeader(stepPill);
    }

    private JPanel buildFooter() {
        JPanel footer = new JPanel(new BorderLayout());
        footer.setBackground(AppTheme.CARD);
        footer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, AppTheme.BORDER),
                new EmptyBorder(10, 20, 10, 20)));

        backButton = AppTheme.secondaryButton("Back");
        backButton.addActionListener(e -> showStep(step - 1));

        nextButton = AppTheme.primaryButton("Continue");
        nextButton.addActionListener(e -> onNext());

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        right.setOpaque(false);
        right.add(backButton);
        right.add(nextButton);

        footer.add(right, BorderLayout.EAST);
        return footer;
    }

    private JPanel buildWelcomeStep() {
        JPanel card = AppTheme.cardPanel();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));

        JLabel title = AppTheme.titleLabel(mode == Mode.FIRST_RUN
                ? "Welcome — school setup"
                : "Update settings");
        JLabel sub = AppTheme.subtitleLabel(
                "<html>Connect to your database server, choose or create a database,<br>"
                        + "map the attendance table, then enter school sync details.</html>");

        JTextArea tips = new JTextArea(
                "• Connect to the database server (host, port, login)\n"
                        + "• Choose an existing database or create a new one\n"
                        + "• Map punch columns (or create missing ones)\n"
                        + "• Enter school and sync server details\n"
                        + "• You can change these settings later anytime");
        tips.setEditable(false);
        tips.setOpaque(false);
        tips.setFont(tips.getFont().deriveFont(13f));
        tips.setBorder(new EmptyBorder(16, 0, 0, 0));

        card.add(title);
        card.add(Box.createVerticalStrut(8));
        card.add(sub);
        card.add(Box.createVerticalStrut(12));
        card.add(tips);
        return wrapScroll(card);
    }

    private JPanel buildDatabaseStep() {
        JPanel card = AppTheme.cardPanel();
        card.setLayout(new GridBagLayout());
        GridBagConstraints g = gbc();

        addSectionLabel(card, g, 0, "Database server");
        JLabel hint = AppTheme.subtitleLabel(
                "Connect to the server first. You will pick or create the database on the next step.");
        g.gridx = 0;
        g.gridy = 1;
        g.gridwidth = 2;
        card.add(hint, g);
        g.gridwidth = 1;

        dbTypeCombo = new JComboBox<>(DbEngine.values());
        dbHostField = new JTextField(24);
        dbPortField = new JTextField(8);
        dbUserField = new JTextField(24);
        dbPassField = new JPasswordField(24);
        dbEngineHintLabel = AppTheme.subtitleLabel(" ");
        dbTestLabel = new JLabel(" ");
        dbTestLabel.setForeground(AppTheme.MUTED);

        dbTypeCombo.addActionListener(e -> {
            invalidateDbTest();
            applyEngineConnectionDefaults();
        });

        dbHostField.getDocument().addDocumentListener(simpleDoc(this::invalidateDbTest));
        dbPortField.getDocument().addDocumentListener(simpleDoc(this::invalidateDbTest));
        dbUserField.getDocument().addDocumentListener(simpleDoc(this::invalidateDbTest));
        dbPassField.getDocument().addDocumentListener(simpleDoc(this::invalidateDbTest));

        int row = 2;
        row = addField(card, g, row, "Database type", dbTypeCombo);
        g.gridx = 1;
        g.gridy = row++;
        g.fill = GridBagConstraints.HORIZONTAL;
        card.add(dbEngineHintLabel, g);
        row = addField(card, g, row, "Server name (Host)", dbHostField);
        row = addField(card, g, row, "Port", dbPortField);
        row = addField(card, g, row, "Username", dbUserField);
        row = addField(card, g, row, "Password", dbPassField);
        applyEngineConnectionDefaults();

        JButton testBtn = AppTheme.secondaryButton("Test connection");
        testBtn.addActionListener(e -> testDatabase());
        g.gridx = 1;
        g.gridy = row++;
        g.anchor = GridBagConstraints.WEST;
        card.add(testBtn, g);
        g.gridy = row;
        card.add(dbTestLabel, g);

        return wrapScroll(card);
    }

    private JPanel buildSchemaStep() {
        JPanel card = AppTheme.cardPanel();
        card.setLayout(new GridBagLayout());
        GridBagConstraints g = gbc();

        addSectionLabel(card, g, 0, "Database and table mapping");
        JLabel hint = AppTheme.subtitleLabel(
                "Choose an existing database/table or create new ones. Mapping can use existing columns or create missing ones.");
        g.gridx = 0;
        g.gridy = 1;
        g.gridwidth = 2;
        card.add(hint, g);
        g.gridwidth = 1;

        dbSelectCombo = new JComboBox<>();
        newDbNameField = new JTextField(24);
        tableSelectCombo = new JComboBox<>();
        newTableNameField = new JTextField(24);
        machinePicker = new ColumnPicker();
        cardPicker = new ColumnPicker();
        punchPicker = new ColumnPicker();
        syncPicker = new ColumnPicker();
        syncedValueField = new JTextField(8);
        schemaPreviewLabel = new JLabel(" ");
        schemaPreviewLabel.setForeground(AppTheme.MUTED);
        schemaStatusLabel = new JLabel(" ");
        schemaStatusLabel.setForeground(AppTheme.MUTED);

        dbSelectCombo.addActionListener(e -> {
            if (!suppressDbEvents) {
                invalidateSchemaTest();
                onDatabaseSelectionChanged();
            }
        });
        tableSelectCombo.addActionListener(e -> {
            if (!suppressTableEvents) {
                invalidateSchemaTest();
                onTableSelectionChanged();
            }
        });
        newDbNameField.getDocument().addDocumentListener(simpleDoc(this::invalidateSchemaTest));
        newTableNameField.getDocument().addDocumentListener(simpleDoc(this::invalidateSchemaTest));
        syncedValueField.getDocument().addDocumentListener(simpleDoc(this::invalidateSchemaTest));
        machinePicker.addChangeListener(this::invalidateSchemaTest);
        cardPicker.addChangeListener(this::invalidateSchemaTest);
        punchPicker.addChangeListener(this::invalidateSchemaTest);
        syncPicker.addChangeListener(this::invalidateSchemaTest);

        int row = 2;
        row = addField(card, g, row, "Database", dbSelectCombo);
        row = addField(card, g, row, "New database name", newDbNameField);
        row = addField(card, g, row, "Table", tableSelectCombo);
        row = addField(card, g, row, "New table name", newTableNameField);
        row = addField(card, g, row, "Machine column", machinePicker);
        row = addField(card, g, row, "Card / biometric column", cardPicker);
        row = addField(card, g, row, "Punch time column", punchPicker);
        row = addField(card, g, row, "IsSync column", syncPicker);
        row = addField(card, g, row, "Synced value", syncedValueField);

        JButton previewBtn = AppTheme.secondaryButton("Preview sample rows");
        previewBtn.addActionListener(e -> previewSchema());
        g.gridx = 1;
        g.gridy = row++;
        g.anchor = GridBagConstraints.WEST;
        card.add(previewBtn, g);
        g.gridy = row++;
        card.add(schemaPreviewLabel, g);
        g.gridy = row;
        card.add(schemaStatusLabel, g);

        updateNewDbTableVisibility();
        return wrapScroll(card);
    }

    private JPanel buildSchoolApiStep() {
        JPanel card = AppTheme.cardPanel();
        card.setLayout(new GridBagLayout());
        GridBagConstraints g = gbc();
        addSectionLabel(card, g, 0, "School and sync settings");

        schoolCodeField = new JTextField(24);
        schoolNameField = new JTextField(24);
        apiPrimaryField = new JTextField(28);
        apiTimeoutField = new JTextField(8);
        sleepField = new JTextField(8);
        machinesField = new JTextField(28);
        debugBox = new JCheckBox("Detailed activity logging");
        apiTestLabel = new JLabel(" ");
        apiTestLabel.setForeground(AppTheme.MUTED);

        schoolCodeField.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                onSchoolCodeBlur();
            }
        });
        schoolCodeField.getDocument().addDocumentListener(simpleDoc(this::invalidateApiTest));
        schoolNameField.getDocument().addDocumentListener(simpleDoc(this::invalidateApiTest));
        apiPrimaryField.getDocument().addDocumentListener(simpleDoc(this::invalidateApiTest));
        apiTimeoutField.getDocument().addDocumentListener(simpleDoc(this::invalidateApiTest));

        int row = 1;
        row = addField(card, g, row, "School code", schoolCodeField);
        row = addField(card, g, row, "School name", schoolNameField);
        row = addField(card, g, row, "Sync server", apiPrimaryField);
        row = addField(card, g, row, "Server timeout (ms)", apiTimeoutField);
        row = addField(card, g, row, "Sync interval (ms)", sleepField);
        row = addField(card, g, row, "Machine IDs", machinesField);
        g.gridx = 1;
        g.gridy = row++;
        card.add(debugBox, g);

        JButton testApi = AppTheme.secondaryButton("Test sync server");
        testApi.addActionListener(e -> testApi());
        g.gridy = row++;
        card.add(testApi, g);
        g.gridy = row;
        card.add(apiTestLabel, g);

        return wrapScroll(card);
    }

    private JPanel buildReviewStep() {
        JPanel card = AppTheme.cardPanel();
        card.setLayout(new BorderLayout(0, 12));
        card.add(AppTheme.titleLabel("Review and finish"), BorderLayout.NORTH);
        JTextArea summary = new JTextArea();
        summary.setName("reviewSummary");
        summary.setEditable(false);
        summary.setLineWrap(true);
        summary.setWrapStyleWord(true);
        summary.setBorder(new EmptyBorder(8, 8, 8, 8));
        card.add(new JScrollPane(summary), BorderLayout.CENTER);
        card.putClientProperty("summaryArea", summary);
        return wrapScroll(card);
    }

    private void refreshReview() {
        applyFieldsToProps();
        JTextArea summary = findReviewArea();
        if (summary == null) {
            return;
        }
        DbEngine engine = DbEngine.fromId(props.getProperty("db.type"));
        summary.setText(
                "Database type: " + engine.getDisplayName() + "\n"
                        + "Server: " + props.getProperty("db.host") + ":" + props.getProperty("db.port") + "\n"
                        + "Database name: " + props.getProperty("db.name") + "\n"
                        + "Table: " + props.getProperty("db.table") + "\n"
                        + "Columns: " + props.getProperty("db.column.machine") + ", "
                        + props.getProperty("db.column.card") + ", "
                        + props.getProperty("db.column.punch_time") + ", "
                        + props.getProperty("db.column.is_sync") + "\n"
                        + "School: " + props.getProperty("school.name")
                        + " (" + props.getProperty("school.code") + ")\n"
                        + "Sync server: " + SyncServerUrls.pathFromFullUrl(
                        props.getProperty("api.primary.url", "")) + "\n"
                        + "Machines: " + props.getProperty("machine.ids") + "\n"
                        + "Sync every: " + props.getProperty("app.sleep.interval") + " ms\n\n"
                        + "Click Finish to save and continue."
        );
    }

    private JTextArea findReviewArea() {
        for (Component c : cardPanel.getComponents()) {
            JTextArea found = findTextArea(c);
            if (found != null && "reviewSummary".equals(found.getName())) {
                return found;
            }
        }
        return null;
    }

    private JTextArea findTextArea(Component c) {
        if (c instanceof JTextArea ta) {
            return ta;
        }
        if (c instanceof Container container) {
            for (Component child : container.getComponents()) {
                JTextArea found = findTextArea(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private void onNext() {
        if (step < stepNames.length - 1) {
            if (step == 1 && !validateDbStep()) {
                return;
            }
            if (step == 2) {
                if (!validateSchemaContinue()) {
                    return;
                }
                if (!provisionSchemaIfNeeded()) {
                    return;
                }
            }
            if (step == 3 && !validateSchoolStep()) {
                return;
            }
            showStep(step + 1);
        } else {
            finishWizard();
        }
    }

    private void finishWizard() {
        try {
            applyFieldsToProps();
            ConfigManager.markSetupComplete(props);
            completed = true;
            dispose();
        } catch (Exception ex) {
            AppTheme.showMessage(this, "Could not save settings. Please try again.",
                    "Save error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void showStep(int newStep) {
        if (newStep < 0 || newStep >= stepNames.length) {
            return;
        }
        step = newStep;
        cards.show(cardPanel, String.valueOf(step));
        String modeLabel = mode == Mode.FIRST_RUN ? "Setup" : "Settings";
        stepPill.setText("Step " + (step + 1) + " of " + stepNames.length
                + " · " + stepNames[step] + " · " + modeLabel);
        backButton.setEnabled(step > 0);
        nextButton.setText(step == stepNames.length - 1 ? "Finish" : "Continue");
        if (step == 2) {
            refreshDatabaseListAsync();
        }
        if (step == stepNames.length - 1) {
            refreshReview();
        }
        updateContinueEnabled();
    }

    private void invalidateDbTest() {
        serverConnected = false;
        if (dbTestLabel != null) {
            dbTestLabel.setForeground(AppTheme.MUTED);
            dbTestLabel.setText(" ");
        }
        updateContinueEnabled();
    }

    private void invalidateSchemaTest() {
        schemaPreviewOk = false;
        if (schemaPreviewLabel != null) {
            schemaPreviewLabel.setForeground(AppTheme.MUTED);
            schemaPreviewLabel.setText(" ");
        }
        updateContinueEnabled();
    }

    private void invalidateApiTest() {
        if (suppressApiInvalidate) {
            return;
        }
        apiTestOk = false;
        if (apiTestLabel != null) {
            apiTestLabel.setForeground(AppTheme.MUTED);
            apiTestLabel.setText(" ");
        }
        updateContinueEnabled();
    }

    private void updateContinueEnabled() {
        if (nextButton == null) {
            return;
        }
        boolean enabled = switch (step) {
            case 0, 4 -> true;
            case 1 -> serverConnected;
            case 2 -> schemaPreviewOk;
            case 3 -> apiTestOk;
            default -> true;
        };
        nextButton.setEnabled(enabled);
    }

    private void loadFieldsFromProps() {
        dbTypeCombo.setSelectedItem(DbEngine.fromId(props.getProperty("db.type", "sqlserver")));
        dbHostField.setText(props.getProperty("db.host", "localhost"));
        dbPortField.setText(props.getProperty("db.port", "1433"));
        dbUserField.setText(props.getProperty("db.username", "sa"));
        dbPassField.setText(props.getProperty("db.password", ""));

        newDbNameField.setText(props.getProperty("db.name", "Realtime"));
        newTableNameField.setText(props.getProperty("db.table", "Tran_MachineRawPunch"));
        machinePicker.setPreferredNewName(props.getProperty("db.column.machine", "MachineNo"));
        cardPicker.setPreferredNewName(props.getProperty("db.column.card", "CardNo"));
        punchPicker.setPreferredNewName(props.getProperty("db.column.punch_time", "PunchDatetime"));
        syncPicker.setPreferredNewName(props.getProperty("db.column.is_sync", "IsSync"));
        syncedValueField.setText(props.getProperty("db.column.is_sync.synced_value", "1"));

        schoolCodeField.setText(props.getProperty("school.code", ""));
        schoolNameField.setText(props.getProperty("school.name", ""));
        String syncUrl = props.getProperty("api.primary.url", "");
        if (syncUrl == null || syncUrl.isBlank()) {
            syncUrl = SyncServerUrls.defaultFullUrl(schoolCodeField.getText());
        }
        apiPrimaryField.setText(SyncServerUrls.pathFromFullUrl(syncUrl));
        apiTimeoutField.setText(props.getProperty("api.timeout", "30000"));
        sleepField.setText(props.getProperty("app.sleep.interval", "60000"));
        machinesField.setText(props.getProperty("machine.ids", "101,102,103,104,105,106"));
        debugBox.setSelected(Boolean.parseBoolean(props.getProperty("app.debug.enabled", "true")));
    }

    private void applyFieldsToProps() {
        DbEngine engine = (DbEngine) dbTypeCombo.getSelectedItem();
        props.setProperty("db.type", engine != null ? engine.getId() : "sqlserver");
        props.setProperty("db.host", dbHostField.getText().trim());
        props.setProperty("db.port", dbPortField.getText().trim());
        props.setProperty("db.name", resolveDatabaseName());
        props.setProperty("db.username", dbUserField.getText().trim());
        props.setProperty("db.password", new String(dbPassField.getPassword()));

        props.setProperty("db.table", resolveTableName());
        props.setProperty("db.column.machine", machinePicker.resolveName("MachineNo"));
        props.setProperty("db.column.card", cardPicker.resolveName("CardNo"));
        props.setProperty("db.column.punch_time", punchPicker.resolveName("PunchDatetime"));
        props.setProperty("db.column.is_sync", syncPicker.resolveName("IsSync"));
        props.setProperty("db.column.is_sync.synced_value", syncedValueField.getText().trim().isEmpty()
                ? "1" : syncedValueField.getText().trim());
        props.setProperty("db.column.is_sync.unsynced_values", "0,NULL");

        props.setProperty("school.code", schoolCodeField.getText().trim());
        props.setProperty("school.name", schoolNameField.getText().trim());
        props.setProperty("api.primary.url", composeSyncServerUrl());
        props.setProperty("api.fallback.url", "");
        props.setProperty("api.timeout", apiTimeoutField.getText().trim());
        props.setProperty("app.sleep.interval", sleepField.getText().trim());
        props.setProperty("machine.ids", machinesField.getText().trim());
        props.setProperty("app.debug.enabled", String.valueOf(debugBox.isSelected()));
        props.setProperty("app.log.level", "INFO");
    }

    private DatabaseConfig serverConfigFromFields() {
        DbEngine engine = (DbEngine) dbTypeCombo.getSelectedItem();
        return new DatabaseConfig(
                engine,
                dbHostField.getText().trim(),
                dbPortField.getText().trim(),
                "",
                dbUserField.getText().trim(),
                new String(dbPassField.getPassword()));
    }

    private String resolveDatabaseName() {
        String selected = dbSelectCombo.getSelectedItem() == null
                ? "" : String.valueOf(dbSelectCombo.getSelectedItem());
        if (DatabaseSchemaAdmin.NEW_DATABASE.equals(selected) || selected.isBlank()) {
            return newDbNameField.getText().trim();
        }
        return selected.trim();
    }

    private String resolveTableName() {
        String selected = tableSelectCombo.getSelectedItem() == null
                ? "" : String.valueOf(tableSelectCombo.getSelectedItem());
        if (DatabaseSchemaAdmin.NEW_TABLE.equals(selected) || selected.isBlank()) {
            return newTableNameField.getText().trim();
        }
        return selected.trim();
    }

    private boolean isNewDatabaseSelected() {
        Object sel = dbSelectCombo.getSelectedItem();
        return sel != null && DatabaseSchemaAdmin.NEW_DATABASE.equals(String.valueOf(sel));
    }

    private boolean isNewTableSelected() {
        Object sel = tableSelectCombo.getSelectedItem();
        return sel != null && DatabaseSchemaAdmin.NEW_TABLE.equals(String.valueOf(sel));
    }

    private void updateNewDbTableVisibility() {
        boolean newDb = isNewDatabaseSelected() || dbSelectCombo.getItemCount() == 0;
        newDbNameField.setEnabled(newDb || isNewDatabaseSelected());
        newDbNameField.setVisible(true);
        boolean newTable = isNewTableSelected() || isNewDatabaseSelected();
        newTableNameField.setEnabled(newTable);
    }

    private void onDatabaseSelectionChanged() {
        updateNewDbTableVisibility();
        if (isNewDatabaseSelected()) {
            suppressTableEvents = true;
            tableSelectCombo.removeAllItems();
            tableSelectCombo.addItem(DatabaseSchemaAdmin.NEW_TABLE);
            tableSelectCombo.setSelectedItem(DatabaseSchemaAdmin.NEW_TABLE);
            suppressTableEvents = false;
            if (newTableNameField.getText().isBlank()) {
                newTableNameField.setText("Tran_MachineRawPunch");
            }
            applyCreateDefaultsToPickers();
            schemaStatusLabel.setText("New database — table and columns will be created on Continue.");
            schemaStatusLabel.setForeground(AppTheme.MUTED);
            return;
        }
        refreshTablesAsync();
    }

    private void onTableSelectionChanged() {
        updateNewDbTableVisibility();
        if (isNewTableSelected() || isNewDatabaseSelected()) {
            applyCreateDefaultsToPickers();
            schemaStatusLabel.setText("New table — columns will be created on Continue.");
            schemaStatusLabel.setForeground(AppTheme.MUTED);
            return;
        }
        refreshColumnsAsync();
    }

    private void applyCreateDefaultsToPickers() {
        machinePicker.setColumns(List.of(), "MachineNo");
        cardPicker.setColumns(List.of(), "CardNo");
        punchPicker.setColumns(List.of(), "PunchDatetime");
        syncPicker.setColumns(List.of(), "IsSync");
    }

    private void refreshDatabaseListAsync() {
        if (!serverConnected) {
            schemaStatusLabel.setForeground(AppTheme.DANGER);
            schemaStatusLabel.setText("Connect successfully on the previous step first.");
            return;
        }
        schemaStatusLabel.setForeground(AppTheme.MUTED);
        schemaStatusLabel.setText("Loading databases...");
        DatabaseConfig server = serverConfigFromFields();
        String preferDb = props.getProperty("db.name", newDbNameField.getText().trim());
        SwingWorker<List<String>, Void> worker = new SwingWorker<>() {
            @Override
            protected List<String> doInBackground() throws Exception {
                return DatabaseSchemaAdmin.listDatabases(server);
            }

            @Override
            protected void done() {
                try {
                    List<String> dbs = get();
                    suppressDbEvents = true;
                    dbSelectCombo.removeAllItems();
                    for (String db : dbs) {
                        dbSelectCombo.addItem(db);
                    }
                    dbSelectCombo.addItem(DatabaseSchemaAdmin.NEW_DATABASE);
                    if (preferDb != null && !preferDb.isBlank()) {
                        boolean found = false;
                        for (int i = 0; i < dbSelectCombo.getItemCount(); i++) {
                            if (preferDb.equalsIgnoreCase(dbSelectCombo.getItemAt(i))) {
                                dbSelectCombo.setSelectedIndex(i);
                                found = true;
                                break;
                            }
                        }
                        if (!found) {
                            dbSelectCombo.setSelectedItem(DatabaseSchemaAdmin.NEW_DATABASE);
                            newDbNameField.setText(preferDb);
                        }
                    } else if (dbs.isEmpty()) {
                        dbSelectCombo.setSelectedItem(DatabaseSchemaAdmin.NEW_DATABASE);
                    }
                    suppressDbEvents = false;
                    schemaStatusLabel.setForeground(AppTheme.SUCCESS);
                    schemaStatusLabel.setText("Found " + dbs.size() + " database(s).");
                    onDatabaseSelectionChanged();
                } catch (Exception ex) {
                    suppressDbEvents = false;
                    schemaStatusLabel.setForeground(AppTheme.DANGER);
                    schemaStatusLabel.setText("Could not list databases. Check permissions.");
                    suppressDbEvents = true;
                    dbSelectCombo.removeAllItems();
                    dbSelectCombo.addItem(DatabaseSchemaAdmin.NEW_DATABASE);
                    suppressDbEvents = false;
                    onDatabaseSelectionChanged();
                }
            }
        };
        worker.execute();
    }

    private void refreshTablesAsync() {
        String dbName = resolveDatabaseName();
        if (dbName.isBlank() || isNewDatabaseSelected()) {
            return;
        }
        schemaStatusLabel.setForeground(AppTheme.MUTED);
        schemaStatusLabel.setText("Loading tables...");
        DatabaseConfig db = serverConfigFromFields().withDatabaseName(dbName);
        String preferTable = props.getProperty("db.table", newTableNameField.getText().trim());
        SwingWorker<List<String>, Void> worker = new SwingWorker<>() {
            @Override
            protected List<String> doInBackground() throws Exception {
                return DatabaseSchemaAdmin.listTables(db);
            }

            @Override
            protected void done() {
                try {
                    List<String> tables = get();
                    suppressTableEvents = true;
                    tableSelectCombo.removeAllItems();
                    for (String t : tables) {
                        tableSelectCombo.addItem(t);
                    }
                    tableSelectCombo.addItem(DatabaseSchemaAdmin.NEW_TABLE);
                    boolean found = false;
                    if (preferTable != null && !preferTable.isBlank()) {
                        for (int i = 0; i < tableSelectCombo.getItemCount(); i++) {
                            if (preferTable.equalsIgnoreCase(tableSelectCombo.getItemAt(i))) {
                                tableSelectCombo.setSelectedIndex(i);
                                found = true;
                                break;
                            }
                        }
                    }
                    if (!found) {
                        if (!tables.isEmpty()) {
                            tableSelectCombo.setSelectedIndex(0);
                        } else {
                            tableSelectCombo.setSelectedItem(DatabaseSchemaAdmin.NEW_TABLE);
                        }
                    }
                    suppressTableEvents = false;
                    schemaStatusLabel.setForeground(AppTheme.SUCCESS);
                    schemaStatusLabel.setText("Found " + tables.size() + " table(s).");
                    onTableSelectionChanged();
                } catch (Exception ex) {
                    suppressTableEvents = false;
                    schemaStatusLabel.setForeground(AppTheme.DANGER);
                    schemaStatusLabel.setText("Could not list tables for this database.");
                    suppressTableEvents = true;
                    tableSelectCombo.removeAllItems();
                    tableSelectCombo.addItem(DatabaseSchemaAdmin.NEW_TABLE);
                    suppressTableEvents = false;
                    onTableSelectionChanged();
                }
            }
        };
        worker.execute();
    }

    private void refreshColumnsAsync() {
        String dbName = resolveDatabaseName();
        String table = resolveTableName();
        if (dbName.isBlank() || table.isBlank() || isNewTableSelected() || isNewDatabaseSelected()) {
            return;
        }
        schemaStatusLabel.setForeground(AppTheme.MUTED);
        schemaStatusLabel.setText("Loading columns...");
        DatabaseConfig db = serverConfigFromFields().withDatabaseName(dbName);
        SwingWorker<List<String>, Void> worker = new SwingWorker<>() {
            @Override
            protected List<String> doInBackground() throws Exception {
                return DatabaseSchemaAdmin.listColumns(db, table);
            }

            @Override
            protected void done() {
                try {
                    List<String> cols = get();
                    String machine = DatabaseSchemaAdmin.guessColumn(cols, "MachineNo", "MachineID", "DeviceId");
                    String card = DatabaseSchemaAdmin.guessColumn(cols, "CardNo", "CardNumber", "EmpCode", "BiometricId");
                    String punch = DatabaseSchemaAdmin.guessColumn(cols, "PunchDatetime", "PunchTime", "LogDate", "EventTime");
                    String sync = DatabaseSchemaAdmin.guessColumn(cols, "IsSync", "Synced", "SyncFlag");
                    machinePicker.setColumns(cols, machine);
                    cardPicker.setColumns(cols, card);
                    punchPicker.setColumns(cols, punch);
                    // Prefer create IsSync if not clearly present
                    boolean hasSync = cols.stream().anyMatch(c -> c.equalsIgnoreCase("IsSync")
                            || c.equalsIgnoreCase("Synced") || c.equalsIgnoreCase("SyncFlag"));
                    if (hasSync) {
                        syncPicker.setColumns(cols, sync);
                    } else {
                        syncPicker.setColumns(cols, "IsSync");
                        syncPicker.selectCreateNew("IsSync");
                    }
                    schemaStatusLabel.setForeground(AppTheme.SUCCESS);
                    schemaStatusLabel.setText("Mapped " + cols.size() + " column(s). Adjust if needed.");
                } catch (Exception ex) {
                    schemaStatusLabel.setForeground(AppTheme.DANGER);
                    schemaStatusLabel.setText("Could not load columns. You can still create a new table.");
                    applyCreateDefaultsToPickers();
                }
            }
        };
        worker.execute();
    }

    private boolean validateDbStep() {
        if (dbHostField.getText().isBlank()) {
            AppTheme.showMessage(this, "Host is required.",
                    "Validation", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        if (!serverConnected) {
            AppTheme.showMessage(this,
                    "Please test the connection successfully before continuing.",
                    "Validation", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        return true;
    }

    private boolean validateSchemaStep() {
        String dbName = resolveDatabaseName();
        String table = resolveTableName();
        if (dbName.isBlank()) {
            AppTheme.showMessage(this, "Database name is required.",
                    "Validation", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        if (!DatabaseSchemaAdmin.isSafeIdentifier(dbName)) {
            AppTheme.showMessage(this,
                    "Database name may only contain letters, numbers, and underscore.",
                    "Validation", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        if (table.isBlank()) {
            AppTheme.showMessage(this, "Table name is required.",
                    "Validation", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        if (!DatabaseSchemaAdmin.isSafeIdentifier(table)) {
            AppTheme.showMessage(this,
                    "Table name may only contain letters, numbers, and underscore.",
                    "Validation", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        String machine = machinePicker.resolveName("MachineNo");
        String card = cardPicker.resolveName("CardNo");
        String punch = punchPicker.resolveName("PunchDatetime");
        String sync = syncPicker.resolveName("IsSync");
        if (machine.isBlank() || card.isBlank() || punch.isBlank() || sync.isBlank()) {
            AppTheme.showMessage(this, "All mapping columns are required.",
                    "Validation", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        for (String col : List.of(machine, card, punch, sync)) {
            if (!DatabaseSchemaAdmin.isSafeIdentifier(col)) {
                AppTheme.showMessage(this,
                        "Column \"" + col + "\" may only contain letters, numbers, and underscore.",
                        "Validation", JOptionPane.WARNING_MESSAGE);
                return false;
            }
        }
        if (syncedValueField.getText().isBlank()) {
            syncedValueField.setText("1");
        }
        return true;
    }

    private boolean validateSchemaContinue() {
        if (!validateSchemaStep()) {
            return false;
        }
        if (!schemaPreviewOk) {
            AppTheme.showMessage(this,
                    "Please preview sample data successfully before continuing.",
                    "Validation", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        return true;
    }

    private boolean validateSchoolStep() {
        if (schoolCodeField.getText().isBlank()) {
            AppTheme.showMessage(this, "School code is required.",
                    "Validation", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        if (!apiTestOk) {
            AppTheme.showMessage(this,
                    "Please test the sync server successfully before continuing.",
                    "Validation", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        suppressApiInvalidate = true;
        try {
            if (apiPrimaryField.getText().isBlank()) {
                apiPrimaryField.setText(SyncServerUrls.DEFAULT_PATH);
            }
            onSchoolCodeBlur();
        } finally {
            suppressApiInvalidate = false;
        }
        return true;
    }

    private void onSchoolCodeBlur() {
        String code = schoolCodeField.getText().trim();
        if (code.isEmpty()) {
            return;
        }
        String path = SyncServerUrls.pathFromFullUrl(apiPrimaryField.getText());
        // Avoid DocumentListener wiping a successful API test when normalizing the same path
        if (!path.equals(apiPrimaryField.getText())) {
            boolean prev = suppressApiInvalidate;
            suppressApiInvalidate = true;
            try {
                apiPrimaryField.setText(path);
            } finally {
                suppressApiInvalidate = prev;
            }
        }
        // Keep props in sync for tests / review; host rebuilt from school code
        props.setProperty("school.code", code);
        props.setProperty("api.primary.url", SyncServerUrls.fullUrl(code, path));
    }

    private String composeSyncServerUrl() {
        return SyncServerUrls.fullUrl(schoolCodeField.getText().trim(), apiPrimaryField.getText().trim());
    }

    private String currentProvisionSignature() {
        return String.join("|",
                String.valueOf(dbTypeCombo.getSelectedItem()),
                dbHostField.getText().trim(),
                dbPortField.getText().trim(),
                resolveDatabaseName(),
                resolveTableName(),
                machinePicker.resolveName("MachineNo"),
                cardPicker.resolveName("CardNo"),
                punchPicker.resolveName("PunchDatetime"),
                syncPicker.resolveName("IsSync"));
    }

    /**
     * Create/alter DB, table, and columns when needed. Skips if already applied for the same signature.
     */
    private boolean provisionSchemaIfNeeded() {
        applyFieldsToProps();
        String signature = currentProvisionSignature();
        if (signature.equals(lastProvisionSignature)) {
            schemaStatusLabel.setForeground(AppTheme.SUCCESS);
            schemaStatusLabel.setText("Database objects already up to date — skipped recreate.");
            return true;
        }

        schemaStatusLabel.setForeground(AppTheme.MUTED);
        schemaStatusLabel.setText("Creating or updating database objects...");

        final DatabaseConfig server = serverConfigFromFields();
        final String dbName = resolveDatabaseName();
        final String table = resolveTableName();
        final ColumnSpec machine = new ColumnSpec(machinePicker.resolveName("MachineNo"), ColumnRole.MACHINE);
        final ColumnSpec card = new ColumnSpec(cardPicker.resolveName("CardNo"), ColumnRole.CARD);
        final ColumnSpec punch = new ColumnSpec(punchPicker.resolveName("PunchDatetime"), ColumnRole.PUNCH_TIME);
        final ColumnSpec sync = new ColumnSpec(syncPicker.resolveName("IsSync"), ColumnRole.SYNC);

        // Run synchronously so Continue only advances after success
        try {
            DatabaseSchemaAdmin.ensureSchema(server, dbName, table, machine, card, punch, sync);
            lastProvisionSignature = signature;
            schemaStatusLabel.setForeground(AppTheme.SUCCESS);
            schemaStatusLabel.setText("Database ready.");
            return true;
        } catch (Exception ex) {
            schemaStatusLabel.setForeground(AppTheme.DANGER);
            schemaStatusLabel.setText("Could not create/update database objects.");
            AppTheme.showMessage(this,
                    "Could not create or update the database/table:\n" + ex.getMessage(),
                    "Database setup", JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }

    private void applyEngineConnectionDefaults() {
        DbEngine engine = (DbEngine) dbTypeCombo.getSelectedItem();
        if (engine == null) {
            return;
        }
        if (dbHostField != null && (dbHostField.getText().isBlank()
                || "localhost".equalsIgnoreCase(dbHostField.getText().trim()))) {
            dbHostField.setText("localhost");
        }
        if (dbPortField != null && DbEngine.isKnownDefaultPort(dbPortField.getText())) {
            dbPortField.setText(engine.getDefaultPort());
        }
        if (dbUserField != null && DbEngine.isKnownDefaultUsername(dbUserField.getText())) {
            dbUserField.setText(engine.getDefaultUsername());
        }
        if (dbEngineHintLabel != null) {
            dbEngineHintLabel.setText(engine.getConnectionHint());
        }
    }

    private void testDatabase() {
        applyFieldsToProps();
        serverConnected = false;
        updateContinueEnabled();
        dbTestLabel.setForeground(AppTheme.MUTED);
        dbTestLabel.setText("Testing...");
        DatabaseConfig server = serverConfigFromFields();
        SwingWorker<SqlServerTcpHelper.Diagnosis, Void> worker = new SwingWorker<>() {
            @Override
            protected SqlServerTcpHelper.Diagnosis doInBackground() {
                try {
                    boolean ok = DatabaseConnectionFactory.testServerConnection(server);
                    if (ok) {
                        return null;
                    }
                    return SqlServerTcpHelper.diagnose(server,
                            new Exception("Connection check failed"));
                } catch (Exception ex) {
                    return SqlServerTcpHelper.diagnose(server, ex);
                }
            }

            @Override
            protected void done() {
                try {
                    SqlServerTcpHelper.Diagnosis diagnosis = get();
                    if (diagnosis == null) {
                        serverConnected = true;
                        dbTestLabel.setForeground(AppTheme.SUCCESS);
                        dbTestLabel.setText("Connected successfully — continue to choose a database");
                    } else {
                        serverConnected = false;
                        dbTestLabel.setForeground(AppTheme.DANGER);
                        dbTestLabel.setText(diagnosis.shortLabel);
                        offerSqlServerFix(server, diagnosis);
                    }
                } catch (Exception e) {
                    serverConnected = false;
                    SqlServerTcpHelper.Diagnosis diagnosis = SqlServerTcpHelper.diagnose(server, e);
                    dbTestLabel.setForeground(AppTheme.DANGER);
                    dbTestLabel.setText(diagnosis.shortLabel);
                    offerSqlServerFix(server, diagnosis);
                }
                updateContinueEnabled();
            }
        };
        worker.execute();
    }

    private void offerSqlServerFix(DatabaseConfig server, SqlServerTcpHelper.Diagnosis diagnosis) {
        if (diagnosis == null) {
            return;
        }
        if (!diagnosis.canOfferAutoFix) {
            AppTheme.showMessage(this, diagnosis.detail, "Database connection failed",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        String[] options = {"Enable TCP on port 1433", "Close"};
        int choice = JOptionPane.showOptionDialog(
                this,
                diagnosis.detail,
                "SQL Server TCP required",
                JOptionPane.DEFAULT_OPTION,
                JOptionPane.WARNING_MESSAGE,
                null,
                options,
                options[0]);
        if (choice != 0) {
            return;
        }
        dbTestLabel.setText("Enabling TCP/IP (Administrator required)...");
        SwingWorker<SqlServerTcpHelper.FixResult, Void> fixer = new SwingWorker<>() {
            @Override
            protected SqlServerTcpHelper.FixResult doInBackground() {
                return SqlServerTcpHelper.enableTcpPort1433(diagnosis.instanceName);
            }

            @Override
            protected void done() {
                try {
                    SqlServerTcpHelper.FixResult result = get();
                    AppTheme.showMessage(SetupWizard.this, result.message,
                            result.success ? "TCP enabled" : "Could not enable TCP",
                            result.success ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.ERROR_MESSAGE);
                    if (result.success) {
                        dbHostField.setText("localhost");
                        dbPortField.setText("1433");
                        dbTestLabel.setForeground(AppTheme.MUTED);
                        dbTestLabel.setText("TCP updated — click Test connection again.");
                        invalidateDbTest();
                    } else {
                        dbTestLabel.setForeground(AppTheme.DANGER);
                        dbTestLabel.setText(diagnosis.shortLabel);
                    }
                } catch (Exception e) {
                    dbTestLabel.setForeground(AppTheme.DANGER);
                    dbTestLabel.setText(diagnosis.shortLabel);
                }
            }
        };
        fixer.execute();
    }

    private void previewSchema() {
        if (!validateSchemaStep()) {
            return;
        }
        applyFieldsToProps();

        // Ensure objects exist for new DB/table so preview can run
        if (isNewDatabaseSelected() || isNewTableSelected()
                || machinePicker.isCreateNew() || cardPicker.isCreateNew()
                || punchPicker.isCreateNew() || syncPicker.isCreateNew()) {
            if (!provisionSchemaIfNeeded()) {
                return;
            }
        }

        schemaPreviewLabel.setText("Loading preview...");
        schemaPreviewOk = false;
        updateContinueEnabled();
        SwingWorker<String, Void> worker = new SwingWorker<>() {
            @Override
            protected String doInBackground() {
                try {
                    DatabaseConfig db = new DatabaseConfig(props);
                    SchemaConfig schema = new SchemaConfig(props);
                    try (Connection con = DatabaseConnectionFactory.connect(db);
                         Statement st = con.createStatement()) {
                        st.setMaxRows(5);
                        String sql = schema.buildPreviewSql();
                        String limited;
                        DbEngine engine = db.getEngine();
                        if (engine == DbEngine.SQLSERVER) {
                            limited = sql.replaceFirst("SELECT", "SELECT TOP 5");
                        } else {
                            limited = sql + " LIMIT 5";
                        }
                        try (ResultSet rs = st.executeQuery(limited)) {
                            int count = 0;
                            while (rs.next()) {
                                count++;
                            }
                            return "OK:" + count;
                        }
                    }
                } catch (Exception ex) {
                    return "ERR:" + (ex.getMessage() == null ? "" : ex.getMessage());
                }
            }

            @Override
            protected void done() {
                try {
                    String msg = get();
                    if (msg != null && msg.startsWith("OK:")) {
                        schemaPreviewOk = true;
                        schemaPreviewLabel.setForeground(AppTheme.SUCCESS);
                        schemaPreviewLabel.setText("Sample data loaded successfully (" + msg.substring(3) + " row(s)).");
                    } else {
                        schemaPreviewOk = false;
                        schemaPreviewLabel.setForeground(AppTheme.DANGER);
                        schemaPreviewLabel.setText("Could not read sample data. Check table and column names.");
                    }
                } catch (Exception e) {
                    schemaPreviewOk = false;
                    schemaPreviewLabel.setForeground(AppTheme.DANGER);
                    schemaPreviewLabel.setText("Could not read sample data. Check table and column names.");
                }
                updateContinueEnabled();
            }
        };
        worker.execute();
    }

    private void testApi() {
        applyFieldsToProps();
        apiTestOk = false;
        updateContinueEnabled();
        apiTestLabel.setText("Testing API...");
        SwingWorker<String, Void> worker = new SwingWorker<>() {
            @Override
            protected String doInBackground() {
                try {
                    String base = props.getProperty("api.primary.url", "").trim();
                    String code = props.getProperty("school.code", "").trim();
                    if (base.isEmpty()) {
                        return "EMPTY";
                    }
                    String url = base.contains("?")
                            ? base + "&school_code=" + code
                            : base + "?school_code=" + code;
                    HttpClient client = HttpClient.newBuilder()
                            .connectTimeout(Duration.ofSeconds(15))
                            .build();
                    HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                            .timeout(Duration.ofSeconds(20))
                            .GET()
                            .build();
                    HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
                    int codeHttp = resp.statusCode();
                    if (codeHttp >= 200 && codeHttp < 500) {
                        return "OK";
                    }
                    return "ERR";
                } catch (Exception ex) {
                    return "ERR";
                }
            }

            @Override
            protected void done() {
                try {
                    String msg = get();
                    if ("OK".equals(msg)) {
                        apiTestOk = true;
                        apiTestLabel.setForeground(AppTheme.SUCCESS);
                        apiTestLabel.setText("Sync server reached successfully");
                    } else if ("EMPTY".equals(msg)) {
                        apiTestOk = false;
                        apiTestLabel.setForeground(AppTheme.DANGER);
                        apiTestLabel.setText("Please enter the sync server address");
                    } else {
                        apiTestOk = false;
                        apiTestLabel.setForeground(AppTheme.DANGER);
                        apiTestLabel.setText("Could not reach the sync server. Check the address and network.");
                    }
                } catch (Exception e) {
                    apiTestOk = false;
                    apiTestLabel.setForeground(AppTheme.DANGER);
                    apiTestLabel.setText("Could not reach the sync server. Check the address and network.");
                }
                updateContinueEnabled();
            }
        };
        worker.execute();
    }

    private static GridBagConstraints gbc() {
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(6, 4, 6, 4);
        g.anchor = GridBagConstraints.WEST;
        g.fill = GridBagConstraints.HORIZONTAL;
        return g;
    }

    private static void addSectionLabel(JPanel card, GridBagConstraints g, int row, String text) {
        JLabel label = AppTheme.titleLabel(text);
        label.setFont(label.getFont().deriveFont(Font.BOLD, 18f));
        g.gridx = 0;
        g.gridy = row;
        g.gridwidth = 2;
        card.add(label, g);
        g.gridwidth = 1;
    }

    private static int addField(JPanel card, GridBagConstraints g, int row, String label, JComponent field) {
        g.gridx = 0;
        g.gridy = row;
        g.weightx = 0;
        JLabel l = new JLabel(label);
        l.setForeground(AppTheme.MUTED);
        card.add(l, g);
        g.gridx = 1;
        g.weightx = 1;
        card.add(field, g);
        return row + 1;
    }

    private static JPanel wrapScroll(JPanel inner) {
        JPanel wrap = new JPanel(new BorderLayout());
        wrap.setOpaque(false);
        JScrollPane scroll = new JScrollPane(inner);
        scroll.setBorder(null);
        scroll.getViewport().setBackground(AppTheme.SURFACE);
        wrap.add(scroll, BorderLayout.CENTER);
        Object summary = inner.getClientProperty("summaryArea");
        if (summary != null) {
            wrap.putClientProperty("summaryArea", summary);
        }
        return wrap;
    }

    private static javax.swing.event.DocumentListener simpleDoc(Runnable onChange) {
        return new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                onChange.run();
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                onChange.run();
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                onChange.run();
            }
        };
    }

}
