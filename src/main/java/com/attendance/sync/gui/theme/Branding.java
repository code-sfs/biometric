package com.attendance.sync.gui.theme;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.InputStream;

/**
 * School For Schools brand assets and compact header helpers (schoolforschools.ai).
 */
public final class Branding {

    public static final String PRODUCT_NAME = "AttendanceSync";
    public static final String TAGLINE = "by School For Schools";

    private static BufferedImage logoImage;

    private Branding() {
    }

    public static BufferedImage logo() {
        if (logoImage != null) {
            return logoImage;
        }
        try (InputStream in = Branding.class.getResourceAsStream("/branding/logo.png")) {
            if (in != null) {
                logoImage = ImageIO.read(in);
            }
        } catch (Exception ignored) {
            // fall through
        }
        if (logoImage == null) {
            logoImage = placeholderLogo();
        }
        return logoImage;
    }

    public static ImageIcon logoIcon(int height) {
        BufferedImage src = logo();
        if (src.getHeight() <= 0) {
            return new ImageIcon(src);
        }
        int w = Math.max(1, (int) Math.round(src.getWidth() * (height / (double) src.getHeight())));
        Image scaled = src.getScaledInstance(w, height, Image.SCALE_SMOOTH);
        return new ImageIcon(scaled);
    }

    /**
     * Compact single-row header (~44px): logo + product + tagline, optional trailing.
     * Light surface with orange bottom accent — not a tall orange block.
     */
    public static JPanel slimHeader(JComponent trailing) {
        JPanel bar = new JPanel(new BorderLayout(12, 0));
        bar.setBackground(AppTheme.CARD);
        bar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 2, 0, AppTheme.PRIMARY),
                new EmptyBorder(6, 16, 6, 16)));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        left.setOpaque(false);

        JLabel logoLabel = new JLabel(logoIcon(26));
        logoLabel.setBorder(new EmptyBorder(0, 0, 0, 10));

        JLabel title = new JLabel(PRODUCT_NAME);
        title.setForeground(AppTheme.CHARCOAL);
        title.setFont(title.getFont().deriveFont(Font.BOLD, 15f));
        title.setBorder(new EmptyBorder(0, 0, 0, 8));

        JLabel by = new JLabel(TAGLINE);
        by.setForeground(AppTheme.MUTED);
        by.setFont(by.getFont().deriveFont(Font.PLAIN, 11f));

        left.add(logoLabel);
        left.add(title);
        left.add(by);

        bar.add(left, BorderLayout.WEST);
        if (trailing != null) {
            JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            right.setOpaque(false);
            right.add(trailing);
            bar.add(right, BorderLayout.EAST);
        }
        return bar;
    }

    /** Small status / step pill for headers. */
    public static JLabel pill(String text) {
        JLabel pill = new JLabel(text);
        pill.setOpaque(true);
        pill.setBackground(AppTheme.SURFACE);
        pill.setForeground(AppTheme.PRIMARY_DARK);
        pill.setFont(pill.getFont().deriveFont(Font.BOLD, 11f));
        pill.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(AppTheme.PRIMARY_SOFT),
                new EmptyBorder(4, 10, 4, 10)));
        return pill;
    }

    private static BufferedImage placeholderLogo() {
        BufferedImage img = new BufferedImage(120, 40, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(AppTheme.CHARCOAL);
        g.fillRoundRect(0, 0, 120, 40, 8, 8);
        g.setColor(AppTheme.PRIMARY);
        g.setFont(new Font("SansSerif", Font.BOLD, 12));
        g.drawString("SFS", 40, 25);
        g.dispose();
        return img;
    }
}
