/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import javax.swing.*;
import java.awt.*;
import java.io.File;

/**
 * A field showing a stylesheet's path, with Choose and Clear buttons. Used in Settings and in the
 * HTML and PDF export dialogs. An empty path means the built-in style only.
 */
final class StylesheetChooser extends JPanel {

    private final JTextField field = new JTextField(28);

    StylesheetChooser(String initialPath) {
        super(new BorderLayout(6, 0));
        field.setText(initialPath == null ? "" : initialPath);
        field.setToolTipText(Messages.get("stylesheet.tooltip"));
        JButton choose = new JButton(Messages.get("stylesheet.choose"));
        JButton clear = new JButton(Messages.get("stylesheet.clear"));
        choose.addActionListener(e -> choose());
        clear.addActionListener(e -> field.setText(""));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        buttons.setOpaque(false);
        buttons.add(choose);
        buttons.add(clear);
        add(field, BorderLayout.CENTER);
        add(buttons, BorderLayout.EAST);
    }

    /** The path as typed or chosen; empty if none. */
    String getPath() {
        return field.getText().trim();
    }

    /**
     * Checks the path. Shows a message and returns false if a stylesheet is named but can't be
     * read; an empty path is fine.
     */
    boolean validatePath() {
        String path = getPath();
        if (path.isEmpty() || UserStylesheet.isUsable(path)) return true;
        JOptionPane.showMessageDialog(this, Messages.get("stylesheet.missing", path),
                Messages.get("stylesheet.title"), JOptionPane.WARNING_MESSAGE);
        return false;
    }

    private void choose() {
        Window owner = SwingUtilities.getWindowAncestor(this);
        FileDialog dialog = owner instanceof Dialog d
                ? new FileDialog(d, Messages.get("stylesheet.title"), FileDialog.LOAD)
                : new FileDialog(owner instanceof Frame f ? f : null, Messages.get("stylesheet.title"), FileDialog.LOAD);
        dialog.setFilenameFilter((dir, name) -> name.toLowerCase().endsWith(".css"));
        File current = new File(getPath());
        if (current.getParentFile() != null && current.getParentFile().isDirectory()) {
            dialog.setDirectory(current.getParentFile().getPath());
        }
        dialog.setVisible(true);
        if (dialog.getFile() != null) {
            field.setText(new File(dialog.getDirectory(), dialog.getFile()).getAbsolutePath());
        }
        dialog.dispose();
    }
}
