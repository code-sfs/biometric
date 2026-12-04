package com.attendance.sync.gui;

import com.attendance.sync.AttendanceSync;
import com.attendance.sync.ConfigManager;
import com.attendance.sync.DatabaseConfig;
import com.attendance.sync.ManualSyncResult;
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
import javax.swing.border.TitledBorder;
import javax.swing.table.DefaultTableModel;
import javax.swing.text.DefaultCaret;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.sql.Connection;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Properties;
import java.util.Timer;
import java.util.TimerTask;

/**
 * AttendanceSync Desktop GUI Application
 * 
 * Provides a comprehensive desktop interface for managing the AttendanceSync service
 * with real-time monitoring, configuration management, and system tray integration.
 */
public class AttendanceSyncGUI extends JFrame {
    
    // Core components
    private AttendanceSync attendanceSync;
    private Thread syncThread;
    private Timer statusTimer;
    private SystemTray systemTray;
    private TrayIcon trayIcon;
    
    // Live log monitoring (poller — avoids WatchService duplicate MODIFY events)
    private Thread logWatchThread;
    private volatile boolean logMonitoringActive = false;
    /** When false, historical log replay does not bump Statistics counters. */
    private volatile boolean countCycleStatsFromLogs = false;
    private long lastLogFileSize = 0;
    private String logReadLeftover = "";
    private final java.util.LinkedHashSet<String> recentDisplayedRawLines = new java.util.LinkedHashSet<>();
    
    // GUI Components
    private JPanel mainPanel;
    private JTabbedPane tabbedPane;
    
    // Control Panel
    private JButton startButton;
    private JButton stopButton;
    private JButton restartButton;
    private JLabel statusLabel;
    private JLabel uptimeLabel;
    private JProgressBar statusProgress;
    
    // Configuration Panel — database server
    private JComboBox<DbEngine> dbTypeCombo;
    private JTextField dbHostField;
    private JTextField dbPortField;
    private JTextField dbUsernameField;
    private JPasswordField dbPasswordField;
    private JButton configTestDbButton;
    private JLabel configDbTestLabel;
    private JLabel configDbEngineHintLabel;

    // Configuration Panel — schema mapping (dropdowns)
    private JComboBox<String> configDbSelectCombo;
    private JTextField configNewDbNameField;
    private JComboBox<String> configTableSelectCombo;
    private JTextField configNewTableNameField;
    private ColumnPicker configMachinePicker;
    private ColumnPicker configCardPicker;
    private ColumnPicker configPunchPicker;
    private ColumnPicker configSyncPicker;
    private JTextField configSyncedValueField;
    private JButton configPreviewButton;
    private JLabel configSchemaPreviewLabel;
    private JLabel configSchemaStatusLabel;
    private boolean suppressConfigDbEvents;
    private boolean suppressConfigTableEvents;

    // Configuration Panel — school / API / app
    private JTextField schoolCodeField;
    private JTextField schoolNameField;
    private JTextField apiPrimaryField;
    private JTextField apiTimeoutField;
    private JTextField sleepIntervalField;
    private JTextField machineIdsField;
    private JCheckBox debugEnabledBox;
    private JButton configTestApiButton;
    private JLabel configApiTestLabel;

    // Manual sync tab
    private JTextField manualSyncStartField;
    private JTextField manualSyncEndField;
    private JButton manualSyncRunButton;
    private JProgressBar manualSyncProgress;
    private JTextArea manualSyncStatusArea;
    
    // Monitoring Panel
    private JTextArea logTextArea;
    private JScrollPane logScrollPane;
    private JTable statsTable;
    private DefaultTableModel statsTableModel;
    private JLabel serviceRuntimeLabel;
    
    // Configuration edit mode
    private boolean configEditMode = false;
    private JButton configEditButton;
    private JButton configUpdateButton;
    private JButton configCancelButton;
    private java.util.List<JComponent> configEditableFields = new java.util.ArrayList<>();
    private boolean configDbTestOk;
    private boolean configPreviewOk;
    private boolean configApiTestOk;
    
    // Status variables
    private boolean isServiceRunning = false;
    private long serviceStartTime = 0;
    private int syncCount = 0;
    private int successCount = 0;
    private int errorCount = 0;
    private boolean isServerMode = false;
    
    // Colors and fonts (modern theme)
    private static final Color PRIMARY_COLOR = AppTheme.PRIMARY;
    private static final Color SUCCESS_COLOR = AppTheme.SUCCESS;
    private static final Color ERROR_COLOR = AppTheme.DANGER;
    private static final Color WARNING_COLOR = AppTheme.WARNING;
    private static final Font HEADER_FONT = new Font("SansSerif", Font.BOLD, 14);
    private static final Font NORMAL_FONT = new Font("SansSerif", Font.PLAIN, 12);
    
    public AttendanceSyncGUI() {
        this(false); // Default: not server mode
    }
    
    public AttendanceSyncGUI(boolean serverMode) {
        this.isServerMode = serverMode;
        
        // Set the application name for the taskbar and window manager
        System.setProperty("java.awt.Window.locationByPlatform", "true");
        
        // For Windows - set taskbar grouping
        if (System.getProperty("os.name").toLowerCase().contains("windows")) {
            System.setProperty("swing.useSystemUIFeedback", "true");
            // This helps with Windows taskbar identification
            System.setProperty("awt.useSystemAAFontSettings", "on");
        }
        
        // For Linux window managers
        if (System.getProperty("os.name").toLowerCase().contains("linux")) {
            // Set WM_CLASS property for Linux window managers
            try {
                Class<?> xToolkit = Class.forName("sun.awt.X11.XToolkit");
                java.lang.reflect.Field awtAppClassNameField = xToolkit.getDeclaredField("awtAppClassName");
                awtAppClassNameField.setAccessible(true);
                awtAppClassNameField.set(null, "AttendanceSync");
            } catch (Exception e) {
                // Ignore if not available
            }
        }
        
        initializeGUI();
        loadConfiguration();
        setupSystemTray();
        startStatusTimer();
        startLiveLogMonitoring();
        
        if (serverMode) {
            appendLog("🖥️ Started in Server Mode - Enhanced protection enabled");
            appendLog("📌 GUI will remain visible for monitoring and control");
        }
    }
    
    private void initializeGUI() {
        // Set up the main window
        setTitle("AttendanceSync - Live Monitor");
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        setSize(1000, 700);
        setLocationRelativeTo(null);
        
        // Set application name for taskbar - try multiple approaches
        setName("AttendanceSync");
        
        // Set application icon
        try {
            setIconImages(AppIcon.createIconList());
        } catch (Exception e) {
            System.err.println("Could not load application icon: " + e.getMessage());
        }
        
        // Handle window closing
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                if (isServerMode) {
                    // Server mode - show enhanced protection dialog
                    int option = AppTheme.showConfirm(AttendanceSyncGUI.this, "⚠️ SERVER MODE - Application is running continuously!\n\n" +
                        "Closing this window will stop the attendance synchronization service.\n" +
                        "This may cause data loss and interrupt biometric sync operations.\n\n" +
                        "Do you want to:\n\n" +
                        "• Minimize to system tray (Keep running - RECOMMENDED)\n" +
                        "• Force stop and exit (⚠️ WARNING: May cause data loss)\n" +
                        "• Cancel (Keep window open)", "⚠️ Server Mode Protection", JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
                    
                    if (option == JOptionPane.YES_OPTION) {
                        minimizeToTray();
                    } else if (option == JOptionPane.NO_OPTION) {
                        // Require double confirmation for server mode exit
                        int confirmExit = AppTheme.showConfirm(AttendanceSyncGUI.this, "🛑 FINAL WARNING\n\n" +
                            "Are you absolutely sure you want to stop the server?\n" +
                            "This will interrupt all ongoing sync operations.\n\n" +
                            "Type 'YES' to confirm shutdown:", "Confirm Server Shutdown", JOptionPane.YES_NO_OPTION, JOptionPane.ERROR_MESSAGE);
                        
                        if (confirmExit == JOptionPane.YES_OPTION) {
                            String userInput = AppTheme.showInput(AttendanceSyncGUI.this, "Type 'YES' to confirm server shutdown:", "Confirm Shutdown", JOptionPane.WARNING_MESSAGE);
                            
                            if ("YES".equals(userInput)) {
                                stopService();
                                stopLiveLogMonitoring();
                                System.out.println("🛑 Server mode shutdown confirmed by user");
                                System.exit(0);
                            }
                        }
                    }
                } else {
                    // Normal mode - standard dialog
                    if (isServiceRunning) {
                        int option = AppTheme.showConfirm(AttendanceSyncGUI.this, "AttendanceSync service is running. Do you want to:\n\n" +
                            "• Minimize to system tray (Recommended)\n" +
                            "• Stop service and exit\n" +
                            "• Cancel", "Service Running", JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
                        
                        if (option == JOptionPane.YES_OPTION) {
                            minimizeToTray();
                        } else if (option == JOptionPane.NO_OPTION) {
                            stopService();
                            stopLiveLogMonitoring();
                            System.exit(0);
                        }
                    } else {
                        stopLiveLogMonitoring();
                        System.exit(0);
                    }
                }
            }
        });
        
