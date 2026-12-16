/*
 * (c) 2026 Glowing Cat Software
 */

/**
 * ImageDialog.java
 *
 * A modal dialog for inserting a Markdown image link. Shows a native file chooser
 * for selecting image files (GIF, JPG, JPEG, PNG) and computes the relative path
 * from the current document's directory.
 */
package com.glowingcat;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.FilenameFilter;
import java.nio.file.Path;

/**
 * A modal dialog that lets the user select an image file and enter alt text
 * for inserting a Markdown image link.
 */
public class ImageDialog extends JDialog {

    private static final String PLACEHOLDER = "e.g. 50% or 300";

    private final JTextField altTextField;
    private final JTextField pathField;
    private final JTextField widthField;
    private final JTextField heightField;
    private final JLabel sourceSizeLabel;
    private final JCheckBox centerCheckBox;
    private final JFrame ownerFrame;
    private final File documentFile;
    private boolean confirmed = false;
    private String imagePath = "";

    /**
     * Creates the Image dialog.
     *
     * @param owner        the parent frame
     * @param selectedText the currently selected text (used as default alt text), may be null
     * @param documentFile the current document file (used to compute relative paths), may be null
     */
    public ImageDialog(JFrame owner, String selectedText, File documentFile) {
        this(owner, selectedText, "", "", "", false, documentFile);
    }

    /**
     * Creates the Image dialog with a pre-filled image path.
     *
     * @param owner        the parent frame
     * @param altText      the alt text to pre-fill, may be null
     * @param existingPath the existing image path to pre-fill, may be null or empty
     * @param documentFile the current document file (used to compute relative paths), may be null
     */
    public ImageDialog(JFrame owner, String altText, String existingPath, File documentFile) {
        this(owner, altText, existingPath, "", "", false, documentFile);
    }

    /**
     * Creates the Image dialog with pre-filled image path and width.
     *
     * @param owner         the parent frame
     * @param altText       the alt text to pre-fill, may be null
     * @param existingPath  the existing image path to pre-fill, may be null or empty
     * @param existingWidth the existing width value to pre-fill, may be null or empty
     * @param documentFile  the current document file (used to compute relative paths), may be null
     */
    public ImageDialog(JFrame owner, String altText, String existingPath, String existingWidth, File documentFile) {
        this(owner, altText, existingPath, existingWidth, "", false, documentFile);
    }

    /**
     * Creates the Image dialog with pre-filled image path, width, and center state.
     *
     * @param owner          the parent frame
     * @param altText        the alt text to pre-fill, may be null
     * @param existingPath   the existing image path to pre-fill, may be null or empty
     * @param existingWidth  the existing width value to pre-fill, may be null or empty
     * @param existingCenter whether the image is centered
     * @param documentFile   the current document file (used to compute relative paths), may be null
     */
    public ImageDialog(JFrame owner, String altText, String existingPath, String existingWidth, boolean existingCenter, File documentFile) {
        this(owner, altText, existingPath, existingWidth, "", existingCenter, documentFile);
    }

    /**
     * Creates the Image dialog with pre-filled image path, width, height, and center state.
     *
     * @param owner          the parent frame
     * @param altText        the alt text to pre-fill, may be null
     * @param existingPath   the existing image path to pre-fill, may be null or empty
     * @param existingWidth  the existing width value to pre-fill, may be null or empty
     * @param existingHeight the existing height value to pre-fill, may be null or empty
     * @param existingCenter whether the image is centered
     * @param documentFile   the current document file (used to compute relative paths), may be null
     */
    public ImageDialog(JFrame owner, String altText, String existingPath, String existingWidth, String existingHeight, boolean existingCenter, File documentFile) {
        super(owner, Messages.get("dialog.image.title"), true);
        this.ownerFrame = owner;
        this.documentFile = documentFile;

        JPanel contentPanel = new JPanel(new GridBagLayout());
        contentPanel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 6, 4, 6);
        gbc.anchor = GridBagConstraints.WEST;

        // Alt text field
        gbc.gridx = 0;
        gbc.gridy = 0;
        contentPanel.add(new JLabel(Messages.get("dialog.image.altText")), gbc);

