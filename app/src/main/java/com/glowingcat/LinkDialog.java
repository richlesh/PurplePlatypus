/*
 * (c) 2026 Glowing Cat Software
 */

/**
 * LinkDialog.java
 *
 * A modal dialog for inserting a Markdown link. Provides text fields for
 * the link text and URI, with the link text pre-filled from the editor selection.
 */
package com.glowingcat;

import javax.swing.*;
import java.awt.*;

/**
 * A modal dialog that collects link text and URI for inserting a Markdown link.
 */
public class LinkDialog extends JDialog {

    private final JTextField textField;
    private final JTextField uriField;
    private boolean confirmed = false;

    /**
     * Creates the Link dialog.
     *
     * @param owner        the parent frame
     * @param selectedText the currently selected text (used as default link text), may be null
     */
    public LinkDialog(JFrame owner, String selectedText) {
        this(owner, selectedText, "");
    }

    /**
     * Creates the Link dialog with pre-filled text and URI.
     *
     * @param owner        the parent frame
     * @param linkText     the link text to pre-fill, may be null
     * @param linkUri      the URI to pre-fill, may be null or empty
     */
    public LinkDialog(JFrame owner, String linkText, String linkUri) {
        super(owner, Messages.get("dialog.link.title"), true);

        JPanel contentPanel = new JPanel(new GridBagLayout());
        contentPanel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 6, 4, 6);
        gbc.anchor = GridBagConstraints.WEST;

        gbc.gridx = 0;
        gbc.gridy = 0;
        contentPanel.add(new JLabel(Messages.get("dialog.link.text")), gbc);

        gbc.gridx = 1;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0;
        textField = new JTextField(30);
        if (linkText != null && !linkText.isEmpty()) {
            textField.setText(linkText);
        }
        contentPanel.add(textField, gbc);

        gbc.gridy = 1;
        gbc.insets = new Insets(0, 6, 4, 6);
        JLabel autolinkNote = new JLabel(Messages.get("dialog.link.autolinkNote"));
        Font noteFont = autolinkNote.getFont();
        autolinkNote.setFont(noteFont.deriveFont(Font.ITALIC, noteFont.getSize2D() - 1f));
        contentPanel.add(autolinkNote, gbc);
        gbc.insets = new Insets(4, 6, 4, 6);

        gbc.gridx = 0;
        gbc.gridy = 2;
        gbc.fill = GridBagConstraints.NONE;
        gbc.weightx = 0;
        contentPanel.add(new JLabel(Messages.get("dialog.link.url")), gbc);

        gbc.gridx = 1;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0;
        uriField = new JTextField(30);
        uriField.setText(linkUri != null && !linkUri.isEmpty() ? linkUri : "https://");
        contentPanel.add(uriField, gbc);

        add(contentPanel, BorderLayout.CENTER);

        // Buttons
        JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton saveButton = new JButton(Messages.get("dialog.link.insert"));
        JButton cancelButton = new JButton(Messages.get("dialog.link.cancel"));

        saveButton.addActionListener(e -> {
            confirmed = true;
            dispose();
        });
        cancelButton.addActionListener(e -> dispose());

        buttonPanel.add(saveButton);
        buttonPanel.add(cancelButton);
        add(buttonPanel, BorderLayout.SOUTH);

        getRootPane().setDefaultButton(saveButton);
        pack();
        setLocationRelativeTo(owner);
        setResizable(false);
    }

    /** Returns whether the user clicked Save. */
    public boolean isConfirmed() {
        return confirmed;
    }

    /** Returns the link text entered by the user. */
    public String getLinkText() {
        return textField.getText();
    }

    /** Returns the URI entered by the user. */
    public String getLinkUri() {
        return uriField.getText();
    }
}
