/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.function.Consumer;

/** The two dialogs of autosave: recovering unsaved work after a crash, and the version history of a file. */
final class AutosaveDialogs {

    private AutosaveDialogs() {}

    private static final DateFormat WHEN = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);

    // ---- crash recovery ----

    /** How a document in the recovery list is shown. */
    static String describe(AutosaveStore.RecoveryEntry e) {
        AutosaveStore.RecoveryMeta m = e.meta();
        String name = m.path != null ? new File(m.path).getName()
                : (m.name != null && !m.name.isBlank() ? m.name : Messages.get("msg.untitled"));
        StringBuilder sb = new StringBuilder(name).append(" \u2014 ").append(WHEN.format(new Date(m.savedAt)));
        if (m.path != null) {
            File f = new File(m.path);
            if (f.isFile() && f.lastModified() > m.savedAt) {
                sb.append(" \u2014 ").append(Messages.get("recovery.changedOnDisk"));
            }
        }
        return sb.toString();
    }

    /**
     * Looks for work left from a session that didn't end normally and offers to bring it back.
     * Documents you restore open in their own windows with their unsaved changes, ready to Save.
     */
    static void offerRecovery(AutosaveStore store) {
        List<AutosaveStore.RecoveryEntry> entries = new ArrayList<>();
        for (AutosaveStore.RecoveryEntry e : store.listRecovery()) {
            try {
                if (store.readRecovery(e).isBlank()) {
                    store.deleteRecovery(e.id());
                    continue;
                }
                entries.add(e);
            } catch (IOException ex) {
                store.deleteRecovery(e.id());
            }
        }
        if (entries.isEmpty()) return;

        DefaultListModel<String> model = new DefaultListModel<>();
        for (AutosaveStore.RecoveryEntry e : entries) model.addElement(describe(e));
        JList<String> list = new JList<>(model);
        list.setSelectionInterval(0, entries.size() - 1);
        list.setVisibleRowCount(Math.min(8, entries.size()));
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        JLabel message = new JLabel("<html><body style='width:380px'>" + Messages.get("recovery.message") + "</body></html>");
        panel.add(message, BorderLayout.NORTH);
        panel.add(new JScrollPane(list), BorderLayout.CENTER);

        String restore = Messages.get("recovery.restore");
        String discard = Messages.get("recovery.discard");
        String later = Messages.get("recovery.later");
        int choice = JOptionPane.showOptionDialog(null, panel, Messages.get("recovery.title"),
                JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null,
                new String[] {restore, discard, later}, restore);
        if (choice == 1) {
            for (AutosaveStore.RecoveryEntry e : entries) store.deleteRecovery(e.id());
        } else if (choice == 0) {
            for (int i : list.getSelectedIndices()) {
                AutosaveStore.RecoveryEntry e = entries.get(i);
                try {
                    EditorWindow.openRecovered(e.meta(), store.readRecovery(e));
                    store.deleteRecovery(e.id());
                } catch (IOException ex) {
                    JOptionPane.showMessageDialog(null, Messages.get("msg.error", ex.getMessage()),
                            Messages.get("recovery.title"), JOptionPane.ERROR_MESSAGE);
                }
            }
        }
        // "Later" (or closing the dialog) keeps everything for the next launch
    }

    // ---- version history ----

    /** How a snapshot is shown in the history list. */
    static String describe(AutosaveStore.Snapshot s, boolean sameAsEditor) {
        String size = s.size() < 1024 ? s.size() + " B" : String.format("%.1f KB", s.size() / 1024.0);
        String text = WHEN.format(new Date(s.time())) + " \u2014 " + size;
        return sameAsEditor ? text + " \u2014 " + Messages.get("history.same") : text;
    }

    /**
     * Shows the saved versions of {@code file} and lets the user put one in the editor.
     *
     * @param currentText the editor's text, to mark the version that matches it
     * @param restore     called with the chosen version's text
     */
    static void showHistory(Frame owner, AutosaveStore store, File file, String currentText, Consumer<String> restore) {
        List<AutosaveStore.Snapshot> snapshots = store.listSnapshots(file);
        if (snapshots.isEmpty()) {
            JOptionPane.showMessageDialog(owner, Messages.get("history.none"), Messages.get("history.title"),
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        DefaultListModel<String> model = new DefaultListModel<>();
        for (AutosaveStore.Snapshot s : snapshots) {
            boolean same = false;
            try {
                same = store.readSnapshot(s).equals(currentText);
            } catch (IOException ex) {
                // not comparable
            }
            model.addElement(describe(s, same));
        }
        JList<String> list = new JList<>(model);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        JTextArea preview = new JTextArea(22, 60);
        preview.setEditable(false);
        preview.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        list.addListSelectionListener(e -> {
            int i = list.getSelectedIndex();
            if (e.getValueIsAdjusting() || i < 0) return;
            try {
                preview.setText(store.readSnapshot(snapshots.get(i)));
                preview.setCaretPosition(0);
            } catch (IOException ex) {
                preview.setText(ex.getMessage());
            }
        });

        JDialog dialog = new JDialog(owner, Messages.get("history.title") + " \u2014 " + file.getName(), true);
        JScrollPane left = new JScrollPane(list);
        left.setPreferredSize(new Dimension(300, 400));
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, new JScrollPane(preview));
        JButton restoreButton = new JButton(Messages.get("history.restore"));
        JButton closeButton = new JButton(Messages.get("history.close"));
        restoreButton.setEnabled(false);
        list.addListSelectionListener(e -> restoreButton.setEnabled(list.getSelectedIndex() >= 0));
        restoreButton.addActionListener(e -> {
            int i = list.getSelectedIndex();
            if (i < 0) return;
            try {
                restore.accept(store.readSnapshot(snapshots.get(i)));
                dialog.dispose();
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(dialog, Messages.get("msg.error", ex.getMessage()),
                        Messages.get("history.title"), JOptionPane.ERROR_MESSAGE);
            }
        });
        closeButton.addActionListener(e -> dialog.dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(restoreButton);
        buttons.add(closeButton);
        dialog.add(split, BorderLayout.CENTER);
        dialog.add(buttons, BorderLayout.SOUTH);
        dialog.getRootPane().setDefaultButton(restoreButton);
        list.setSelectedIndex(0);
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
    }
}
