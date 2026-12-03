package com.attendance.sync.gui;

import com.attendance.sync.db.DatabaseSchemaAdmin;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Column mapping control: existing column dropdown + optional new column name.
 */
public final class ColumnPicker extends JPanel {
    private final JComboBox<String> combo = new JComboBox<>();
    private final JTextField newName = new JTextField(14);
    private String preferredNewName = "Column";
    private boolean suppressChange;

    public ColumnPicker() {
        setOpaque(false);
        setLayout(new BorderLayout(8, 0));
        add(combo, BorderLayout.CENTER);
        add(newName, BorderLayout.EAST);
        combo.addActionListener(e -> syncNewFieldState());
        setColumns(List.of(), preferredNewName);
    }

    public void addChangeListener(Runnable onChange) {
        combo.addActionListener(e -> {
            if (!suppressChange) {
                onChange.run();
            }
        });
        newName.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                if (!suppressChange) {
                    onChange.run();
                }
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                if (!suppressChange) {
                    onChange.run();
                }
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                if (!suppressChange) {
                    onChange.run();
                }
            }
        });
    }

    public void setPreferredNewName(String name) {
        if (name != null && !name.isBlank()) {
            preferredNewName = name.trim();
            if (isCreateNew() || combo.getItemCount() <= 1) {
                newName.setText(preferredNewName);
            }
        }
    }

    public void setColumns(List<String> columns, String preferred) {
        suppressChange = true;
        try {
            String prefer = preferred != null && !preferred.isBlank() ? preferred : preferredNewName;
            List<String> items = new ArrayList<>();
            if (columns != null) {
                items.addAll(columns);
            }
            combo.removeAllItems();
            for (String c : items) {
                combo.addItem(c);
            }
            combo.addItem(DatabaseSchemaAdmin.CREATE_COLUMN);

            boolean matched = false;
            if (prefer != null) {
                for (int i = 0; i < combo.getItemCount(); i++) {
                    String item = combo.getItemAt(i);
                    if (item != null && item.equalsIgnoreCase(prefer)
                            && !DatabaseSchemaAdmin.CREATE_COLUMN.equals(item)) {
                        combo.setSelectedIndex(i);
                        matched = true;
                        break;
                    }
                }
            }
            if (!matched) {
                if (items.isEmpty()) {
                    selectCreateNew(prefer);
                } else {
                    combo.setSelectedIndex(0);
                }
            }
            syncNewFieldState();
        } finally {
            suppressChange = false;
        }
    }

    public void selectCreateNew(String name) {
        suppressChange = true;
        try {
            combo.setSelectedItem(DatabaseSchemaAdmin.CREATE_COLUMN);
            if (name != null && !name.isBlank()) {
                preferredNewName = name.trim();
                newName.setText(preferredNewName);
            }
            syncNewFieldState();
        } finally {
            suppressChange = false;
        }
    }

    public boolean isCreateNew() {
        Object sel = combo.getSelectedItem();
        return sel != null && DatabaseSchemaAdmin.CREATE_COLUMN.equals(String.valueOf(sel));
    }

    public String resolveName(String fallback) {
        if (isCreateNew()) {
            String typed = newName.getText().trim();
            return typed.isEmpty() ? fallback : typed;
        }
        Object sel = combo.getSelectedItem();
        if (sel == null || DatabaseSchemaAdmin.CREATE_COLUMN.equals(String.valueOf(sel))) {
            return fallback;
        }
        return String.valueOf(sel).trim();
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        combo.setEnabled(enabled);
        syncNewFieldState();
        if (!enabled) {
            newName.setEnabled(false);
        }
    }

    private void syncNewFieldState() {
        boolean create = isCreateNew();
        boolean parentEnabled = isEnabled();
        newName.setEnabled(parentEnabled && create);
        newName.setEditable(parentEnabled && create);
        if (create && newName.getText().isBlank()) {
            newName.setText(preferredNewName);
        }
    }
}