        gbc.gridx = 1;
        gbc.gridwidth = 2;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0;
        altTextField = new JTextField(30);
        if (altText != null && !altText.isEmpty()) {
            altTextField.setText(altText);
        }
        contentPanel.add(altTextField, gbc);

        // Image path field + browse button
        gbc.gridx = 0;
        gbc.gridy = 1;
        gbc.gridwidth = 1;
        gbc.fill = GridBagConstraints.NONE;
        gbc.weightx = 0;
        contentPanel.add(new JLabel(Messages.get("dialog.image.file")), gbc);

        gbc.gridx = 1;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0;
        pathField = new JTextField(25);
        pathField.setEditable(false);
        if (existingPath != null && !existingPath.isEmpty()) {
            imagePath = existingPath;
            pathField.setText(existingPath);
        }
        contentPanel.add(pathField, gbc);

        gbc.gridx = 2;
        gbc.fill = GridBagConstraints.NONE;
        gbc.weightx = 0;
        JButton browseButton = new JButton(Messages.get("dialog.image.browse"));
        browseButton.addActionListener(e -> browseForImage());
        contentPanel.add(browseButton, gbc);

        // Size of the source image file
        gbc.gridx = 1;
        gbc.gridy = 2;
        gbc.gridwidth = 2;
        gbc.fill = GridBagConstraints.NONE;
        gbc.weightx = 0;
        sourceSizeLabel = new JLabel();
        contentPanel.add(sourceSizeLabel, gbc);

        // Width and height on one line
        gbc.gridx = 0;
        gbc.gridy = 3;
        gbc.gridwidth = 1;
        gbc.fill = GridBagConstraints.NONE;
        gbc.weightx = 0;
        contentPanel.add(new JLabel(Messages.get("dialog.image.width")), gbc);

        widthField = new JTextField(8);
        installDimensionField(widthField, existingWidth);
        heightField = new JTextField(8);
        installDimensionField(heightField, existingHeight);

        JPanel sizePanel = new JPanel(new GridBagLayout());
        GridBagConstraints sg = new GridBagConstraints();
        sg.gridy = 0;
        sg.fill = GridBagConstraints.HORIZONTAL;
        sg.weightx = 1.0;
        sg.gridx = 0;
        sizePanel.add(widthField, sg);
        sg.gridx = 1;
        sg.weightx = 0;
        sg.insets = new Insets(0, 12, 0, 6);
        sizePanel.add(new JLabel(Messages.get("dialog.image.height")), sg);
        sg.gridx = 2;
        sg.weightx = 1.0;
        sg.insets = new Insets(0, 0, 0, 0);
        sizePanel.add(heightField, sg);

        gbc.gridx = 1;
        gbc.gridwidth = 2;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0;
        contentPanel.add(sizePanel, gbc);

        // Center checkbox
        gbc.gridx = 0;
        gbc.gridy = 4;
        gbc.gridwidth = 3;
        gbc.fill = GridBagConstraints.NONE;
        gbc.weightx = 0;
        centerCheckBox = new JCheckBox(Messages.get("menu.markdown.center"), existingCenter);
        contentPanel.add(centerCheckBox, gbc);

        updateSourceSize();
        add(contentPanel, BorderLayout.CENTER);

        // Buttons
        JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton saveButton = new JButton(Messages.get("dialog.image.insert"));
        JButton cancelButton = new JButton(Messages.get("dialog.image.cancel"));

