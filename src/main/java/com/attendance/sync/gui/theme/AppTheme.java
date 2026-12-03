package com.attendance.sync.gui.theme;

import com.formdev.flatlaf.FlatLightLaf;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

/**
 * Theme aligned with schoolforschools.ai brand colors.
 * Accent orange #F48120 / #E05300, charcoal text #353535, warm light surfaces.
 */
public final class AppTheme {

    // Brand — schoolforschools.ai
    public static final Color PRIMARY = new Color(0xF4, 0x81, 0x20);       // #F48120
    public static final Color PRIMARY_DARK = new Color(0xE0, 0x53, 0x00);  // #E05300
    public static final Color PRIMARY_SOFT = new Color(0xFF, 0xD7, 0xB5);  // #ffd7b5
    public static final Color CHARCOAL = new Color(0x23, 0x1F, 0x20);      // #231F20
    public static final Color TEXT = new Color(0x35, 0x35, 0x35);          // #353535
    public static final Color MUTED = new Color(0x4A, 0x4A, 0x4A);         // #4A4A4A
    public static final Color SURFACE = new Color(0xFF, 0xF7, 0xEF);       // #fff7ef warm cream
    public static final Color SURFACE_ALT = new Color(0xF5, 0xF5, 0xF5);   // #f5f5f5
    public static final Color CARD = Color.WHITE;
    public static final Color BORDER = new Color(0xE8, 0xE0, 0xD8);
    public static final Color SUCCESS = new Color(0x2F, 0x9E, 0x44);
    public static final Color DANGER = new Color(0xE0, 0x31, 0x31);
    public static final Color WARNING = new Color(0xF4, 0x81, 0x20);

    private AppTheme() {
    }

