package com.attendance.sync.gui;

import com.attendance.sync.gui.theme.AppTheme;
import com.attendance.sync.gui.theme.Branding;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * Window / tray icons using School For Schools branding colors and logo.
 */
public class AppIcon {

    private static ImageIcon cachedIcon;

    public static ImageIcon createApplicationIcon() {
        if (cachedIcon != null) {
            return cachedIcon;
        }
        cachedIcon = new ImageIcon(renderSquareIcon(64));
        return cachedIcon;
    }

    public static Image createTrayIcon() {
        return renderSquareIcon(16);
    }

    public static List<Image> createIconList() {
        List<Image> icons = new ArrayList<>();
        int[] sizes = {16, 20, 24, 32, 48, 64, 128, 256};
        for (int size : sizes) {
            icons.add(renderSquareIcon(size));
        }
        return icons;
    }

    private static Image renderSquareIcon(int size) {
        BufferedImage icon = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2d = icon.createGraphics();
        g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);

        GradientPaint gradient = new GradientPaint(0, 0, AppTheme.PRIMARY, size, size, AppTheme.PRIMARY_DARK);
        g2d.setPaint(gradient);
        int arc = Math.max(4, size / 6);
        g2d.fillRoundRect(0, 0, size, size, arc, arc);

        BufferedImage logo = Branding.logo();
        if (logo != null) {
            int pad = Math.max(2, size / 10);
            int maxW = size - pad * 2;
            int maxH = size - pad * 2;
            double scale = Math.min(maxW / (double) logo.getWidth(), maxH / (double) logo.getHeight());
            int w = Math.max(1, (int) Math.round(logo.getWidth() * scale));
            int h = Math.max(1, (int) Math.round(logo.getHeight() * scale));
            int x = (size - w) / 2;
            int y = (size - h) / 2;
            // Soft white plate behind logo for contrast on orange
            g2d.setColor(new Color(255, 255, 255, 230));
            g2d.fillRoundRect(x - 2, y - 2, w + 4, h + 4, arc / 2, arc / 2);
            g2d.drawImage(logo, x, y, w, h, null);
        } else {
            g2d.setColor(Color.WHITE);
            g2d.setFont(new Font("SansSerif", Font.BOLD, Math.max(10, size / 3)));
            FontMetrics fm = g2d.getFontMetrics();
            String text = "A";
            g2d.drawString(text, (size - fm.stringWidth(text)) / 2, (size + fm.getAscent()) / 2 - 2);
        }

        g2d.dispose();
        return icon;
    }
}