        saveButton.addActionListener(e -> {
            if (imagePath.isEmpty()) {
                JOptionPane.showMessageDialog(this, Messages.get("dialog.image.noImageMsg"),
                        Messages.get("dialog.image.noImage"), JOptionPane.WARNING_MESSAGE);
                return;
            }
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

    /**
     * Opens a native file dialog for selecting image files.
     */
    private void browseForImage() {
        FileDialog fileDialog = new FileDialog(ownerFrame, Messages.get("dialog.image.selectImage"), FileDialog.LOAD);
        fileDialog.setFilenameFilter((dir, name) -> {
            String lower = name.toLowerCase();
            return lower.endsWith(".gif") || lower.endsWith(".jpg")
                    || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".svg")
                    || lower.endsWith(".bmp") || lower.endsWith(".webp");
        });
        fileDialog.setVisible(true);
        if (fileDialog.getFile() != null) {
            File selectedFile = new File(fileDialog.getDirectory(), fileDialog.getFile());
            computeRelativePath(selectedFile);
        }
    }

    /**
     * Computes the relative path from the document location to the selected image.
     * Falls back to the absolute path if no document has been saved yet.
     */
    private void computeRelativePath(File imageFile) {
        if (documentFile != null && documentFile.getParentFile() != null) {
            Path docDir = documentFile.getParentFile().toPath();
            Path imgPath = imageFile.toPath();
            try {
                imagePath = docDir.relativize(imgPath).toString();
            } catch (IllegalArgumentException e) {
                // Different roots (e.g., different drives on Windows)
                imagePath = imageFile.getAbsolutePath();
            }
        } else {
            imagePath = imageFile.getAbsolutePath();
        }
        pathField.setText(imagePath);
        updateSourceSize();
    }

    /**
     * Shows the selected image's own size as "Source: 400 x 200". Shows a dash when no image is
     * chosen, the image is on the web, or its size can't be read.
     */
    private void updateSourceSize() {
        double[] size = ImageCaptions.fileSize(resolveImageFile());
        if (size == null) {
            sourceSizeLabel.setText(Messages.get("dialog.image.sourceUnknown"));
        } else {
            sourceSizeLabel.setText(Messages.get("dialog.image.source", formatPixels(size[0]), formatPixels(size[1])));
        }
    }

    /** The chosen image as a local file (relative paths resolve against the document), or null. */
    private File resolveImageFile() {
        if (imagePath.isEmpty()) return null;
        String lower = imagePath.toLowerCase();
        if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("data:")) return null;
        File f = new File(imagePath);
        if (!f.isAbsolute()) {
            if (documentFile == null || documentFile.getParentFile() == null) return null;
            File dir = documentFile.getParentFile();
            f = new File(dir, imagePath);
            if (!f.isFile() && dir.getName().toLowerCase().endsWith(".textbundle")) {
                File inAssets = new File(new File(dir, "assets"), imagePath);
                if (inAssets.isFile()) f = inAssets;
            }
        }
        return f;
    }

    /** A pixel size without a trailing ".0". */
    static String formatPixels(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(Math.round(v * 10) / 10.0);
    }

    /** Returns whether the user clicked Save. */
    public boolean isConfirmed() {
        return confirmed;
    }

    /** Returns the alt text entered by the user. */
    public String getAltText() {
        return altTextField.getText();
    }

    /** Returns the image path (relative or absolute). */
    public String getImagePath() {
        return imagePath;
    }

    /** Returns the width value entered by the user, or empty string if blank or placeholder. */
    public String getImageWidth() {
        return dimensionValue(widthField);
    }

    /** Returns the height value entered by the user, or empty string if blank or placeholder. */
    public String getImageHeight() {
        return dimensionValue(heightField);
    }

    /**
     * Configures a dimension text field (width or height) with either the given
     * existing value or a gray placeholder that clears on focus.
     *
     * @param field         the text field to configure
     * @param existingValue the pre-fill value, may be null or empty
     */
    private void installDimensionField(JTextField field, String existingValue) {
        if (existingValue != null && !existingValue.isEmpty()) {
            field.setText(existingValue);
        } else {
            field.setForeground(Color.GRAY);
            field.setText(PLACEHOLDER);
            field.addFocusListener(new java.awt.event.FocusAdapter() {
                @Override
                public void focusGained(java.awt.event.FocusEvent e) {
                    if (field.getForeground() == Color.GRAY) {
                        field.setText("");
                        field.setForeground(UIManager.getColor("TextField.foreground"));
                    }
                }
                @Override
                public void focusLost(java.awt.event.FocusEvent e) {
                    if (field.getText().isEmpty()) {
                        field.setForeground(Color.GRAY);
                        field.setText(PLACEHOLDER);
                    }
                }
            });
        }
    }

    /** Returns the trimmed value of a dimension field, or empty if it holds the placeholder. */
    private String dimensionValue(JTextField field) {
        if (field.getForeground() == Color.GRAY) {
            return "";
        }
        return field.getText().trim();
    }

    /** Returns whether the Center checkbox is selected. */
    public boolean isCenter() {
        return centerCheckBox.isSelected();
    }
}