    public static void install() {
        try {
            System.setProperty("awt.useSystemAAFontSettings", "on");
            System.setProperty("swing.aatext", "true");

            UIManager.put("Button.arc", 10);
            UIManager.put("Component.arc", 10);
            UIManager.put("TextComponent.arc", 8);
            UIManager.put("ProgressBar.arc", 10);
            UIManager.put("TabbedPane.showTabSeparators", true);
            UIManager.put("TabbedPane.tabHeight", 38);
            UIManager.put("TabbedPane.selectedBackground", CARD);
            UIManager.put("TabbedPane.underlineColor", PRIMARY);
            UIManager.put("TabbedPane.inactiveUnderlineColor", BORDER);
            UIManager.put("Component.focusColor", PRIMARY);
            UIManager.put("Component.borderColor", BORDER);
            UIManager.put("Button.default.background", PRIMARY);
            UIManager.put("Button.default.foreground", Color.WHITE);
            UIManager.put("Button.default.hoverBackground", PRIMARY_DARK);
            UIManager.put("Button.default.focusedBackground", PRIMARY_DARK);
            UIManager.put("Button.default.pressedBackground", PRIMARY_DARK);
            UIManager.put("ProgressBar.foreground", PRIMARY);
            UIManager.put("ScrollBar.thumb", new Color(0xD0, 0xC8, 0xC0));

            // Dialog / alert OK (and Yes) buttons — brand orange
            UIManager.put("OptionPane.background", CARD);
            UIManager.put("OptionPane.messageForeground", TEXT);
            UIManager.put("OptionPane.buttonFont", new Font("SansSerif", Font.BOLD, 13));

            FlatLightLaf.setup();
            Font base = new Font("SansSerif", Font.PLAIN, 13);
            UIManager.put("defaultFont", base);

            // Re-assert after LAF install (FlatLaf may override defaults)
            UIManager.put("Button.default.background", PRIMARY);
            UIManager.put("Button.default.foreground", Color.WHITE);
            UIManager.put("Button.default.hoverBackground", PRIMARY_DARK);
            UIManager.put("Button.default.focusedBackground", PRIMARY_DARK);
            UIManager.put("Button.default.pressedBackground", PRIMARY_DARK);
        } catch (Exception e) {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
                // keep default
            }
        }
    }

    /** Show message dialog and paint OK / Yes buttons orange. */
    public static void showMessage(Component parent, Object message, String title, int messageType) {
        showMessage(parent, message, title, messageType, null);
    }

    public static void showMessage(Component parent, Object message, String title, int messageType, Icon icon) {
        JOptionPane pane = new JOptionPane(message, messageType, JOptionPane.DEFAULT_OPTION, icon);
        JDialog dialog = pane.createDialog(parent, title);
        styleOptionPaneButtons(dialog.getContentPane());
        dialog.setVisible(true);
        dialog.dispose();
    }

    public static int showConfirm(Component parent, Object message, String title, int optionType) {
        return showConfirm(parent, message, title, optionType, JOptionPane.QUESTION_MESSAGE);
    }

    public static int showConfirm(Component parent, Object message, String title, int optionType, int messageType) {
        JOptionPane pane = new JOptionPane(message, messageType, optionType);
        JDialog dialog = pane.createDialog(parent, title);
        styleOptionPaneButtons(dialog.getContentPane());
        dialog.setVisible(true);
        dialog.dispose();
        Object value = pane.getValue();
        if (value == null || value == JOptionPane.UNINITIALIZED_VALUE) {
            return JOptionPane.CLOSED_OPTION;
        }
        if (value instanceof Integer i) {
            return i;
        }
        return JOptionPane.CLOSED_OPTION;
    }

    public static String showInput(Component parent, Object message, String title, int messageType) {
        JOptionPane pane = new JOptionPane(message, messageType, JOptionPane.OK_CANCEL_OPTION);
        pane.setWantsInput(true);
        pane.setInitialSelectionValue(null);
        JDialog dialog = pane.createDialog(parent, title);
        styleOptionPaneButtons(dialog.getContentPane());
        dialog.setVisible(true);
        dialog.dispose();
        Object value = pane.getInputValue();
        if (value == null || value == JOptionPane.UNINITIALIZED_VALUE) {
            return null;
        }
        Object selected = pane.getValue();
        if (selected == null || Integer.valueOf(JOptionPane.CLOSED_OPTION).equals(selected)
                || Integer.valueOf(JOptionPane.CANCEL_OPTION).equals(selected)) {
            return null;
        }
        return String.valueOf(value);
    }

    public static void styleOptionPaneButtons(Container root) {
        for (Component c : root.getComponents()) {
            if (c instanceof JButton b) {
                String text = b.getText() == null ? "" : b.getText().trim();
                JRootPane rp = SwingUtilities.getRootPane(b);
                boolean isDefault = rp != null && rp.getDefaultButton() == b;
                if (isDefault || "OK".equalsIgnoreCase(text) || "Yes".equalsIgnoreCase(text)) {
                    b.setBackground(PRIMARY);
                    b.setForeground(Color.WHITE);
                    b.setOpaque(true);
                    b.setBorder(new EmptyBorder(8, 18, 8, 18));
                    b.putClientProperty("JButton.buttonType", "default");
                } else {
                    b.setBackground(CARD);
                    b.setForeground(PRIMARY_DARK);
                    b.setOpaque(true);
                    b.setBorder(BorderFactory.createCompoundBorder(
                            BorderFactory.createLineBorder(PRIMARY),
                            new EmptyBorder(7, 16, 7, 16)));
                }
            } else if (c instanceof Container child) {
                styleOptionPaneButtons(child);
            }
        }
    }

    public static JButton primaryButton(String text) {
        JButton b = new JButton(text);
        b.putClientProperty("JButton.buttonType", "default");
        b.setBackground(PRIMARY);
        b.setForeground(Color.WHITE);
        b.setOpaque(true);
        b.setFocusPainted(false);
        b.setBorder(new EmptyBorder(10, 18, 10, 18));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    public static JButton secondaryButton(String text) {
        JButton b = new JButton(text);
        b.setBackground(CARD);
        b.setForeground(PRIMARY_DARK);
        b.setOpaque(true);
        b.setFocusPainted(false);
        b.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(PRIMARY),
                new EmptyBorder(9, 17, 9, 17)));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    public static JPanel cardPanel() {
        JPanel p = new JPanel();
        p.setBackground(CARD);
        p.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER),
                new EmptyBorder(20, 20, 20, 20)));
        return p;
    }

    public static JLabel titleLabel(String text) {
        JLabel l = new JLabel(text);
        l.setFont(l.getFont().deriveFont(Font.BOLD, 22f));
        l.setForeground(CHARCOAL);
        return l;
    }

    public static JLabel subtitleLabel(String text) {
        JLabel l = new JLabel(text);
        l.setFont(l.getFont().deriveFont(Font.PLAIN, 13f));
        l.setForeground(MUTED);
        return l;
    }
}
