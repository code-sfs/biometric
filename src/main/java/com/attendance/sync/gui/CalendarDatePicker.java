package com.attendance.sync.gui;

import com.attendance.sync.gui.theme.AppTheme;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.function.Consumer;

/**
 * Simple month calendar for picking a single date.
 */
public class CalendarDatePicker extends JPanel {

    private final Calendar viewMonth = Calendar.getInstance();
    private Calendar selected = Calendar.getInstance();
    private final JLabel monthLabel = new JLabel("", SwingConstants.CENTER);
    private final JPanel daysGrid = new JPanel(new GridLayout(0, 7, 2, 2));
    private Consumer<Date> onChange;

    public CalendarDatePicker(Date initial) {
        setLayout(new BorderLayout(6, 6));
        setOpaque(false);
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(AppTheme.BORDER),
                new EmptyBorder(8, 8, 8, 8)));
        setBackground(AppTheme.CARD);

        if (initial != null) {
            selected.setTime(initial);
            viewMonth.setTime(initial);
        }
        clearTime(selected);
        clearTime(viewMonth);
        viewMonth.set(Calendar.DAY_OF_MONTH, 1);

        JButton prev = AppTheme.secondaryButton("‹");
        prev.setBorder(new EmptyBorder(4, 10, 4, 10));
        prev.addActionListener(e -> {
            viewMonth.add(Calendar.MONTH, -1);
            rebuild();
        });
        JButton next = AppTheme.secondaryButton("›");
        next.setBorder(new EmptyBorder(4, 10, 4, 10));
        next.addActionListener(e -> {
            viewMonth.add(Calendar.MONTH, 1);
            rebuild();
        });

        monthLabel.setFont(monthLabel.getFont().deriveFont(Font.BOLD, 13f));
        monthLabel.setForeground(AppTheme.CHARCOAL);

        JPanel nav = new JPanel(new BorderLayout());
        nav.setOpaque(false);
        nav.add(prev, BorderLayout.WEST);
        nav.add(monthLabel, BorderLayout.CENTER);
        nav.add(next, BorderLayout.EAST);

        JPanel weekHeader = new JPanel(new GridLayout(1, 7, 2, 2));
        weekHeader.setOpaque(false);
        for (String d : new String[]{"Su", "Mo", "Tu", "We", "Th", "Fr", "Sa"}) {
            JLabel l = new JLabel(d, SwingConstants.CENTER);
            l.setForeground(AppTheme.MUTED);
            l.setFont(l.getFont().deriveFont(Font.PLAIN, 11f));
            weekHeader.add(l);
        }

        daysGrid.setOpaque(false);
        JPanel center = new JPanel(new BorderLayout(0, 4));
        center.setOpaque(false);
        center.add(weekHeader, BorderLayout.NORTH);
        center.add(daysGrid, BorderLayout.CENTER);

        add(nav, BorderLayout.NORTH);
        add(center, BorderLayout.CENTER);
        rebuild();
    }

    public void setOnChange(Consumer<Date> onChange) {
        this.onChange = onChange;
    }

    public Date getDate() {
        return selected.getTime();
    }

    public void setDate(Date date) {
        if (date == null) {
            return;
        }
        selected.setTime(date);
        clearTime(selected);
        viewMonth.setTime(date);
        viewMonth.set(Calendar.DAY_OF_MONTH, 1);
        rebuild();
    }

    private void rebuild() {
        monthLabel.setText(new SimpleDateFormat("MMMM yyyy").format(viewMonth.getTime()));
        daysGrid.removeAll();

        Calendar cursor = (Calendar) viewMonth.clone();
        int firstDow = cursor.get(Calendar.DAY_OF_WEEK); // 1=Sunday
        for (int i = 1; i < firstDow; i++) {
            daysGrid.add(new JLabel(""));
        }

        int daysInMonth = cursor.getActualMaximum(Calendar.DAY_OF_MONTH);
        Calendar today = Calendar.getInstance();
        clearTime(today);

        for (int day = 1; day <= daysInMonth; day++) {
            Calendar cell = (Calendar) viewMonth.clone();
            cell.set(Calendar.DAY_OF_MONTH, day);
            clearTime(cell);

            JLabel dayLabel = new JLabel(String.valueOf(day), SwingConstants.CENTER);
            dayLabel.setOpaque(true);
            dayLabel.setPreferredSize(new Dimension(32, 28));
            dayLabel.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

            boolean isSelected = sameDay(cell, selected);
            boolean isToday = sameDay(cell, today);
            if (isSelected) {
                dayLabel.setBackground(AppTheme.PRIMARY);
                dayLabel.setForeground(Color.WHITE);
            } else if (isToday) {
                dayLabel.setBackground(AppTheme.PRIMARY_SOFT);
                dayLabel.setForeground(AppTheme.PRIMARY_DARK);
            } else {
                dayLabel.setBackground(AppTheme.CARD);
                dayLabel.setForeground(AppTheme.TEXT);
            }

            final Calendar pick = cell;
            dayLabel.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    selected.setTime(pick.getTime());
                    rebuild();
                    if (onChange != null) {
                        onChange.accept(selected.getTime());
                    }
                }
            });
            daysGrid.add(dayLabel);
        }

        revalidate();
        repaint();
    }

    private static void clearTime(Calendar c) {
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
    }

    private static boolean sameDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }
}
