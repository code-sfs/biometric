package com.attendance.sync.gui;

import com.attendance.sync.ConfigManager;
import com.attendance.sync.gui.theme.AppTheme;

import javax.swing.*;

/**
 * Packaged Main-Class: theme → first-run wizard → main GUI.
 * CLI: {@code --help}, {@code --test-connection}, {@code --test-api}.
 * Optional arg {@code server} enables enhanced close protection.
 */
public final class AttendanceSyncLauncher {

    private AttendanceSyncLauncher() {
    }

    public static void main(String[] args) {
        if (args.length > 0) {
            String cmd = args[0];
            if ("--help".equals(cmd) || "--test-connection".equals(cmd) || "--test-api".equals(cmd)) {
                com.attendance.sync.AttendanceSync.main(args);
                return;
            }
        }

        AppTheme.install();
        try {
            ConfigManager.ensureDirectories();
        } catch (Exception ignored) {
        }

        SwingUtilities.invokeLater(() -> {
            boolean server = args.length > 0 && "server".equalsIgnoreCase(args[0]);

            if (!ConfigManager.isSetupComplete()) {
                SetupWizard wizard = new SetupWizard(null, SetupWizard.Mode.FIRST_RUN);
                wizard.setVisible(true);
                if (!wizard.isCompleted()) {
                    AppTheme.showMessage(null,
                            "Setup was not finished. Please complete setup before using the application.",
                            "Setup required", JOptionPane.WARNING_MESSAGE);
                    System.exit(0);
                    return;
                }
            }

            new AttendanceSyncGUI(server).setVisible(true);
        });
    }
}