        createMainPanel();
        add(mainPanel);
    }
    
    private void createMainPanel() {
        mainPanel = new JPanel(new BorderLayout());
        mainPanel.setBackground(AppTheme.SURFACE);
        
        // Create header panel
        JPanel headerPanel = createHeaderPanel();
        mainPanel.add(headerPanel, BorderLayout.NORTH);
        
        // Create tabbed pane
        tabbedPane = new JTabbedPane();
        tabbedPane.setFont(NORMAL_FONT);
        
        // Add tabs
        tabbedPane.addTab("🎛️ Control Panel", createControlPanel());
        tabbedPane.addTab("⚙️ Configuration", createConfigurationPanel());
        tabbedPane.addTab("📊 Monitoring", createMonitoringPanel());
        tabbedPane.addTab("📈 Statistics", createStatisticsPanel());
        tabbedPane.addTab("🔧 Tools", createToolsPanel());
        tabbedPane.addTab("📅 Manual Sync", createManualSyncPanel());
        
        mainPanel.add(tabbedPane, BorderLayout.CENTER);
        
        // Create status bar
        JPanel statusBar = createStatusBar();
        mainPanel.add(statusBar, BorderLayout.SOUTH);
    }
    
    private JPanel createHeaderPanel() {
        JPanel trailing = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        trailing.setOpaque(false);
        trailing.add(Branding.pill("v2.0"));
        return Branding.slimHeader(trailing);
    }
    
    private JPanel createControlPanel() {
        JPanel controlPanel = new JPanel(new BorderLayout(10, 10));
        controlPanel.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 20));
        
        // Service control section
        JPanel servicePanel = new JPanel(new GridBagLayout());
        servicePanel.setBorder(new TitledBorder("Service Control"));
        GridBagConstraints gbc = new GridBagConstraints();
        
        // Status display
        gbc.gridx = 0; gbc.gridy = 0; gbc.gridwidth = 3; gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(10, 10, 10, 10);
        
        statusLabel = new JLabel("Service Status: Stopped");
        statusLabel.setFont(HEADER_FONT);
        statusLabel.setForeground(ERROR_COLOR);
        servicePanel.add(statusLabel, gbc);
        
        gbc.gridy++; gbc.gridwidth = 3;
        statusProgress = new JProgressBar();
        statusProgress.setStringPainted(true);
        statusProgress.setString("Service Stopped");
        statusProgress.setForeground(ERROR_COLOR);
        servicePanel.add(statusProgress, gbc);
        
        gbc.gridy++; gbc.gridwidth = 3;
        uptimeLabel = new JLabel("Uptime: --");
        uptimeLabel.setFont(NORMAL_FONT);
        servicePanel.add(uptimeLabel, gbc);
        
        // Control buttons
        gbc.gridy++; gbc.gridwidth = 1; gbc.fill = GridBagConstraints.BOTH;
        gbc.weightx = 1.0;
        
        startButton = createStyledButton("▶ Start Service", SUCCESS_COLOR);
        startButton.addActionListener(e -> startService());
        servicePanel.add(startButton, gbc);
        
        gbc.gridx++;
        stopButton = createStyledButton("⏹ Stop Service", ERROR_COLOR);
        stopButton.addActionListener(e -> stopService());
        stopButton.setEnabled(false);
        servicePanel.add(stopButton, gbc);
        
        gbc.gridx++;
        restartButton = createStyledButton("🔄 Restart Service", WARNING_COLOR);
        restartButton.addActionListener(e -> restartService());
        restartButton.setEnabled(false);
        servicePanel.add(restartButton, gbc);
        
        controlPanel.add(servicePanel, BorderLayout.NORTH);
        
        // Quick actions section
        JPanel quickActionsPanel = createQuickActionsPanel();
        controlPanel.add(quickActionsPanel, BorderLayout.CENTER);
        
        return controlPanel;
    }
    
    private JPanel createQuickActionsPanel() {
        JPanel quickPanel = new JPanel(new GridLayout(2, 3, 12, 12));
        quickPanel.setBorder(new TitledBorder("Quick Actions"));
        quickPanel.setOpaque(false);

        quickPanel.add(createActionTile("Test Database", "Check DB connection",
                new Color(0x0D, 0x94, 0x88), e -> testDatabaseConnection()));
        quickPanel.add(createActionTile("Test sync server", "Ping attendance API",
                new Color(0x25, 0x63, 0xEB), e -> testApiConnection()));
        quickPanel.add(createActionTile("View Logs", "Open live monitoring",
                new Color(0x47, 0x55, 0x69), e -> tabbedPane.setSelectedIndex(2)));
        quickPanel.add(createActionTile("Configuration", "View or update settings",
                AppTheme.PRIMARY, e -> tabbedPane.setSelectedIndex(1)));
        quickPanel.add(createActionTile("Manual Sync", "Sync by calendar dates",
                new Color(0x7C, 0x3A, 0xED), e -> tabbedPane.setSelectedIndex(5)));
        quickPanel.add(createActionTile("About", "App information",
                new Color(0x64, 0x74, 0x8B), e -> showAboutDialog()));

        return quickPanel;
    }

    private JButton createActionTile(String title, String subtitle, Color color, java.awt.event.ActionListener action) {
        JButton btn = new JButton();
        btn.setLayout(new BorderLayout());
        btn.setBackground(color);
        btn.setOpaque(true);
        btn.setBorderPainted(false);
        btn.setFocusPainted(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.setBorder(BorderFactory.createEmptyBorder(16, 14, 16, 14));

        JLabel t = new JLabel(title);
        t.setForeground(Color.WHITE);
        t.setFont(t.getFont().deriveFont(Font.BOLD, 14f));
        JLabel s = new JLabel(subtitle);
        s.setForeground(new Color(255, 255, 255, 210));
        s.setFont(s.getFont().deriveFont(Font.PLAIN, 11f));

        JPanel text = new JPanel(new BorderLayout(0, 4));
        text.setOpaque(false);
        text.add(t, BorderLayout.NORTH);
        text.add(s, BorderLayout.SOUTH);
        btn.add(text, BorderLayout.CENTER);
        btn.addActionListener(action);
        return btn;
    }
    
    private JPanel createConfigurationPanel() {
        JPanel configPanel = new JPanel(new BorderLayout(0, 8));
        configPanel.setBorder(BorderFactory.createEmptyBorder(16, 20, 16, 20));
        configEditableFields.clear();

        JPanel topBar = new JPanel(new BorderLayout());
        topBar.setOpaque(false);
        JLabel title = new JLabel("Configuration");
        title.setFont(HEADER_FONT);
        title.setForeground(AppTheme.CHARCOAL);
        topBar.add(title, BorderLayout.WEST);

        configEditButton = AppTheme.secondaryButton("✎ Edit");
        configEditButton.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(AppTheme.PRIMARY),
                BorderFactory.createEmptyBorder(4, 12, 4, 12)));
        configEditButton.addActionListener(e -> setConfigEditMode(true));
        topBar.add(configEditButton, BorderLayout.EAST);
        configPanel.add(topBar, BorderLayout.NORTH);

        JPanel formPanel = new JPanel();
        formPanel.setLayout(new BoxLayout(formPanel, BoxLayout.Y_AXIS));
        formPanel.setBackground(AppTheme.CARD);
        formPanel.setBorder(BorderFactory.createEmptyBorder(12, 16, 12, 16));

        formPanel.add(buildConfigDatabaseSection());
        formPanel.add(Box.createVerticalStrut(14));
        formPanel.add(buildConfigSchemaSection());
        formPanel.add(Box.createVerticalStrut(14));
        formPanel.add(buildConfigSchoolApiSection());

        JScrollPane configScrollPane = new JScrollPane(formPanel);
        configScrollPane.setBorder(BorderFactory.createLineBorder(AppTheme.BORDER));
        configScrollPane.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED);
        configPanel.add(configScrollPane, BorderLayout.CENTER);

        JPanel south = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        south.setOpaque(false);
        configCancelButton = AppTheme.secondaryButton("Cancel");
        configCancelButton.addActionListener(e -> {
            loadConfiguration();
            setConfigEditMode(false);
        });
        configCancelButton.setVisible(false);
        configUpdateButton = AppTheme.primaryButton("Update config");
        configUpdateButton.addActionListener(e -> {
            saveConfiguration();
            setConfigEditMode(false);
        });
        configUpdateButton.setVisible(false);
        south.add(configCancelButton);
        south.add(configUpdateButton);
        configPanel.add(south, BorderLayout.SOUTH);

        setConfigEditMode(false);
        return configPanel;
    }

    private JPanel buildConfigDatabaseSection() {
        JPanel section = newSectionPanel();
        GridBagConstraints gbc = configGbc();
        addSectionHeader(section, gbc, "Database Configuration");

        dbTypeCombo = new JComboBox<>(DbEngine.values());
        dbTypeCombo.setFont(NORMAL_FONT);
        addConfigRow(section, gbc, "Database type:", dbTypeCombo);
        configEditableFields.add(dbTypeCombo);

        configDbEngineHintLabel = mutedConfigLabel(" ");
        gbc.gridx = 1; gbc.gridy++; gbc.gridwidth = 1;
        section.add(configDbEngineHintLabel, gbc);

        dbHostField = addConfigField(section, gbc, "Server name (Host):", "localhost");
        dbPortField = addConfigField(section, gbc, "Port:", "1433");
        dbUsernameField = addConfigField(section, gbc, "Username:", "sa");
        dbPasswordField = addPasswordField(section, gbc, "Password:");
        dbTypeCombo.addActionListener(e -> {
            if (!configEditMode) {
                return;
            }
            invalidateConfigDbTest();
            applyConfigEngineDefaults();
        });
        listenConfigDoc(dbHostField, this::invalidateConfigDbTest);
        listenConfigDoc(dbPortField, this::invalidateConfigDbTest);
        listenConfigDoc(dbUsernameField, this::invalidateConfigDbTest);
        listenConfigDoc(dbPasswordField, this::invalidateConfigDbTest);

        configTestDbButton = AppTheme.secondaryButton("Test connection");
        configTestDbButton.addActionListener(e -> testDatabaseConnection());
        configDbTestLabel = mutedConfigLabel(" ");
        gbc.gridx = 1; gbc.gridy++; gbc.gridwidth = 1;
        section.add(configTestDbButton, gbc);
        gbc.gridy++;
        section.add(configDbTestLabel, gbc);
        applyConfigEngineDefaults();
        return section;
    }

    private JPanel buildConfigSchemaSection() {
        JPanel section = newSectionPanel();
        GridBagConstraints gbc = configGbc();
        addSectionHeader(section, gbc, "Schema Mapping");

        configDbSelectCombo = new JComboBox<>();
        configNewDbNameField = new JTextField(20);
        configTableSelectCombo = new JComboBox<>();
        configNewTableNameField = new JTextField(20);
        configMachinePicker = new ColumnPicker();
        configCardPicker = new ColumnPicker();
        configPunchPicker = new ColumnPicker();
        configSyncPicker = new ColumnPicker();
        configSyncedValueField = new JTextField("1", 8);
        configSchemaPreviewLabel = mutedConfigLabel(" ");
        configSchemaStatusLabel = mutedConfigLabel(" ");

        configDbSelectCombo.setFont(NORMAL_FONT);
        configTableSelectCombo.setFont(NORMAL_FONT);
        configNewDbNameField.setFont(NORMAL_FONT);
        configNewTableNameField.setFont(NORMAL_FONT);
        configSyncedValueField.setFont(NORMAL_FONT);

        configDbSelectCombo.addActionListener(e -> {
            if (!suppressConfigDbEvents && configEditMode) {
                invalidateConfigPreview();
                onConfigDatabaseSelectionChanged();
            }
        });
        configTableSelectCombo.addActionListener(e -> {
            if (!suppressConfigTableEvents && configEditMode) {
                invalidateConfigPreview();
                onConfigTableSelectionChanged();
            }
        });
        listenConfigDoc(configNewDbNameField, this::invalidateConfigPreview);
        listenConfigDoc(configNewTableNameField, this::invalidateConfigPreview);
        listenConfigDoc(configSyncedValueField, this::invalidateConfigPreview);
        configMachinePicker.addChangeListener(() -> {
            if (configEditMode) {
                invalidateConfigPreview();
            }
        });
        configCardPicker.addChangeListener(() -> {
            if (configEditMode) {
                invalidateConfigPreview();
            }
        });
        configPunchPicker.addChangeListener(() -> {
            if (configEditMode) {
                invalidateConfigPreview();
            }
        });
        configSyncPicker.addChangeListener(() -> {
            if (configEditMode) {
                invalidateConfigPreview();
            }
        });

        addConfigRow(section, gbc, "Database:", configDbSelectCombo);
        addConfigRow(section, gbc, "New database name:", configNewDbNameField);
        addConfigRow(section, gbc, "Table:", configTableSelectCombo);
        addConfigRow(section, gbc, "New table name:", configNewTableNameField);
        addConfigRow(section, gbc, "Machine column:", configMachinePicker);
        addConfigRow(section, gbc, "Card column:", configCardPicker);
        addConfigRow(section, gbc, "Punch time column:", configPunchPicker);
        addConfigRow(section, gbc, "IsSync column:", configSyncPicker);
        addConfigRow(section, gbc, "Synced value:", configSyncedValueField);

        configEditableFields.add(configDbSelectCombo);
        configEditableFields.add(configNewDbNameField);
        configEditableFields.add(configTableSelectCombo);
        configEditableFields.add(configNewTableNameField);
        configEditableFields.add(configMachinePicker);
        configEditableFields.add(configCardPicker);
        configEditableFields.add(configPunchPicker);
        configEditableFields.add(configSyncPicker);
        configEditableFields.add(configSyncedValueField);

        configPreviewButton = AppTheme.secondaryButton("Preview sample data");
        configPreviewButton.addActionListener(e -> previewConfigSchema());
        gbc.gridx = 1; gbc.gridy++;
        section.add(configPreviewButton, gbc);
        gbc.gridy++;
        section.add(configSchemaPreviewLabel, gbc);
        gbc.gridy++;
        section.add(configSchemaStatusLabel, gbc);
        return section;
    }

    private JPanel buildConfigSchoolApiSection() {
        JPanel section = newSectionPanel();
        GridBagConstraints gbc = configGbc();
        addSectionHeader(section, gbc, "School and sync settings");

        schoolCodeField = addConfigField(section, gbc, "School code:", "demo");
        schoolNameField = addConfigField(section, gbc, "School name:", "Demo School");
        schoolCodeField.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                if (!configEditMode || apiPrimaryField == null) {
                    return;
                }
                String path = SyncServerUrls.pathFromFullUrl(apiPrimaryField.getText());
                if (!path.equals(apiPrimaryField.getText())) {
                    apiPrimaryField.setText(path);
                }
            }
        });

        apiPrimaryField = addConfigField(section, gbc, "Sync server:", SyncServerUrls.DEFAULT_PATH);

        apiTimeoutField = addConfigField(section, gbc, "Server timeout (ms):", "30000");
        sleepIntervalField = addConfigField(section, gbc, "Sync interval (ms):", "60000");
        machineIdsField = addConfigField(section, gbc, "Machine IDs:", "101,102,103,104,105,106");

        gbc.gridx = 1; gbc.gridy++; gbc.gridwidth = 1;
        debugEnabledBox = new JCheckBox("Detailed activity logging");
        debugEnabledBox.setFont(NORMAL_FONT);
        debugEnabledBox.setOpaque(false);
        section.add(debugEnabledBox, gbc);
        configEditableFields.add(debugEnabledBox);

        listenConfigDoc(schoolCodeField, this::invalidateConfigApiTest);
        listenConfigDoc(schoolNameField, this::invalidateConfigApiTest);
        listenConfigDoc(apiPrimaryField, this::invalidateConfigApiTest);
        listenConfigDoc(apiTimeoutField, this::invalidateConfigApiTest);

        configTestApiButton = AppTheme.secondaryButton("Test sync server");
        configTestApiButton.addActionListener(e -> testApiConnection());
        configApiTestLabel = mutedConfigLabel(" ");
        gbc.gridy++;
        section.add(configTestApiButton, gbc);
        gbc.gridy++;
        section.add(configApiTestLabel, gbc);
        return section;
    }

    private static JPanel newSectionPanel() {
        JPanel section = new JPanel(new GridBagLayout());
        section.setOpaque(false);
        section.setAlignmentX(Component.LEFT_ALIGNMENT);
        return section;
    }

    private static GridBagConstraints configGbc() {
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(5, 5, 5, 5);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.gridx = 0;
        gbc.gridy = -1;
        return gbc;
    }

    private static JLabel mutedConfigLabel(String text) {
        JLabel label = new JLabel(text);
        label.setForeground(AppTheme.MUTED);
        label.setFont(label.getFont().deriveFont(Font.PLAIN, 12f));
        return label;
    }

    private void addConfigRow(JPanel panel, GridBagConstraints gbc, String labelText, JComponent field) {
        gbc.gridx = 0; gbc.gridy++; gbc.gridwidth = 1; gbc.weightx = 0; gbc.fill = GridBagConstraints.NONE;
        JLabel label = new JLabel(labelText);
        label.setFont(NORMAL_FONT);
        panel.add(label, gbc);
        gbc.gridx = 1; gbc.fill = GridBagConstraints.HORIZONTAL; gbc.weightx = 1.0;
        field.setFont(NORMAL_FONT);
        panel.add(field, gbc);
        gbc.weightx = 0.0; gbc.fill = GridBagConstraints.NONE;
    }

    private void listenConfigDoc(JTextField field, Runnable onChange) {
        field.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                if (configEditMode) {
                    onChange.run();
                }
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                if (configEditMode) {
                    onChange.run();
                }
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                if (configEditMode) {
                    onChange.run();
                }
            }
        });
    }

    private void applyConfigEngineDefaults() {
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
        if (dbUsernameField != null && DbEngine.isKnownDefaultUsername(dbUsernameField.getText())) {
            dbUsernameField.setText(engine.getDefaultUsername());
        }
        if (configDbEngineHintLabel != null) {
            configDbEngineHintLabel.setText(engine.getConnectionHint());
        }
    }

    private void setConfigEditMode(boolean editing) {
        configEditMode = editing;
        for (JComponent c : configEditableFields) {
            c.setEnabled(editing);
        }
        if (dbPasswordField != null) {
            dbPasswordField.setEnabled(editing);
        }
        if (configTestDbButton != null) {
            configTestDbButton.setVisible(editing);
            configTestDbButton.setEnabled(editing);
        }
        if (configPreviewButton != null) {
            configPreviewButton.setVisible(editing);
            configPreviewButton.setEnabled(editing);
        }
        if (configTestApiButton != null) {
            configTestApiButton.setVisible(editing);
            configTestApiButton.setEnabled(editing);
        }
        configEditButton.setVisible(!editing);
        configUpdateButton.setVisible(editing);
        configCancelButton.setVisible(editing);
        if (editing) {
            configDbTestOk = false;
            configPreviewOk = false;
            configApiTestOk = false;
            if (configDbTestLabel != null) {
                configDbTestLabel.setText(" ");
            }
            if (configSchemaPreviewLabel != null) {
                configSchemaPreviewLabel.setText(" ");
            }
            if (configApiTestLabel != null) {
                configApiTestLabel.setText(" ");
            }
            updateConfigNewDbTableVisibility();
        }
        refreshConfigUpdateEnabled();
    }

    private void invalidateConfigDbTest() {
        configDbTestOk = false;
        configPreviewOk = false;
        if (configDbTestLabel != null) {
            configDbTestLabel.setForeground(AppTheme.MUTED);
            configDbTestLabel.setText(" ");
        }
        if (configSchemaPreviewLabel != null) {
            configSchemaPreviewLabel.setForeground(AppTheme.MUTED);
            configSchemaPreviewLabel.setText(" ");
        }
        refreshConfigUpdateEnabled();
    }

    private void invalidateConfigPreview() {
        configPreviewOk = false;
        if (configSchemaPreviewLabel != null) {
            configSchemaPreviewLabel.setForeground(AppTheme.MUTED);
            configSchemaPreviewLabel.setText(" ");
        }
        refreshConfigUpdateEnabled();
    }

    private void invalidateConfigApiTest() {
        configApiTestOk = false;
        if (configApiTestLabel != null) {
            configApiTestLabel.setForeground(AppTheme.MUTED);
            configApiTestLabel.setText(" ");
        }
        refreshConfigUpdateEnabled();
    }

    private void refreshConfigUpdateEnabled() {
        if (configUpdateButton == null) {
            return;
        }
        configUpdateButton.setEnabled(configEditMode
                && configDbTestOk
                && configPreviewOk
                && configApiTestOk);
    }

    private DatabaseConfig configServerFromFields() {
        DbEngine engine = (DbEngine) dbTypeCombo.getSelectedItem();
        return new DatabaseConfig(
                engine != null ? engine : DbEngine.SQLSERVER,
                dbHostField.getText().trim(),
                dbPortField.getText().trim(),
                "",
                dbUsernameField.getText().trim(),
                new String(dbPasswordField.getPassword()));
    }

    private String resolveConfigDatabaseName() {
        String selected = configDbSelectCombo.getSelectedItem() == null
                ? "" : String.valueOf(configDbSelectCombo.getSelectedItem());
        if (DatabaseSchemaAdmin.NEW_DATABASE.equals(selected) || selected.isBlank()) {
            return configNewDbNameField.getText().trim();
        }
        return selected.trim();
    }

    private String resolveConfigTableName() {
        String selected = configTableSelectCombo.getSelectedItem() == null
                ? "" : String.valueOf(configTableSelectCombo.getSelectedItem());
        if (DatabaseSchemaAdmin.NEW_TABLE.equals(selected) || selected.isBlank()) {
            return configNewTableNameField.getText().trim();
        }
        return selected.trim();
    }

    private boolean isConfigNewDatabaseSelected() {
        Object sel = configDbSelectCombo.getSelectedItem();
        return sel != null && DatabaseSchemaAdmin.NEW_DATABASE.equals(String.valueOf(sel));
    }

    private boolean isConfigNewTableSelected() {
        Object sel = configTableSelectCombo.getSelectedItem();
        return sel != null && DatabaseSchemaAdmin.NEW_TABLE.equals(String.valueOf(sel));
    }

    private void updateConfigNewDbTableVisibility() {
        boolean newDb = isConfigNewDatabaseSelected();
        configNewDbNameField.setEnabled(configEditMode && newDb);
        boolean newTable = isConfigNewTableSelected() || newDb;
        configNewTableNameField.setEnabled(configEditMode && newTable);
    }

    private void seedConfigSchemaFromValues(String dbName, String table,
                                            String machine, String card, String punch, String sync) {
        suppressConfigDbEvents = true;
        suppressConfigTableEvents = true;
        try {
            configDbSelectCombo.removeAllItems();
            if (dbName != null && !dbName.isBlank()) {
                configDbSelectCombo.addItem(dbName);
            }
            configDbSelectCombo.addItem(DatabaseSchemaAdmin.NEW_DATABASE);
            if (dbName != null && !dbName.isBlank()) {
                configDbSelectCombo.setSelectedItem(dbName);
                configNewDbNameField.setText(dbName);
            } else {
                configDbSelectCombo.setSelectedItem(DatabaseSchemaAdmin.NEW_DATABASE);
            }

            configTableSelectCombo.removeAllItems();
            if (table != null && !table.isBlank()) {
                configTableSelectCombo.addItem(table);
            }
            configTableSelectCombo.addItem(DatabaseSchemaAdmin.NEW_TABLE);
            if (table != null && !table.isBlank()) {
                configTableSelectCombo.setSelectedItem(table);
                configNewTableNameField.setText(table);
            } else {
                configTableSelectCombo.setSelectedItem(DatabaseSchemaAdmin.NEW_TABLE);
            }

            List<String> cols = new ArrayList<>();
            for (String c : new String[]{machine, card, punch, sync}) {
                if (c != null && !c.isBlank() && !cols.contains(c)) {
                    cols.add(c);
                }
            }
            configMachinePicker.setColumns(cols, machine);
            configCardPicker.setColumns(cols, card);
            configPunchPicker.setColumns(cols, punch);
            configSyncPicker.setColumns(cols, sync);
        } finally {
            suppressConfigDbEvents = false;
            suppressConfigTableEvents = false;
        }
        updateConfigNewDbTableVisibility();
    }

    private void onConfigDatabaseSelectionChanged() {
        updateConfigNewDbTableVisibility();
        if (isConfigNewDatabaseSelected()) {
            suppressConfigTableEvents = true;
            configTableSelectCombo.removeAllItems();
            configTableSelectCombo.addItem(DatabaseSchemaAdmin.NEW_TABLE);
            configTableSelectCombo.setSelectedItem(DatabaseSchemaAdmin.NEW_TABLE);
            suppressConfigTableEvents = false;
            if (configNewTableNameField.getText().isBlank()) {
                configNewTableNameField.setText("Tran_MachineRawPunch");
            }
            applyConfigCreateDefaultsToPickers();
            configSchemaStatusLabel.setForeground(AppTheme.MUTED);
            configSchemaStatusLabel.setText("New database — table and columns can be created on preview/update.");
            return;
        }
        refreshConfigTablesAsync();
    }

    private void onConfigTableSelectionChanged() {
        updateConfigNewDbTableVisibility();
        if (isConfigNewTableSelected() || isConfigNewDatabaseSelected()) {
            applyConfigCreateDefaultsToPickers();
            configSchemaStatusLabel.setForeground(AppTheme.MUTED);
            configSchemaStatusLabel.setText("New table — columns can be created on preview/update.");
            return;
        }
        refreshConfigColumnsAsync();
    }

    private void applyConfigCreateDefaultsToPickers() {
        configMachinePicker.setColumns(List.of(), "MachineNo");
        configCardPicker.setColumns(List.of(), "CardNo");
        configPunchPicker.setColumns(List.of(), "PunchDatetime");
        configSyncPicker.setColumns(List.of(), "IsSync");
    }

    private void refreshConfigDatabasesAsync() {
        configSchemaStatusLabel.setForeground(AppTheme.MUTED);
        configSchemaStatusLabel.setText("Loading databases...");
        DatabaseConfig server = configServerFromFields();
        String preferDb = resolveConfigDatabaseName();
        SwingWorker<List<String>, Void> worker = new SwingWorker<>() {
            @Override
            protected List<String> doInBackground() throws Exception {
                return DatabaseSchemaAdmin.listDatabases(server);
            }

            @Override
            protected void done() {
                try {
                    List<String> dbs = get();
                    suppressConfigDbEvents = true;
                    configDbSelectCombo.removeAllItems();
                    for (String db : dbs) {
                        configDbSelectCombo.addItem(db);
                    }
                    configDbSelectCombo.addItem(DatabaseSchemaAdmin.NEW_DATABASE);
                    boolean found = false;
                    if (preferDb != null && !preferDb.isBlank()) {
                        for (int i = 0; i < configDbSelectCombo.getItemCount(); i++) {
                            if (preferDb.equalsIgnoreCase(configDbSelectCombo.getItemAt(i))) {
                                configDbSelectCombo.setSelectedIndex(i);
                                found = true;
                                break;
                            }
                        }
                        if (!found) {
                            configDbSelectCombo.setSelectedItem(DatabaseSchemaAdmin.NEW_DATABASE);
                            configNewDbNameField.setText(preferDb);
                        }
                    } else if (dbs.isEmpty()) {
                        configDbSelectCombo.setSelectedItem(DatabaseSchemaAdmin.NEW_DATABASE);
                    }
                    suppressConfigDbEvents = false;
                    configSchemaStatusLabel.setForeground(AppTheme.SUCCESS);
                    configSchemaStatusLabel.setText("Found " + dbs.size() + " database(s).");
                    onConfigDatabaseSelectionChanged();
                } catch (Exception ex) {
                    suppressConfigDbEvents = false;
                    configSchemaStatusLabel.setForeground(AppTheme.DANGER);
                    configSchemaStatusLabel.setText("Could not list databases. Check permissions.");
                }
            }
        };
        worker.execute();
    }

    private void refreshConfigTablesAsync() {
        String dbName = resolveConfigDatabaseName();
        if (dbName.isBlank() || isConfigNewDatabaseSelected()) {
            return;
        }
        configSchemaStatusLabel.setForeground(AppTheme.MUTED);
        configSchemaStatusLabel.setText("Loading tables...");
        DatabaseConfig db = configServerFromFields().withDatabaseName(dbName);
        String preferTable = resolveConfigTableName();
        SwingWorker<List<String>, Void> worker = new SwingWorker<>() {
            @Override
            protected List<String> doInBackground() throws Exception {
                return DatabaseSchemaAdmin.listTables(db);
            }

            @Override
            protected void done() {
                try {
                    List<String> tables = get();
                    suppressConfigTableEvents = true;
                    configTableSelectCombo.removeAllItems();
                    for (String t : tables) {
                        configTableSelectCombo.addItem(t);
                    }
                    configTableSelectCombo.addItem(DatabaseSchemaAdmin.NEW_TABLE);
                    boolean found = false;
                    if (preferTable != null && !preferTable.isBlank()) {
                        for (int i = 0; i < configTableSelectCombo.getItemCount(); i++) {
                            if (preferTable.equalsIgnoreCase(configTableSelectCombo.getItemAt(i))) {
                                configTableSelectCombo.setSelectedIndex(i);
                                found = true;
                                break;
                            }
                        }
                    }
                    if (!found) {
                        if (!tables.isEmpty()) {
                            configTableSelectCombo.setSelectedIndex(0);
                        } else {
                            configTableSelectCombo.setSelectedItem(DatabaseSchemaAdmin.NEW_TABLE);
                        }
                    }
                    suppressConfigTableEvents = false;
                    configSchemaStatusLabel.setForeground(AppTheme.SUCCESS);
                    configSchemaStatusLabel.setText("Found " + tables.size() + " table(s).");
                    onConfigTableSelectionChanged();
                } catch (Exception ex) {
                    suppressConfigTableEvents = false;
                    configSchemaStatusLabel.setForeground(AppTheme.DANGER);
                    configSchemaStatusLabel.setText("Could not list tables for this database.");
                }
            }
        };
        worker.execute();
    }

    private void refreshConfigColumnsAsync() {
        String dbName = resolveConfigDatabaseName();
        String table = resolveConfigTableName();
        if (dbName.isBlank() || table.isBlank() || isConfigNewTableSelected() || isConfigNewDatabaseSelected()) {
            return;
        }
        configSchemaStatusLabel.setForeground(AppTheme.MUTED);
        configSchemaStatusLabel.setText("Loading columns...");
        DatabaseConfig db = configServerFromFields().withDatabaseName(dbName);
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
                    String preferMachine = configMachinePicker.resolveName(
                            machine != null ? machine : "MachineNo");
                    String preferCard = configCardPicker.resolveName(card != null ? card : "CardNo");
                    String preferPunch = configPunchPicker.resolveName(punch != null ? punch : "PunchDatetime");
                    String preferSync = configSyncPicker.resolveName(sync != null ? sync : "IsSync");
                    configMachinePicker.setColumns(cols, preferMachine);
                    configCardPicker.setColumns(cols, preferCard);
                    configPunchPicker.setColumns(cols, preferPunch);
                    configSyncPicker.setColumns(cols, preferSync);
                    configSchemaStatusLabel.setForeground(AppTheme.SUCCESS);
                    configSchemaStatusLabel.setText("Found " + cols.size() + " column(s).");
                } catch (Exception ex) {
                    configSchemaStatusLabel.setForeground(AppTheme.DANGER);
                    configSchemaStatusLabel.setText("Could not list columns for this table.");
                }
            }
        };
        worker.execute();
    }

    private boolean provisionConfigSchemaIfNeeded() {
        try {
            DatabaseConfig server = configServerFromFields();
            String dbName = resolveConfigDatabaseName();
            String table = resolveConfigTableName();
            ColumnSpec machine = new ColumnSpec(configMachinePicker.resolveName("MachineNo"), ColumnRole.MACHINE);
            ColumnSpec card = new ColumnSpec(configCardPicker.resolveName("CardNo"), ColumnRole.CARD);
            ColumnSpec punch = new ColumnSpec(configPunchPicker.resolveName("PunchDatetime"), ColumnRole.PUNCH_TIME);
            ColumnSpec sync = new ColumnSpec(configSyncPicker.resolveName("IsSync"), ColumnRole.SYNC);
            DatabaseSchemaAdmin.ensureSchema(server, dbName, table, machine, card, punch, sync);
            return true;
        } catch (Exception ex) {
            configSchemaStatusLabel.setForeground(AppTheme.DANGER);
            configSchemaStatusLabel.setText("Could not create/update database objects.");
            AppTheme.showMessage(this,
                    "Could not create or update the database/table:\n" + ex.getMessage(),
                    "Database setup", JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }

    private void previewConfigSchema() {
        if (!configDbTestOk) {
            AppTheme.showMessage(this,
                    "Please test the database connection successfully first.",
                    "Validation", JOptionPane.WARNING_MESSAGE);
            return;
        }
        String dbName = resolveConfigDatabaseName();
        String table = resolveConfigTableName();
        if (dbName.isBlank() || table.isBlank()) {
            AppTheme.showMessage(this, "Database and table are required.",
                    "Validation", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (isConfigNewDatabaseSelected() || isConfigNewTableSelected()
                || configMachinePicker.isCreateNew() || configCardPicker.isCreateNew()
                || configPunchPicker.isCreateNew() || configSyncPicker.isCreateNew()) {
            if (!provisionConfigSchemaIfNeeded()) {
                return;
            }
        }

        appendLogSeparator("Preview sample data");
        appendLog("Loading preview for table " + table + "...");
        configSchemaPreviewLabel.setForeground(AppTheme.MUTED);
        configSchemaPreviewLabel.setText("Loading preview...");
        configPreviewOk = false;
        refreshConfigUpdateEnabled();

        SwingWorker<String, Void> worker = new SwingWorker<>() {
            @Override
            protected String doInBackground() {
                try {
                    saveConfigurationSilent();
                    Properties config = ConfigManager.loadProperties();
                    DatabaseConfig db = new DatabaseConfig(config);
                    SchemaConfig schema = new SchemaConfig(config);
                    try (Connection con = DatabaseConnectionFactory.connect(db);
                         java.sql.Statement st = con.createStatement()) {
                        st.setMaxRows(5);
                        String sql = schema.buildPreviewSql();
                        DbEngine engine = db.getEngine();
                        String limited = engine == DbEngine.SQLSERVER
                                ? sql.replaceFirst("SELECT", "SELECT TOP 5")
                                : sql + " LIMIT 5";
                        try (java.sql.ResultSet rs = st.executeQuery(limited)) {
                            int count = 0;
                            while (rs.next()) {
                                count++;
                            }
                            return "OK:" + count;
                        }
                    }
                } catch (Exception ex) {
                    return "ERR:" + ex.getMessage();
                }
            }

            @Override
            protected void done() {
                try {
                    String msg = get();
                    if (msg != null && msg.startsWith("OK:")) {
                        configPreviewOk = true;
                        configSchemaPreviewLabel.setForeground(AppTheme.SUCCESS);
                        configSchemaPreviewLabel.setText(
                                "Sample data loaded successfully (" + msg.substring(3) + " row(s)).");
                        appendLog("Preview OK — " + msg.substring(3) + " sample row(s).");
                    } else {
                        configPreviewOk = false;
                        configSchemaPreviewLabel.setForeground(AppTheme.DANGER);
                        configSchemaPreviewLabel.setText("Could not read sample data. Check table and column names.");
                        appendLog("Preview failed — check table/column mapping.");
                    }
                } catch (Exception e) {
                    configPreviewOk = false;
                    configSchemaPreviewLabel.setForeground(AppTheme.DANGER);
                    configSchemaPreviewLabel.setText("Could not read sample data. Check table and column names.");
                    appendLog("Preview failed.");
                }
                refreshConfigUpdateEnabled();
            }
        };
        worker.execute();
    }

    private void saveConfigurationSilent() {
        try {
            Properties config = ConfigManager.loadProperties();
            applyFormToProperties(config);
            ConfigManager.saveProperties(config);
            if (attendanceSync != null) {
                attendanceSync.reloadConfiguration();
            }
        } catch (Exception ignored) {
        }
    }
    
    private JPanel createMonitoringPanel() {
        JPanel monitorPanel = new JPanel(new BorderLayout(0, 8));
        monitorPanel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        logTextArea = new JTextArea();
        logTextArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        logTextArea.setEditable(false);
        logTextArea.setBackground(new Color(0x1E, 0x1E, 0x1E));
        logTextArea.setForeground(new Color(0xE5, 0xE5, 0xE5));
        logTextArea.setMargin(new Insets(10, 12, 10, 12));
        logTextArea.setLineWrap(true);
        logTextArea.setWrapStyleWord(true);

        DefaultCaret caret = (DefaultCaret) logTextArea.getCaret();
        caret.setUpdatePolicy(DefaultCaret.ALWAYS_UPDATE);

        logScrollPane = new JScrollPane(logTextArea);
        logScrollPane.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_ALWAYS);
        logScrollPane.setBorder(new TitledBorder("Live logs (date/time · API request & response)"));

        monitorPanel.add(logScrollPane, BorderLayout.CENTER);

        JPanel logControlPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        JButton clearLogsButton = createStyledButton("Clear display", WARNING_COLOR);
        clearLogsButton.addActionListener(e -> {
            logTextArea.setText("");
            lastDisplayedLogMessage = "";
            recentDisplayedRawLines.clear();
        });
        logControlPanel.add(clearLogsButton);

        JButton saveLogsButton = createStyledButton("Save logs", PRIMARY_COLOR);
        saveLogsButton.addActionListener(e -> saveLogs());
        logControlPanel.add(saveLogsButton);

        JCheckBox liveLogsCheckBox = new JCheckBox("Live monitoring", true);
        liveLogsCheckBox.setFont(NORMAL_FONT);
        liveLogsCheckBox.addActionListener(e -> {
            if (liveLogsCheckBox.isSelected()) {
                startLiveLogMonitoring();
            } else {
                stopLiveLogMonitoring();
            }
        });
        logControlPanel.add(liveLogsCheckBox);

        monitorPanel.add(logControlPanel, BorderLayout.SOUTH);
        return monitorPanel;
    }
    
    private JPanel createStatisticsPanel() {
        JPanel statsPanel = new JPanel(new BorderLayout(0, 12));
        statsPanel.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 20));

        JPanel runtimeCard = new JPanel(new BorderLayout());
        runtimeCard.setBackground(AppTheme.CARD);
        runtimeCard.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(AppTheme.BORDER),
                BorderFactory.createEmptyBorder(16, 18, 16, 18)));
        JLabel runtimeTitle = new JLabel("Service uptime (starts when you click Start Service)");
        runtimeTitle.setForeground(AppTheme.MUTED);
        runtimeTitle.setFont(NORMAL_FONT);
        serviceRuntimeLabel = new JLabel("--");
        serviceRuntimeLabel.setFont(serviceRuntimeLabel.getFont().deriveFont(Font.BOLD, 28f));
        serviceRuntimeLabel.setForeground(AppTheme.MUTED);
        runtimeCard.add(runtimeTitle, BorderLayout.NORTH);
        runtimeCard.add(serviceRuntimeLabel, BorderLayout.CENTER);
        statsPanel.add(runtimeCard, BorderLayout.NORTH);

        String[] columnNames = {"Metric", "Value", "Description"};
        statsTableModel = new DefaultTableModel(columnNames, 0);
        statsTable = new JTable(statsTableModel);
        statsTable.setFont(NORMAL_FONT);
        statsTable.getTableHeader().setFont(HEADER_FONT);

        JScrollPane statsScrollPane = new JScrollPane(statsTable);
        statsScrollPane.setBorder(new TitledBorder("Performance Statistics"));
        statsPanel.add(statsScrollPane, BorderLayout.CENTER);

        updateStatistics();
        return statsPanel;
    }
    
    private JPanel createToolsPanel() {
        JPanel toolsPanel = new JPanel(new GridBagLayout());
        toolsPanel.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 20));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(10, 10, 10, 10);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        
        // System information
        gbc.gridx = 0; gbc.gridy = 0; gbc.gridwidth = 2;
        JLabel systemInfoLabel = new JLabel("System Information");
        systemInfoLabel.setFont(HEADER_FONT);
        toolsPanel.add(systemInfoLabel, gbc);
        
        gbc.gridy++; gbc.gridwidth = 1;
        JButton systemInfoButton = createStyledButton("💻 View System Info", PRIMARY_COLOR);
        systemInfoButton.addActionListener(e -> showSystemInfo());
        toolsPanel.add(systemInfoButton, gbc);
        
        gbc.gridx++;
        JButton logsLocationButton = createStyledButton("📁 Open Logs Folder", PRIMARY_COLOR);
        logsLocationButton.addActionListener(e -> openLogsFolder());
        toolsPanel.add(logsLocationButton, gbc);
        
        // Configuration tools
        gbc.gridx = 0; gbc.gridy++; gbc.gridwidth = 2;
        JLabel configToolsLabel = new JLabel("Configuration Tools");
        configToolsLabel.setFont(HEADER_FONT);
        toolsPanel.add(configToolsLabel, gbc);
        
        gbc.gridy++; gbc.gridwidth = 1;
        JButton exportConfigButton = createStyledButton("📤 Export Config", PRIMARY_COLOR);
        exportConfigButton.addActionListener(e -> exportConfiguration());
        toolsPanel.add(exportConfigButton, gbc);
        
        gbc.gridx++;
        JButton importConfigButton = createStyledButton("📥 Import Config", PRIMARY_COLOR);
        importConfigButton.addActionListener(e -> importConfiguration());
        toolsPanel.add(importConfigButton, gbc);
        
        return toolsPanel;
    }

    private JPanel createManualSyncPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 12));
        panel.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));

        JLabel intro = new JLabel(
            "<html><body style='width:100%'>"
                    + "Select an inclusive date range. All punch rows for those calendar days are loaded "
                    + "<b>regardless of IsSync</b>, sent to the sync server, and marked synced when accepted. "
                    + "Click the calendar button next to a date to pick it.</body></html>");
        intro.setFont(NORMAL_FONT);
        intro.setBorder(BorderFactory.createEmptyBorder(0, 4, 4, 4));
        panel.add(intro, BorderLayout.NORTH);

        Calendar cal = Calendar.getInstance();
        clearCalTime(cal);
        Date endDay = cal.getTime();
        cal.add(Calendar.DAY_OF_MONTH, -7);
        Date startDay = cal.getTime();
        SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd");

        JPanel startField = createDateFieldWithCalendar(df.format(startDay));
        manualSyncStartField = (JTextField) startField.getClientProperty("dateField");
        JPanel endField = createDateFieldWithCalendar(df.format(endDay));
        manualSyncEndField = (JTextField) endField.getClientProperty("dateField");

        manualSyncRunButton = createStyledButton("Sync attendance for selected range", SUCCESS_COLOR);
        manualSyncRunButton.addActionListener(e -> runManualDateRangeSync());

        JPanel row = new JPanel(new FlowLayout(FlowLayout.CENTER, 12, 8));
        row.setOpaque(false);
        row.setBorder(new TitledBorder("Date range (inclusive)"));
        row.add(new JLabel("Start:"));
        row.add(startField);
        row.add(new JLabel("End:"));
        row.add(endField);
        row.add(manualSyncRunButton);

        manualSyncProgress = new JProgressBar();
        manualSyncProgress.setPreferredSize(new Dimension(220, 16));
        manualSyncProgress.setStringPainted(true);
        manualSyncProgress.setString("Idle");
        manualSyncProgress.setVisible(false);

        JPanel topControls = new JPanel(new BorderLayout(0, 6));
        topControls.setOpaque(false);
        topControls.add(row, BorderLayout.NORTH);
        JPanel progressWrap = new JPanel(new FlowLayout(FlowLayout.CENTER));
        progressWrap.setOpaque(false);
        progressWrap.add(manualSyncProgress);
        topControls.add(progressWrap, BorderLayout.SOUTH);

        JPanel mid = new JPanel(new BorderLayout(0, 10));
        mid.setOpaque(false);
        mid.add(topControls, BorderLayout.NORTH);

        manualSyncStatusArea = new JTextArea();
        manualSyncStatusArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        manualSyncStatusArea.setEditable(false);
        manualSyncStatusArea.setLineWrap(true);
        manualSyncStatusArea.setWrapStyleWord(true);
        manualSyncStatusArea.setText("Results will appear here.\n");
        JScrollPane statusScroll = new JScrollPane(manualSyncStatusArea);
        statusScroll.setBorder(new TitledBorder("Last run"));
        mid.add(statusScroll, BorderLayout.CENTER);

        panel.add(mid, BorderLayout.CENTER);

        return panel;
    }

    /** Compact date field with a visible calendar button (no emoji — reliable on Linux). */
    private JPanel createDateFieldWithCalendar(String initialYyyyMmDd) {
        JPanel wrap = new JPanel(new BorderLayout(0, 0));
        wrap.setOpaque(true);
        wrap.setBackground(Color.WHITE);
        wrap.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(AppTheme.BORDER),
                BorderFactory.createEmptyBorder(0, 0, 0, 0)));
        wrap.setPreferredSize(new Dimension(150, 30));

        JTextField field = new JTextField(initialYyyyMmDd, 10);
        field.setFont(NORMAL_FONT);
        field.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 4));
        field.setOpaque(false);

        JButton calBtn = new JButton("Cal");
        calBtn.setFont(NORMAL_FONT.deriveFont(Font.BOLD, 11f));
        calBtn.setForeground(AppTheme.PRIMARY_DARK);
        calBtn.setBackground(AppTheme.SURFACE);
        calBtn.setOpaque(true);
        calBtn.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 1, 0, 0, AppTheme.BORDER),
                BorderFactory.createEmptyBorder(4, 8, 4, 8)));
        calBtn.setFocusable(false);
        calBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        calBtn.setToolTipText("Open calendar");
        calBtn.addActionListener(e -> showCalendarPopup(field, wrap));

        wrap.add(field, BorderLayout.CENTER);
        wrap.add(calBtn, BorderLayout.EAST);
        wrap.putClientProperty("dateField", field);
        return wrap;
    }

    private void showCalendarPopup(JTextField field, JComponent anchor) {
        Date current = parseManualDate(field.getText());
        if (current == null) {
            current = new Date();
        }
        CalendarDatePicker picker = new CalendarDatePicker(current);
        JPopupMenu popup = new JPopupMenu();
        popup.setBorder(BorderFactory.createLineBorder(AppTheme.BORDER));
        popup.add(picker);
        picker.setOnChange(d -> {
            field.setText(new SimpleDateFormat("yyyy-MM-dd").format(d));
            popup.setVisible(false);
        });
        popup.show(anchor, 0, anchor.getHeight());
    }

    private Date parseManualDate(String text) {
        try {
            SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd");
            df.setLenient(false);
            Date d = df.parse(text.trim());
            Calendar c = Calendar.getInstance();
            c.setTime(d);
            clearCalTime(c);
            return c.getTime();
        } catch (Exception e) {
            return null;
        }
    }

    private static void clearCalTime(Calendar cal) {
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
    }

    private void runManualDateRangeSync() {
        Date start = parseManualDate(manualSyncStartField.getText());
        Date end = parseManualDate(manualSyncEndField.getText());
        if (start == null || end == null) {
            AppTheme.showMessage(this, "Enter dates as yyyy-MM-dd or pick them with the calendar icon.", "Invalid date", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (start.after(end)) {
            AppTheme.showMessage(this, "Start date must be on or before end date.", "Invalid range", JOptionPane.WARNING_MESSAGE);
            return;
        }

        manualSyncRunButton.setEnabled(false);
        manualSyncProgress.setVisible(true);
        manualSyncProgress.setIndeterminate(true);
        manualSyncProgress.setString("Syncing…");
        appendLog("📅 Manual sync started (range " + new SimpleDateFormat("yyyy-MM-dd").format(start) + " … " + new SimpleDateFormat("yyyy-MM-dd").format(end) + ")");

        SwingWorker<ManualSyncResult, Void> worker = new SwingWorker<ManualSyncResult, Void>() {
            @Override
            protected ManualSyncResult doInBackground() {
                AttendanceSync sync = new AttendanceSync();
                return sync.manualSyncByDateRange(start, end);
            }

            @Override
            protected void done() {
                manualSyncRunButton.setEnabled(true);
                manualSyncProgress.setIndeterminate(false);
                manualSyncProgress.setVisible(false);
                manualSyncProgress.setString("Idle");
                try {
                    ManualSyncResult r = get();
                    if (r.hasFatalError()) {
                        String msg = r.getErrorMessage() != null ? r.getErrorMessage() : "Unknown error";
                        manualSyncStatusArea.setText("Error: " + msg + "\n");
                        appendLog("❌ Manual sync failed: " + msg);
                        AppTheme.showMessage(AttendanceSyncGUI.this, "Manual sync failed:\n" + msg, "Manual sync", JOptionPane.ERROR_MESSAGE);
                        return;
                    }
                    String summary = String.format(
                        "Finished.%nTotal rows: %d%nAccepted by server (marked synced): %d%nNot accepted / skipped: %d%n",
                        r.getTotalRecords(), r.getSuccessCount(), r.getFailedCount());
                    manualSyncStatusArea.setText(summary);
                    appendLog("✅ Manual sync finished: total=" + r.getTotalRecords()
                        + " ok=" + r.getSuccessCount() + " not ok=" + r.getFailedCount());
                    AppTheme.showMessage(AttendanceSyncGUI.this, summary, "Manual sync complete", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception e) {
                    manualSyncStatusArea.setText("Error: " + e.getMessage());
                    appendLog("❌ Manual sync error: " + e.getMessage());
                    AppTheme.showMessage(AttendanceSyncGUI.this, "Manual sync error: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                }
            }
        };
        worker.execute();
    }
    
    private JPanel createStatusBar() {
        JPanel statusBar = new JPanel(new BorderLayout());
        statusBar.setBorder(BorderFactory.createLoweredBevelBorder());
        statusBar.setPreferredSize(new Dimension(0, 25));
        
        JLabel statusBarLabel = new JLabel("Ready");
        statusBarLabel.setBorder(BorderFactory.createEmptyBorder(2, 10, 2, 10));
        statusBar.add(statusBarLabel, BorderLayout.WEST);
        
        JLabel timeLabel = new JLabel(new SimpleDateFormat("HH:mm:ss").format(new Date()));
        timeLabel.setBorder(BorderFactory.createEmptyBorder(2, 10, 2, 10));
        statusBar.add(timeLabel, BorderLayout.EAST);
        
        return statusBar;
    }
    
    // Service control methods
    private void startService() {
        if (isServiceRunning) {
            AppTheme.showMessage(this, "Service is already running!", "Service Status", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        
        try {
            attendanceSync = new AttendanceSync();
            syncThread = new Thread(attendanceSync);
            syncThread.start();
            
            isServiceRunning = true;
            serviceStartTime = System.currentTimeMillis();
            
            updateControlButtons();
            updateStatusDisplay("Running", SUCCESS_COLOR);
            updateTrayTooltip();
            appendLog("✅ AttendanceSync service started successfully");
            
        } catch (Exception e) {
            appendLog("❌ Failed to start service: " + e.getMessage());
            AppTheme.showMessage(this, "Failed to start service: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
        }
    }
    
    private void stopService() {
        if (!isServiceRunning) {
            AppTheme.showMessage(this, "Service is not running!", "Service Status", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        
        try {
            if (attendanceSync != null) {
                attendanceSync.requestStop();
            }
            if (syncThread != null && syncThread.isAlive()) {
                syncThread.interrupt();
                try {
                    syncThread.join(3000);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                }
            }
            
            isServiceRunning = false;
            serviceStartTime = 0;
            
            updateControlButtons();
            updateStatusDisplay("Stopped", ERROR_COLOR);
            updateTrayTooltip();
            appendLog("⏹ AttendanceSync service stopped");
            
        } catch (Exception e) {
            appendLog("❌ Error stopping service: " + e.getMessage());
        }
    }
    
    private void restartService() {
        appendLog("🔄 Restarting AttendanceSync service...");
        stopService();
        
        // Wait a moment before restarting
        Timer restartTimer = new Timer();
        restartTimer.schedule(new TimerTask() {
            @Override
            public void run() {
                SwingUtilities.invokeLater(() -> startService());
            }
        }, 2000);
    }
    
    // Utility methods for GUI components
    private JButton createStyledButton(String text, Color color) {
        JButton button = new JButton(text);
        button.setFont(NORMAL_FONT);
        button.setBackground(color);
        button.setForeground(Color.WHITE);
        button.setOpaque(true);
        button.setBorderPainted(false);
        button.setFocusPainted(false);
        button.setCursor(new Cursor(Cursor.HAND_CURSOR));
        return button;
    }
    
    private void addSectionHeader(JPanel panel, GridBagConstraints gbc, String text) {
        gbc.gridx = 0; gbc.gridy++; gbc.gridwidth = 2;
        JLabel headerLabel = new JLabel(text);
        headerLabel.setFont(HEADER_FONT);
        headerLabel.setForeground(PRIMARY_COLOR);
        panel.add(headerLabel, gbc);
        gbc.gridy++;
    }
    
    private JTextField addConfigField(JPanel panel, GridBagConstraints gbc, String labelText, String defaultValue) {
        gbc.gridx = 0; gbc.gridy++; gbc.gridwidth = 1;
        JLabel label = new JLabel(labelText);
        label.setFont(NORMAL_FONT);
        panel.add(label, gbc);
        
        gbc.gridx = 1; gbc.fill = GridBagConstraints.HORIZONTAL; gbc.weightx = 1.0;
        JTextField field = new JTextField(defaultValue, 20);
        field.setFont(NORMAL_FONT);
        panel.add(field, gbc);
        gbc.weightx = 0.0; gbc.fill = GridBagConstraints.NONE;
        configEditableFields.add(field);
        return field;
    }
    
    private JPasswordField addPasswordField(JPanel panel, GridBagConstraints gbc, String labelText) {
        gbc.gridx = 0; gbc.gridy++; gbc.gridwidth = 1;
        JLabel label = new JLabel(labelText);
        label.setFont(NORMAL_FONT);
        panel.add(label, gbc);
        
        gbc.gridx = 1; gbc.fill = GridBagConstraints.HORIZONTAL; gbc.weightx = 1.0;
        JPasswordField field = new JPasswordField(20);
        field.setFont(NORMAL_FONT);
        panel.add(field, gbc);
        gbc.weightx = 0.0; gbc.fill = GridBagConstraints.NONE;
        configEditableFields.add(field);
        return field;
    }

    private void applyFormToProperties(Properties config) {
        DbEngine engine = (DbEngine) dbTypeCombo.getSelectedItem();
        config.setProperty("db.type", engine != null ? engine.getId() : "sqlserver");
        config.setProperty("db.host", dbHostField.getText());
        config.setProperty("db.port", dbPortField.getText());
        config.setProperty("db.name", resolveConfigDatabaseName());
        config.setProperty("db.username", dbUsernameField.getText());
        config.setProperty("db.password", new String(dbPasswordField.getPassword()));
        config.setProperty("db.table", resolveConfigTableName());
        config.setProperty("db.column.machine", configMachinePicker.resolveName("MachineNo"));
        config.setProperty("db.column.card", configCardPicker.resolveName("CardNo"));
        config.setProperty("db.column.punch_time", configPunchPicker.resolveName("PunchDatetime"));
        config.setProperty("db.column.is_sync", configSyncPicker.resolveName("IsSync"));
        String synced = configSyncedValueField.getText().trim();
        config.setProperty("db.column.is_sync.synced_value", synced.isEmpty() ? "1" : synced);
        config.setProperty("db.column.is_sync.unsynced_values", "0,NULL");
        config.setProperty("school.code", schoolCodeField.getText());
        config.setProperty("school.name", schoolNameField.getText());
        config.setProperty("api.primary.url",
                SyncServerUrls.fullUrl(schoolCodeField.getText(), apiPrimaryField.getText()));
        config.setProperty("api.fallback.url", "");
        config.setProperty("api.timeout", apiTimeoutField.getText());
        config.setProperty("app.sleep.interval", sleepIntervalField.getText());
        config.setProperty("app.debug.enabled", String.valueOf(debugEnabledBox.isSelected()));
        config.setProperty("machine.ids", machineIdsField.getText());
        config.setProperty("setup.completed", "true");
    }
    
    private void updateControlButtons() {
        startButton.setEnabled(!isServiceRunning);
        stopButton.setEnabled(isServiceRunning);
        restartButton.setEnabled(isServiceRunning);
    }
    
    private void updateStatusDisplay(String status, Color color) {
        statusLabel.setText("Service Status: " + status);
        statusLabel.setForeground(color);
        statusProgress.setString("Service " + status);
        statusProgress.setForeground(color);
        statusProgress.setValue(isServiceRunning ? 100 : 0);
    }
    
    private void appendLog(String message) {
        SwingUtilities.invokeLater(() -> {
            if (logTextArea == null) {
                return;
            }
            String timestamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date());
            logTextArea.append("[" + timestamp + "]  " + message + "\n");
            logTextArea.setCaretPosition(logTextArea.getDocument().getLength());
        });
    }

    private void appendLogSeparator(String title) {
        SwingUtilities.invokeLater(() -> {
            if (logTextArea == null) {
                return;
            }
            logTextArea.append("\n");
            logTextArea.append("──────── " + title + " ────────\n");
            logTextArea.setCaretPosition(logTextArea.getDocument().getLength());
        });
    }
    
    // Configuration methods
    private void loadConfiguration() {
        try {
            Properties config = ConfigManager.loadProperties();

            dbTypeCombo.setSelectedItem(DbEngine.fromId(config.getProperty("db.type", "sqlserver")));
            dbHostField.setText(config.getProperty("db.host", "localhost"));
            dbPortField.setText(config.getProperty("db.port", "1433"));
            dbUsernameField.setText(config.getProperty("db.username", "sa"));
            dbPasswordField.setText(config.getProperty("db.password", ""));

            String dbName = config.getProperty("db.name", "Realtime");
            String table = config.getProperty("db.table", "Tran_MachineRawPunch");
            String machine = config.getProperty("db.column.machine", "MachineNo");
            String card = config.getProperty("db.column.card", "CardNo");
            String punch = config.getProperty("db.column.punch_time", "PunchDatetime");
            String sync = config.getProperty("db.column.is_sync", "IsSync");
            configSyncedValueField.setText(config.getProperty("db.column.is_sync.synced_value", "1"));
            seedConfigSchemaFromValues(dbName, table, machine, card, punch, sync);

            schoolCodeField.setText(config.getProperty("school.code", "demo"));
            schoolNameField.setText(config.getProperty("school.name", "Demo School"));

            String syncUrl = config.getProperty("api.primary.url", "");
            if (syncUrl == null || syncUrl.isBlank()) {
                syncUrl = SyncServerUrls.defaultFullUrl(schoolCodeField.getText());
            }
            apiPrimaryField.setText(SyncServerUrls.pathFromFullUrl(syncUrl));
            apiTimeoutField.setText(config.getProperty("api.timeout", "30000"));

            sleepIntervalField.setText(config.getProperty("app.sleep.interval", "60000"));
            machineIdsField.setText(config.getProperty("machine.ids", "101,102,103,104,105,106"));
            debugEnabledBox.setSelected(Boolean.parseBoolean(config.getProperty("app.debug.enabled", "true")));

            if (configDbTestLabel != null) {
                configDbTestLabel.setText(" ");
            }
            if (configSchemaPreviewLabel != null) {
                configSchemaPreviewLabel.setText(" ");
            }
            if (configApiTestLabel != null) {
                configApiTestLabel.setText(" ");
            }

            appendLog("Configuration loaded successfully");

        } catch (Exception e) {
            appendLog("Failed to load configuration: " + e.getMessage());
            AppTheme.showMessage(this, "Failed to load configuration: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
        }
    }
    
    private void saveConfiguration() {
        try {
            if (isConfigNewDatabaseSelected() || isConfigNewTableSelected()
                    || configMachinePicker.isCreateNew() || configCardPicker.isCreateNew()
                    || configPunchPicker.isCreateNew() || configSyncPicker.isCreateNew()) {
                if (!provisionConfigSchemaIfNeeded()) {
                    return;
                }
            }
            Properties config = ConfigManager.loadProperties();
            applyFormToProperties(config);
            ConfigManager.markSetupComplete(config);
            appendLogSeparator("Configuration");
            appendLog("Configuration updated successfully");
            AppTheme.showMessage(this, "Configuration updated successfully!", "Success", JOptionPane.INFORMATION_MESSAGE);
            if (attendanceSync != null) {
                attendanceSync.reloadConfiguration();
            }
        } catch (IOException e) {
            appendLog("Failed to update configuration: " + e.getMessage());
            AppTheme.showMessage(this, "Failed to update configuration: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
        }
    }
    
    private void resetConfiguration() {
        int option = AppTheme.showConfirm(this, "Are you sure you want to reset all configuration to default values?", "Reset Configuration", JOptionPane.YES_NO_OPTION);
            
        if (option == JOptionPane.YES_OPTION) {
            Properties defaults = ConfigManager.defaultProperties();
            try {
                ConfigManager.saveProperties(defaults);
            } catch (IOException ignored) {
            }
            loadConfiguration();
            appendLog("Configuration reset to defaults");
        }
    }
    
    // Test methods
    private void testDatabaseConnection() {
        appendLog("🔌 Testing database connection...");
        if (configEditMode) {
            configDbTestOk = false;
            configPreviewOk = false;
            refreshConfigUpdateEnabled();
            if (configDbTestLabel != null) {
                configDbTestLabel.setForeground(AppTheme.MUTED);
                configDbTestLabel.setText("Testing...");
            }
        }

        final DatabaseConfig server = configServerFromFields();
        SwingWorker<SqlServerTcpHelper.Diagnosis, Void> worker = new SwingWorker<>() {
            @Override
            protected SqlServerTcpHelper.Diagnosis doInBackground() {
                try {
                    boolean ok = DatabaseConnectionFactory.testServerConnection(server);
                    if (ok) {
                        return null;
                    }
                    return SqlServerTcpHelper.diagnose(server, new Exception("Connection check failed"));
                } catch (Exception e) {
                    return SqlServerTcpHelper.diagnose(server, e);
                }
            }

            @Override
            protected void done() {
                try {
                    SqlServerTcpHelper.Diagnosis diagnosis = get();
                    if (diagnosis == null) {
                        configDbTestOk = configEditMode;
                        appendLog("✅ Database connection successful!");
                        if (configDbTestLabel != null) {
                            configDbTestLabel.setForeground(AppTheme.SUCCESS);
                            configDbTestLabel.setText("Connected successfully");
                        }
                        if (configEditMode) {
                            refreshConfigDatabasesAsync();
                        }
                    } else {
                        configDbTestOk = false;
                        appendLog("❌ " + diagnosis.shortLabel);
                        if (configDbTestLabel != null) {
                            configDbTestLabel.setForeground(AppTheme.DANGER);
                            configDbTestLabel.setText(diagnosis.shortLabel);
                        }
                        offerSqlServerTcpFix(server, diagnosis);
                    }
                } catch (Exception e) {
                    configDbTestOk = false;
                    SqlServerTcpHelper.Diagnosis diagnosis = SqlServerTcpHelper.diagnose(server, e);
                    appendLog("❌ " + diagnosis.shortLabel);
                    if (configDbTestLabel != null) {
                        configDbTestLabel.setForeground(AppTheme.DANGER);
                        configDbTestLabel.setText(diagnosis.shortLabel);
                    }
                    offerSqlServerTcpFix(server, diagnosis);
                }
                refreshConfigUpdateEnabled();
            }
        };

        worker.execute();
    }

    private void offerSqlServerTcpFix(DatabaseConfig server, SqlServerTcpHelper.Diagnosis diagnosis) {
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
        if (configDbTestLabel != null) {
            configDbTestLabel.setText("Enabling TCP/IP (Administrator required)...");
        }
        SwingWorker<SqlServerTcpHelper.FixResult, Void> fixer = new SwingWorker<>() {
            @Override
            protected SqlServerTcpHelper.FixResult doInBackground() {
                return SqlServerTcpHelper.enableTcpPort1433(diagnosis.instanceName);
            }

            @Override
            protected void done() {
                try {
                    SqlServerTcpHelper.FixResult result = get();
                    appendLog(result.success ? "✅ " + result.message.replace('\n', ' ')
                            : "❌ " + result.message.replace('\n', ' '));
                    AppTheme.showMessage(AttendanceSyncGUI.this, result.message,
                            result.success ? "TCP enabled" : "Could not enable TCP",
                            result.success ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.ERROR_MESSAGE);
                    if (result.success) {
                        if (dbHostField != null) {
                            dbHostField.setText("localhost");
                        }
                        if (dbPortField != null) {
                            dbPortField.setText("1433");
                        }
                        if (configDbTestLabel != null) {
                            configDbTestLabel.setForeground(AppTheme.MUTED);
                            configDbTestLabel.setText("TCP updated — click Test connection again.");
                        }
                        invalidateConfigDbTest();
                    }
                } catch (Exception e) {
                    appendLog("❌ TCP fix failed: " + e.getMessage());
                }
            }
        };
        fixer.execute();
    }

    private void testApiConnection() {
        appendLog("🌐 Testing API connection...");
        if (configEditMode) {
            saveConfigurationSilent();
            configApiTestOk = false;
            refreshConfigUpdateEnabled();
            if (configApiTestLabel != null) {
                configApiTestLabel.setForeground(AppTheme.MUTED);
                configApiTestLabel.setText("Testing...");
            }
        }

        SwingWorker<String, Void> worker = new SwingWorker<>() {
            @Override
            protected String doInBackground() {
                try {
                    if (attendanceSync == null) {
                        attendanceSync = new AttendanceSync();
                    } else {
                        attendanceSync.reloadConfiguration();
                    }
                    attendanceSync.testApi();
                    return "success";
                } catch (Exception e) {
                    return "error: " + e.getMessage();
                }
            }

            @Override
            protected void done() {
                try {
                    String result = get();
                    if (result.equals("success")) {
                        configApiTestOk = configEditMode;
                        appendLog("✅ API connection test completed!");
                        if (configApiTestLabel != null) {
                            configApiTestLabel.setForeground(AppTheme.SUCCESS);
                            configApiTestLabel.setText("Sync server reached successfully");
                        }
                        if (!configEditMode) {
                            AppTheme.showMessage(AttendanceSyncGUI.this,
                                    "Sync server test completed.", "Test Result",
                                    JOptionPane.INFORMATION_MESSAGE);
                        }
                    } else {
                        configApiTestOk = false;
                        appendLog("❌ API test failed: " + result);
                        if (configApiTestLabel != null) {
                            configApiTestLabel.setForeground(AppTheme.DANGER);
                            configApiTestLabel.setText("Could not reach the sync server.");
                        }
                        AppTheme.showMessage(AttendanceSyncGUI.this,
                                "Could not reach the sync server.", "Test Result",
                                JOptionPane.ERROR_MESSAGE);
                    }
                } catch (Exception e) {
                    configApiTestOk = false;
                    appendLog("❌ API test error: " + e.getMessage());
                    if (configApiTestLabel != null) {
                        configApiTestLabel.setForeground(AppTheme.DANGER);
                        configApiTestLabel.setText("Could not reach the sync server.");
                    }
                }
                refreshConfigUpdateEnabled();
            }
        };

        worker.execute();
    }
    
    // System tray methods
    private void setupSystemTray() {
        if (!SystemTray.isSupported()) {
            appendLog("⚠️ System tray is not supported");
            return;
        }
        
        try {
            systemTray = SystemTray.getSystemTray();
            
            // Create tray icon
            Image trayImage = AppIcon.createTrayIcon();
            trayIcon = new TrayIcon(trayImage, "AttendanceSync");
            trayIcon.setImageAutoSize(true);
            
            // Create popup menu
            PopupMenu trayMenu = new PopupMenu();
            
            MenuItem showItem = new MenuItem("Show Console");
            showItem.addActionListener(e -> {
                setVisible(true);
                setState(JFrame.NORMAL);
                toFront();
            });
            
            MenuItem startItem = new MenuItem("Start Service");
            startItem.addActionListener(e -> startService());
            
            MenuItem stopItem = new MenuItem("Stop Service");
            stopItem.addActionListener(e -> stopService());
            
            MenuItem exitItem = new MenuItem("Exit");
            exitItem.addActionListener(e -> {
                if (isServiceRunning) {
                    stopService();
                }
                System.exit(0);
            });
            
            trayMenu.add(showItem);
            trayMenu.addSeparator();
            trayMenu.add(startItem);
            trayMenu.add(stopItem);
            trayMenu.addSeparator();
            trayMenu.add(exitItem);
            
            trayIcon.setPopupMenu(trayMenu);
            
            // Double-click to show window
            trayIcon.addActionListener(e -> {
                setVisible(true);
                setState(JFrame.NORMAL);
                toFront();
            });
            
            systemTray.add(trayIcon);
            updateTrayTooltip();
            appendLog("System tray enabled — you can close the window and keep syncing from the tray");
            
        } catch (Exception e) {
            appendLog("System tray unavailable: " + e.getMessage());
        }
    }
    
    private void minimizeToTray() {
        if (systemTray != null && trayIcon != null) {
            setVisible(false);
            updateTrayTooltip();
            // No desktop toast — status stays in the tray icon / Monitoring tab
        } else {
            setState(JFrame.ICONIFIED);
        }
    }

    private void updateTrayTooltip() {
        if (trayIcon == null) {
            return;
        }
        trayIcon.setToolTip(isServiceRunning
                ? "AttendanceSync — sync running (double-click to open)"
                : "AttendanceSync — sync stopped (double-click to open)");
    }
    
    // Additional utility methods
    private void startStatusTimer() {
        statusTimer = new Timer();
        statusTimer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                SwingUtilities.invokeLater(() -> {
                    updateUptime();
                    updateStatistics();
                });
            }
        }, 1000, 1000);
    }
    
    private void updateUptime() {
        if (isServiceRunning && serviceStartTime > 0) {
            long uptime = System.currentTimeMillis() - serviceStartTime;
            long hours = uptime / (1000 * 60 * 60);
            long minutes = (uptime % (1000 * 60 * 60)) / (1000 * 60);
            long seconds = (uptime % (1000 * 60)) / 1000;
            
            uptimeLabel.setText(String.format("Uptime: %02d:%02d:%02d", hours, minutes, seconds));
        } else {
            uptimeLabel.setText("Uptime: --");
        }
    }
    
    private void updateStatistics() {
        if (statsTableModel == null) {
            return;
        }
        String serviceUptime = "--";
        if (isServiceRunning && serviceStartTime > 0) {
            serviceUptime = formatDuration(System.currentTimeMillis() - serviceStartTime);
        }
        if (serviceRuntimeLabel != null) {
            serviceRuntimeLabel.setText(serviceUptime);
            serviceRuntimeLabel.setForeground(isServiceRunning ? AppTheme.SUCCESS : AppTheme.MUTED);
        }

        statsTableModel.setRowCount(0);
        statsTableModel.addRow(new Object[]{"Service status", isServiceRunning ? "Running" : "Stopped", "Background sync service"});
        statsTableModel.addRow(new Object[]{"Service uptime", serviceUptime, "Counts only while Start Service is active"});
        statsTableModel.addRow(new Object[]{"Sync cycles", syncCount, "Total sync cycles executed"});
        statsTableModel.addRow(new Object[]{"Successful syncs", successCount, "Records successfully synchronized"});
        statsTableModel.addRow(new Object[]{"Failed syncs", errorCount, "Records that failed to sync"});

        int decided = successCount + errorCount;
        if (decided > 0) {
            double successRate = (double) successCount / decided * 100;
            statsTableModel.addRow(new Object[]{"Success rate", String.format("%.1f%%", successRate), "Share of successful record syncs"});
        }

        Runtime runtime = Runtime.getRuntime();
        long totalMemory = runtime.totalMemory() / (1024 * 1024);
        long freeMemory = runtime.freeMemory() / (1024 * 1024);
        long usedMemory = totalMemory - freeMemory;
        statsTableModel.addRow(new Object[]{"Memory used", usedMemory + " MB", "Current memory usage"});
        statsTableModel.addRow(new Object[]{"Memory total", totalMemory + " MB", "Total allocated memory"});
    }

    private static String formatDuration(long ms) {
        long hours = ms / (1000 * 60 * 60);
        long minutes = (ms % (1000 * 60 * 60)) / (1000 * 60);
        long seconds = (ms % (1000 * 60)) / 1000;
        return String.format("%02d:%02d:%02d", hours, minutes, seconds);
    }
    
    private void saveLogs() {
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setSelectedFile(new File("attendance-sync-" + new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date()) + ".log"));
        
        if (fileChooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                File file = fileChooser.getSelectedFile();
                PrintWriter writer = new PrintWriter(file);
                writer.write(logTextArea.getText());
                writer.close();
                
                appendLog("✅ Logs saved to: " + file.getAbsolutePath());
                AppTheme.showMessage(this, "Logs saved successfully!", "Success", JOptionPane.INFORMATION_MESSAGE);
                
            } catch (IOException e) {
                appendLog("❌ Failed to save logs: " + e.getMessage());
                AppTheme.showMessage(this, "Failed to save logs: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }
    
    private void showSystemInfo() {
        StringBuilder info = new StringBuilder();
        info.append("System Information\n");
        info.append("==================\n\n");
        info.append("Computer OS: ").append(System.getProperty("os.name")).append("\n");
        info.append("OS Version: ").append(System.getProperty("os.version")).append("\n");
        info.append("User: ").append(System.getProperty("user.name")).append("\n");
        info.append("App folder: ").append(ConfigManager.appHome()).append("\n");
        
        Runtime runtime = Runtime.getRuntime();
        info.append("Processors: ").append(runtime.availableProcessors()).append("\n");
        info.append("Memory (max): ").append(runtime.maxMemory() / (1024 * 1024)).append(" MB\n");
        info.append("Memory (used): ").append(
                (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)).append(" MB\n");
        
        JTextArea textArea = new JTextArea(info.toString());
        textArea.setEditable(false);
        textArea.setFont(new Font("Monospaced", Font.PLAIN, 12));
        
        JScrollPane scrollPane = new JScrollPane(textArea);
        scrollPane.setPreferredSize(new Dimension(500, 400));
        
        AppTheme.showMessage(this, scrollPane, "System Information", JOptionPane.INFORMATION_MESSAGE);
    }
    
    private void openLogsFolder() {
        try {
            File logsDir = ConfigManager.logsDir().toFile();
            if (!logsDir.exists()) {
                logsDir = new File(System.getProperty("user.dir"));
            }
            
            Desktop.getDesktop().open(logsDir);
        } catch (Exception e) {
            appendLog("❌ Failed to open logs folder: " + e.getMessage());
            AppTheme.showMessage(this, "Failed to open logs folder: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
        }
    }
    
    private void exportConfiguration() {
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setSelectedFile(new File("attendancesync-config-" + new SimpleDateFormat("yyyyMMdd").format(new Date()) + ".properties"));
        
        if (fileChooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                File source = ConfigManager.configFile().toFile();
                File destination = fileChooser.getSelectedFile();
                
                Files.copy(source.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
                
                appendLog("✅ Configuration exported to: " + destination.getAbsolutePath());
                AppTheme.showMessage(this, "Configuration exported successfully!", "Success", JOptionPane.INFORMATION_MESSAGE);
                
            } catch (Exception e) {
                appendLog("❌ Failed to export configuration: " + e.getMessage());
                AppTheme.showMessage(this, "Failed to export configuration: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }
    
    private void importConfiguration() {
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Properties Files", "properties"));
        
        if (fileChooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            int option = AppTheme.showConfirm(this, "This will replace your current configuration. Are you sure?", "Import Configuration", JOptionPane.YES_NO_OPTION);
                
            if (option == JOptionPane.YES_OPTION) {
                try {
                    File source = fileChooser.getSelectedFile();
                    File destination = ConfigManager.configFile().toFile();
                    
                    Files.copy(source.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    
                    loadConfiguration();
                    appendLog("✅ Configuration imported from: " + source.getAbsolutePath());
                    AppTheme.showMessage(this, "Configuration imported successfully!", "Success", JOptionPane.INFORMATION_MESSAGE);
                    
                } catch (Exception e) {
                    appendLog("❌ Failed to import configuration: " + e.getMessage());
                    AppTheme.showMessage(this, "Failed to import configuration: " + e.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                }
            }
        }
    }
    
    private void showAboutDialog() {
        StringBuilder about = new StringBuilder();
        about.append(Branding.PRODUCT_NAME).append("\n");
        about.append(Branding.TAGLINE).append("\n\n");
        about.append("Version: 2.0\n");
        about.append("Date: ").append(new SimpleDateFormat("yyyy-MM-dd").format(new Date())).append("\n\n");
        about.append("Syncs biometric attendance punches from your\n");
        about.append("school database to the attendance server.\n\n");
        about.append("• Start and monitor sync\n");
        about.append("• Easy setup and settings\n");
        about.append("• Live activity view\n");
        about.append("• Manual sync by date\n");
        about.append("• Connection tests\n");

        AppTheme.showMessage(this, about.toString(), "About " + Branding.PRODUCT_NAME, JOptionPane.INFORMATION_MESSAGE, AppIcon.createApplicationIcon());
    }
    
    // Live log monitoring methods
    private void startLiveLogMonitoring() {
        if (logMonitoringActive) {
            return;
        }

        logMonitoringActive = true;
        loadFilteredLogs();

        logWatchThread = new Thread(() -> {
            Path logFilePath = ConfigManager.logFile();
            try {
                Path logDir = logFilePath.getParent();
                if (logDir != null && !Files.exists(logDir)) {
                    Files.createDirectories(logDir);
                }
                if (!Files.exists(logFilePath)) {
                    Files.createFile(logFilePath);
                }
                synchronized (this) {
                    lastLogFileSize = Files.size(logFilePath);
                    logReadLeftover = "";
                }
                SwingUtilities.invokeLater(() -> {
                    appendLogSeparator("Monitoring");
                    appendLog("Live log monitoring started");
                });

                while (logMonitoringActive) {
                    readNewLogContent(logFilePath);
                    Thread.sleep(400);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException e) {
                if (logMonitoringActive) {
                    SwingUtilities.invokeLater(() ->
                            appendLog("❌ Log monitoring error: " + e.getMessage()));
                }
            }
        }, "AttendanceSync-LogPoller");

        logWatchThread.setDaemon(true);
        logWatchThread.start();
    }

    private void stopLiveLogMonitoring() {
        logMonitoringActive = false;

        if (logWatchThread != null) {
            logWatchThread.interrupt();
            logWatchThread = null;
        }

        appendLog("⏹ Live log monitoring stopped");
    }

    private void readNewLogContent(Path logFilePath) {
        java.util.List<String> batch = new java.util.ArrayList<>();
        synchronized (this) {
            try {
                if (!Files.exists(logFilePath)) {
                    return;
                }

                long currentSize = Files.size(logFilePath);
                if (currentSize < lastLogFileSize) {
                    // Log rotated / truncated
                    lastLogFileSize = 0;
                    logReadLeftover = "";
                }
                if (currentSize == lastLogFileSize) {
                    return;
                }

                int toRead = (int) Math.min(currentSize - lastLogFileSize, Integer.MAX_VALUE);
                byte[] data = new byte[toRead];
                try (RandomAccessFile file = new RandomAccessFile(logFilePath.toFile(), "r")) {
                    file.seek(lastLogFileSize);
                    file.readFully(data);
                }
                lastLogFileSize = currentSize;

                String chunk = logReadLeftover + new String(data, java.nio.charset.StandardCharsets.UTF_8);
                logReadLeftover = "";
                int lastNl = chunk.lastIndexOf('\n');
                if (lastNl < 0) {
                    logReadLeftover = chunk;
                    return;
                }
                if (lastNl < chunk.length() - 1) {
                    logReadLeftover = chunk.substring(lastNl + 1);
                    chunk = chunk.substring(0, lastNl + 1);
                }

                for (String line : chunk.split("\n", -1)) {
                    String trimmed = line.replace("\r", "").trim();
                    if (trimmed.isEmpty() || !shouldShowLogLine(trimmed)) {
                        continue;
                    }
                    if (recentDisplayedRawLines.contains(trimmed)) {
                        continue;
                    }
                    rememberDisplayedRawLine(trimmed);
                    batch.add(trimmed);
                }
            } catch (IOException e) {
                SwingUtilities.invokeLater(() ->
                        appendLog("❌ Error reading log file: " + e.getMessage()));
                return;
            }
        }

        if (!batch.isEmpty()) {
            SwingUtilities.invokeLater(() -> {
                for (String logLine : batch) {
                    appendFormattedFileLog(logLine);
                }
            });
        }
    }

    private void rememberDisplayedRawLine(String raw) {
        recentDisplayedRawLines.add(raw);
        while (recentDisplayedRawLines.size() > 300) {
            java.util.Iterator<String> it = recentDisplayedRawLines.iterator();
            if (!it.hasNext()) {
                break;
            }
            it.next();
            it.remove();
        }
    }

    private void loadFilteredLogs() {
        countCycleStatsFromLogs = false;
        try {
            File logFile = ConfigManager.logFile().toFile();
            if (!logFile.exists()) {
                appendLog("📄 Log file not found, live monitoring will show new logs");
                return;
            }

            logTextArea.setText("");
            recentDisplayedRawLines.clear();
            logReadLeftover = "";

            try (BufferedReader reader = Files.newBufferedReader(logFile.toPath(),
                    java.nio.charset.StandardCharsets.UTF_8)) {
                String line;
                java.util.List<String> recentLines = new java.util.ArrayList<>();

                while ((line = reader.readLine()) != null) {
                    String trimmed = line.trim();
                    if (shouldShowLogLine(trimmed)) {
                        recentLines.add(trimmed);
                        if (recentLines.size() > 80) {
                            recentLines.remove(0);
                        }
                    }
                }

                for (String logLine : recentLines) {
                    rememberDisplayedRawLine(logLine);
                    appendFormattedFileLog(logLine);
                }

                logTextArea.setCaretPosition(logTextArea.getDocument().getLength());
                lastLogFileSize = logFile.length();
            }

        } catch (IOException e) {
            appendLog("❌ Failed to load existing logs: " + e.getMessage());
        } finally {
            countCycleStatsFromLogs = true;
        }
    }

    private String lastDisplayedLogMessage = "";

    private boolean shouldShowLogLine(String line) {
        if (line == null || line.trim().isEmpty()) {
            return false;
        }
        String trimmed = line.trim();
        if (trimmed.matches("^\\w{3} \\d{2}, \\d{4} .*com\\.attendance\\.sync\\..*")
                && !trimmed.contains("[")) {
            return false;
        }
        if (trimmed.matches(".*com\\.attendance\\.sync\\.[A-Za-z0-9_]+\\s+[A-Za-z0-9_]+\\s*$")) {
            return false;
        }
        String lowerLine = line.toLowerCase();
        // Monitoring shows only cycle markers + DB + API request/result + cycle summary
        if (lowerLine.contains("api request:") || lowerLine.contains("api success:")
                || lowerLine.contains("api error:")) {
            return true;
        }
        if (lowerLine.contains("database connection successful")
                || lowerLine.contains("database connection failed")
                || lowerLine.contains("sync cycle start")
                || lowerLine.contains("sync cycle end")
                || lowerLine.contains("sync cycle finished")
                || lowerLine.contains("======== sync cycle")
                || lowerLine.contains("no unprocessed records")
                || lowerLine.contains("manual sync")) {
            return true;
        }
        return false;
    }

    private void appendFormattedFileLog(String rawLine) {
        if (logTextArea == null || rawLine == null) {
            return;
        }
        String ts = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date());
        String message = rawLine.trim();

        java.util.regex.Matcher oneLine = java.util.regex.Pattern
                .compile("^(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2})\\s+\\[(\\w+)\\]\\s+(.*)$")
                .matcher(message);
        if (oneLine.find()) {
            ts = oneLine.group(1);
            message = oneLine.group(3).trim();
        } else {
            java.util.regex.Matcher legacy = java.util.regex.Pattern
                    .compile("^(\\w{3} \\d{2}, \\d{4} \\d{1,2}:\\d{2}:\\d{2} [AP]M)\\s+(.*)$")
                    .matcher(message);
            if (legacy.find()) {
                try {
                    Date parsed = new SimpleDateFormat("MMM dd, yyyy h:mm:ss a", java.util.Locale.US)
                            .parse(legacy.group(1));
                    ts = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(parsed);
                } catch (Exception ignored) {
                }
                message = legacy.group(2).trim();
                if (message.startsWith("com.attendance.sync")) {
                    return;
                }
            }
            if (message.startsWith("INFO:") || message.startsWith("WARNING:") || message.startsWith("SEVERE:")) {
                int colon = message.indexOf(':');
                message = message.substring(colon + 1).trim();
            }
        }

        message = redactDomainsInLogMessage(message);
        if (message.isBlank()) {
            return;
        }
        if (message.equals(lastDisplayedLogMessage)) {
            return;
        }
        lastDisplayedLogMessage = message;

        String lower = message.toLowerCase();
        if (lower.contains("sync cycle start") || lower.contains("======== sync cycle start")) {
            logTextArea.append("\n");
            logTextArea.append("════════ SYNC CYCLE START ════════\n");
            logTextArea.setCaretPosition(logTextArea.getDocument().getLength());
            return;
        }
        if (lower.contains("sync cycle end") || lower.contains("======== sync cycle end")) {
            logTextArea.append("════════ SYNC CYCLE END ════════\n");
            logTextArea.append("\n");
            logTextArea.setCaretPosition(logTextArea.getDocument().getLength());
            return;
        }

        String marker = "• ";
        String display = message;
        if (lower.startsWith("api request:")) {
            marker = "→ ";
            display = message.substring("API request:".length()).trim();
            logTextArea.append("\n");
        } else if (lower.startsWith("api error:") || lower.contains("http error")) {
            marker = "✗ ";
        } else if (lower.startsWith("api success:") || lower.contains("cycle finished")
                || lower.contains("success=")) {
            marker = "✓ ";
        }

        if (countCycleStatsFromLogs && lower.contains("sync cycle finished")) {
            java.util.regex.Matcher finished = java.util.regex.Pattern
                    .compile("total=(\\d+)\\s+success=(\\d+)\\s+failed=(\\d+)",
                            java.util.regex.Pattern.CASE_INSENSITIVE)
                    .matcher(message);
            if (finished.find()) {
                syncCount++;
                successCount += Integer.parseInt(finished.group(2));
                errorCount += Integer.parseInt(finished.group(3));
                updateStatistics();
            }
        }

        logTextArea.append("[" + ts + "]  " + marker + display + "\n");
        if (lower.startsWith("api success:") || lower.startsWith("api error:")
                || lower.contains("database connection")) {
            logTextArea.append("\n");
        }
        logTextArea.setCaretPosition(logTextArea.getDocument().getLength());
    }

    /** Hide host through /v1/ in any URL that appears in a log line. */
    private static String redactDomainsInLogMessage(String message) {
        if (message == null || !message.contains("://")) {
            return message;
        }
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(https?://\\S+)")
                .matcher(message);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(
                    SyncServerUrls.redactForLog(m.group(1))));
        }
        m.appendTail(sb);
        return sb.toString();
    }
    
    public static void main(String[] args) {
        AppTheme.install();
        try {
            ConfigManager.ensureDirectories();
        } catch (Exception ignored) {
        }

        boolean serverMode = args.length > 0 && "server".equalsIgnoreCase(args[0]);
        final boolean isServerMode = serverMode;
        SwingUtilities.invokeLater(() -> {
            if (!ConfigManager.isSetupComplete()) {
                SetupWizard wizard = new SetupWizard(null, SetupWizard.Mode.FIRST_RUN);
                wizard.setVisible(true);
                if (!wizard.isCompleted()) {
                    AppTheme.showMessage(null, "Setup was not finished. Please complete setup to continue.", "Setup required", JOptionPane.WARNING_MESSAGE);
                    System.exit(0);
                    return;
                }
            }
            new AttendanceSyncGUI(isServerMode).setVisible(true);
        });
    }
}
