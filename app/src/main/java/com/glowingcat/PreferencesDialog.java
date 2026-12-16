/*
 * (c) 2026 Glowing Cat Software
 */

/**
 * PreferencesDialog.java
 *
 * A modal dialog for editing PurplePlatypus user preferences (fonts and editor settings).
 * AI/LLM settings are handled by AIChatPreferencesDialog.
 */
package com.glowingcat;

import com.glowingcat.spellcheck.LanguageDownloader;

import javax.swing.*;
import java.awt.*;

public class PreferencesDialog extends JDialog {

    private final JComboBox<String> editorFontCombo;
    private final JComboBox<Integer> editorSizeCombo;
    private final JComboBox<String> previewFontCombo;
    private final JComboBox<Integer> previewSizeCombo;
    private final JComboBox<String> previewCodeFontCombo;
    private final JComboBox<Integer> previewCodeSizeCombo;
    private final JComboBox<String> spellCheckLanguageCombo;
    private final JCheckBox styleChecksBox;
    private final StylesheetChooser stylesheetChooser;
    private final JCheckBox autosaveBox;
    private final JComboBox<String> uiLanguageCombo;
    private final Color[] selectionColor;
    private final JCheckBox useTabsBox;
    private final JSpinner tabSizeSpinner;
    private final Color[] buttonHighlightColor;
    private boolean confirmed = false;

    private static final Integer[] FONT_SIZES = {8, 9, 10, 11, 12, 13, 14, 16, 18, 20, 22, 24, 28, 32, 36};

    public PreferencesDialog(JFrame owner, Preferences prefs) {
        super(owner, Messages.get("dialog.prefs.title"), true);

        String[] fontFamilies = GraphicsEnvironment.getLocalGraphicsEnvironment()
                .getAvailableFontFamilyNames();

        // Initialize font combos
        editorFontCombo = new JComboBox<>(fontFamilies);
        editorFontCombo.setSelectedItem(prefs.getEditorFontFamily());
        editorSizeCombo = new JComboBox<>(FONT_SIZES);
        editorSizeCombo.setSelectedItem(prefs.getEditorFontSize());

        previewFontCombo = new JComboBox<>(fontFamilies);
        previewFontCombo.setSelectedItem(prefs.getPreviewFontFamily());
        previewSizeCombo = new JComboBox<>(FONT_SIZES);
        previewSizeCombo.setSelectedItem(prefs.getPreviewFontSize());

        previewCodeFontCombo = new JComboBox<>(fontFamilies);
        previewCodeFontCombo.setSelectedItem(prefs.getPreviewCodeFontFamily());
        previewCodeSizeCombo = new JComboBox<>(FONT_SIZES);
        previewCodeSizeCombo.setSelectedItem(prefs.getPreviewCodeFontSize());

        // Initialize editor settings
        selectionColor = new Color[]{prefs.getSelectionColorObj()};
        useTabsBox = new JCheckBox(Messages.get("dialog.prefs.useTabs"), prefs.isUseTabs());
        tabSizeSpinner = new JSpinner(new SpinnerNumberModel(prefs.getTabSize(), 1, 8, 1));

        buttonHighlightColor = new Color[]{prefs.getButtonHighlightColorObj()};

        stylesheetChooser = new StylesheetChooser(prefs.getPreviewStylesheet());
        autosaveBox = new JCheckBox(Messages.get("dialog.prefs.autosave"), prefs.isAutosaveEnabled());
        autosaveBox.setToolTipText(Messages.get("dialog.prefs.autosave.tooltip"));

        // Initialize UI language combo
        String[] uiLanguages = {"System Default", "English", "Español", "Français", "Deutsch", "Italiano", "日本語", "中文"};
        uiLanguageCombo = new JComboBox<>(uiLanguages);
        String currentUiLang = prefs.getUiLanguage();
        uiLanguageCombo.setSelectedItem(switch (currentUiLang) {
            case "es" -> "Español";
            case "fr" -> "Français";
            case "de" -> "Deutsch";
            case "it" -> "Italiano";
            case "ja" -> "日本語";
            case "zh" -> "中文";
            case "en" -> "English";
            default -> "System Default";
        });

        // Initialize spell check language combo — sorted by language code
        java.util.Map<String, String> langs = LanguageDownloader.getAvailableLanguages();
        String[] languageCodes = langs.keySet().toArray(new String[0]);
        java.util.Arrays.sort(languageCodes);
        String[] languageDisplayNames = new String[languageCodes.length];
        for (int i = 0; i < languageCodes.length; i++) {
            languageDisplayNames[i] = langs.get(languageCodes[i]);
        }
        spellCheckLanguageCombo = new JComboBox<>(languageDisplayNames);
        String currentLangCode = prefs.getSpellCheckLanguage();
        spellCheckLanguageCombo.setSelectedItem(LanguageDownloader.getDisplayName(currentLangCode));

        styleChecksBox = new JCheckBox(Messages.get("dialog.prefs.styleChecks"), prefs.isStyleChecks());
        styleChecksBox.setToolTipText(Messages.get("dialog.prefs.styleChecks.tooltip"));

        // === Main layout ===
        JPanel mainPanel = buildFontPanel();
        mainPanel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        add(mainPanel, BorderLayout.CENTER);

        // Buttons
        JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton okButton = new JButton(Messages.get("dialog.prefs.ok"));
        JButton cancelButton = new JButton(Messages.get("dialog.prefs.cancel"));
        okButton.addActionListener(e -> { if (stylesheetChooser.validatePath()) { confirmed = true; dispose(); } });
        cancelButton.addActionListener(e -> dispose());
        buttonPanel.add(okButton);
        buttonPanel.add(cancelButton);
        add(buttonPanel, BorderLayout.SOUTH);

        getRootPane().setDefaultButton(okButton);
        pack();
        setLocationRelativeTo(owner);
        setResizable(false);
    }

    private JPanel buildFontPanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createTitledBorder(Messages.get("dialog.prefs.fonts")));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 6, 4, 6);
        gbc.anchor = GridBagConstraints.WEST;
        int row = 0;

        // Editor section
        gbc.gridx = 0; gbc.gridy = row; gbc.gridwidth = 2;
        JLabel editorHeader = new JLabel(Messages.get("dialog.prefs.markdownSource"));
        editorHeader.setFont(editorHeader.getFont().deriveFont(Font.BOLD));
        panel.add(editorHeader, gbc);

        gbc.gridwidth = 1;
        gbc.gridy = ++row; gbc.gridx = 0; gbc.fill = GridBagConstraints.NONE;
        panel.add(new JLabel(Messages.get("dialog.prefs.font")), gbc);
        gbc.gridx = 1; gbc.fill = GridBagConstraints.HORIZONTAL; gbc.weightx = 1;
        panel.add(editorFontCombo, gbc);
        gbc.weightx = 0;

        gbc.gridy = ++row; gbc.gridx = 0; gbc.fill = GridBagConstraints.NONE;
        panel.add(new JLabel(Messages.get("dialog.prefs.size")), gbc);
        gbc.gridx = 1; gbc.fill = GridBagConstraints.HORIZONTAL;
        panel.add(editorSizeCombo, gbc);

        // Separator
        gbc.gridy = ++row; gbc.gridx = 0; gbc.gridwidth = 2; gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(10, 6, 10, 6);
        panel.add(new JSeparator(), gbc);
        gbc.insets = new Insets(4, 6, 4, 6);

        // Preview Text section
        gbc.gridy = ++row; gbc.gridx = 0; gbc.gridwidth = 2;
        JLabel previewHeader = new JLabel(Messages.get("dialog.prefs.previewText"));
        previewHeader.setFont(previewHeader.getFont().deriveFont(Font.BOLD));
        panel.add(previewHeader, gbc);

        gbc.gridwidth = 1;
        gbc.gridy = ++row; gbc.gridx = 0; gbc.fill = GridBagConstraints.NONE;
        panel.add(new JLabel(Messages.get("dialog.prefs.font")), gbc);
        gbc.gridx = 1; gbc.fill = GridBagConstraints.HORIZONTAL;
        panel.add(previewFontCombo, gbc);

        gbc.gridy = ++row; gbc.gridx = 0; gbc.fill = GridBagConstraints.NONE;
        panel.add(new JLabel(Messages.get("dialog.prefs.size")), gbc);
        gbc.gridx = 1; gbc.fill = GridBagConstraints.HORIZONTAL;
        panel.add(previewSizeCombo, gbc);

        // Separator
        gbc.gridy = ++row; gbc.gridx = 0; gbc.gridwidth = 2; gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(10, 6, 10, 6);
        panel.add(new JSeparator(), gbc);
        gbc.insets = new Insets(4, 6, 4, 6);

        // Preview Code section
        gbc.gridy = ++row; gbc.gridx = 0; gbc.gridwidth = 2;
        JLabel previewCodeHeader = new JLabel(Messages.get("dialog.prefs.previewCode"));
        previewCodeHeader.setFont(previewCodeHeader.getFont().deriveFont(Font.BOLD));
        panel.add(previewCodeHeader, gbc);

        gbc.gridwidth = 1;
        gbc.gridy = ++row; gbc.gridx = 0; gbc.fill = GridBagConstraints.NONE;
        panel.add(new JLabel(Messages.get("dialog.prefs.font")), gbc);
        gbc.gridx = 1; gbc.fill = GridBagConstraints.HORIZONTAL;
        panel.add(previewCodeFontCombo, gbc);

        gbc.gridy = ++row; gbc.gridx = 0; gbc.fill = GridBagConstraints.NONE;
        panel.add(new JLabel(Messages.get("dialog.prefs.size")), gbc);
        gbc.gridx = 1; gbc.fill = GridBagConstraints.HORIZONTAL;
        panel.add(previewCodeSizeCombo, gbc);

        // Separator
        gbc.gridy = ++row; gbc.gridx = 0; gbc.gridwidth = 2; gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(10, 6, 10, 6);
        panel.add(new JSeparator(), gbc);
        gbc.insets = new Insets(4, 6, 4, 6);

        // Preview stylesheet section
        gbc.gridy = ++row; gbc.gridx = 0; gbc.gridwidth = 2;
        JLabel stylesheetHeader = new JLabel(Messages.get("dialog.prefs.stylesheet"));
        stylesheetHeader.setFont(stylesheetHeader.getFont().deriveFont(Font.BOLD));
        panel.add(stylesheetHeader, gbc);

        gbc.gridy = ++row; gbc.fill = GridBagConstraints.HORIZONTAL;
        panel.add(stylesheetChooser, gbc);

        gbc.gridy = ++row; gbc.fill = GridBagConstraints.NONE;
        JLabel stylesheetHint = new JLabel(Messages.get("dialog.prefs.stylesheet.hint"));
        stylesheetHint.setFont(stylesheetHint.getFont().deriveFont(Font.PLAIN, stylesheetHint.getFont().getSize2D() - 1f));
        stylesheetHint.setForeground(Color.GRAY);
        panel.add(stylesheetHint, gbc);
        gbc.gridwidth = 1;

        // Separator
        gbc.gridy = ++row; gbc.gridx = 0; gbc.gridwidth = 2; gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(10, 6, 10, 6);
        panel.add(new JSeparator(), gbc);
        gbc.insets = new Insets(4, 6, 4, 6);

        // Editor section
        gbc.gridy = ++row; gbc.gridx = 0; gbc.gridwidth = 2;
        JLabel editorSettingsHeader = new JLabel(Messages.get("dialog.prefs.editor"));
        editorSettingsHeader.setFont(editorSettingsHeader.getFont().deriveFont(Font.BOLD));
        panel.add(editorSettingsHeader, gbc);

        gbc.gridwidth = 1;
        gbc.gridy = ++row; gbc.gridx = 0; gbc.fill = GridBagConstraints.NONE;
        panel.add(new JLabel(Messages.get("dialog.prefs.selectionColor")), gbc);
        JPanel hlSwatch = new JPanel();
        hlSwatch.setBackground(selectionColor[0]);
        hlSwatch.setPreferredSize(new Dimension(60, 24));
        hlSwatch.setBorder(BorderFactory.createLineBorder(Color.DARK_GRAY));
        hlSwatch.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        hlSwatch.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mouseClicked(java.awt.event.MouseEvent e) {
                Color c = JColorChooser.showDialog(PreferencesDialog.this, Messages.get("dialog.prefs.selectionColor"), selectionColor[0]);
                if (c != null) { selectionColor[0] = c; hlSwatch.setBackground(c); }
            }
        });
        gbc.gridx = 1; gbc.fill = GridBagConstraints.NONE;
        panel.add(hlSwatch, gbc);

        gbc.gridy = ++row; gbc.gridx = 0; gbc.gridwidth = 2; gbc.fill = GridBagConstraints.NONE;
        panel.add(useTabsBox, gbc);

        gbc.gridwidth = 1;
        gbc.gridy = ++row; gbc.gridx = 0; gbc.fill = GridBagConstraints.NONE;
        panel.add(new JLabel(Messages.get("dialog.prefs.spacesForTab")), gbc);
        gbc.gridx = 1; gbc.fill = GridBagConstraints.NONE;
        panel.add(tabSizeSpinner, gbc);

        gbc.gridy = ++row; gbc.gridx = 0; gbc.fill = GridBagConstraints.NONE;
        panel.add(new JLabel(Messages.get("dialog.prefs.spellCheckLanguage")), gbc);
        gbc.gridx = 1; gbc.fill = GridBagConstraints.HORIZONTAL;
        panel.add(spellCheckLanguageCombo, gbc);

        gbc.gridy = ++row; gbc.gridx = 0; gbc.gridwidth = 2; gbc.fill = GridBagConstraints.NONE;
        panel.add(styleChecksBox, gbc);

        gbc.gridy = ++row; gbc.gridx = 0; gbc.gridwidth = 2; gbc.fill = GridBagConstraints.NONE;
        panel.add(autosaveBox, gbc);
        gbc.gridwidth = 1;

        // Separator
        gbc.gridy = ++row; gbc.gridx = 0; gbc.gridwidth = 2; gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(10, 6, 10, 6);
        panel.add(new JSeparator(), gbc);
        gbc.insets = new Insets(4, 6, 4, 6);

        // Appearance section
        gbc.gridy = ++row; gbc.gridx = 0; gbc.gridwidth = 2;
        JLabel appearHeader = new JLabel(Messages.get("dialog.prefs.appearance"));
        appearHeader.setFont(appearHeader.getFont().deriveFont(Font.BOLD));
        panel.add(appearHeader, gbc);

        gbc.gridwidth = 1;
        gbc.gridy = ++row; gbc.gridx = 0; gbc.fill = GridBagConstraints.NONE;
        panel.add(new JLabel(Messages.get("dialog.prefs.buttonHighlight")), gbc);
        JPanel btnHlSwatch = new JPanel();
        btnHlSwatch.setBackground(buttonHighlightColor[0]);
        btnHlSwatch.setPreferredSize(new Dimension(60, 24));
        btnHlSwatch.setBorder(BorderFactory.createLineBorder(Color.DARK_GRAY));
        btnHlSwatch.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btnHlSwatch.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mouseClicked(java.awt.event.MouseEvent e) {
                Color c = JColorChooser.showDialog(PreferencesDialog.this, Messages.get("dialog.prefs.buttonHighlight"), buttonHighlightColor[0]);
                if (c != null) { buttonHighlightColor[0] = c; btnHlSwatch.setBackground(c); }
            }
        });
        gbc.gridx = 1; gbc.fill = GridBagConstraints.NONE;
        panel.add(btnHlSwatch, gbc);

        gbc.gridy = ++row; gbc.gridx = 0; gbc.fill = GridBagConstraints.NONE;
        panel.add(new JLabel(Messages.get("dialog.prefs.language")), gbc);
        gbc.gridx = 1; gbc.fill = GridBagConstraints.HORIZONTAL;
        panel.add(uiLanguageCombo, gbc);

        // Vertical glue to push content to top
        gbc.gridy = ++row; gbc.gridx = 0; gbc.gridwidth = 2; gbc.weighty = 1;
        gbc.fill = GridBagConstraints.VERTICAL;
        panel.add(Box.createVerticalGlue(), gbc);

        return panel;
    }

    public boolean isConfirmed() { return confirmed; }

    public void applyTo(Preferences prefs) {
        prefs.setEditorFontFamily((String) editorFontCombo.getSelectedItem());
        prefs.setEditorFontSize((Integer) editorSizeCombo.getSelectedItem());
        prefs.setPreviewFontFamily((String) previewFontCombo.getSelectedItem());
        prefs.setPreviewFontSize((Integer) previewSizeCombo.getSelectedItem());
        prefs.setPreviewCodeFontFamily((String) previewCodeFontCombo.getSelectedItem());
        prefs.setPreviewCodeFontSize((Integer) previewCodeSizeCombo.getSelectedItem());
        prefs.setSelectionColor(selectionColor[0]);
        prefs.setUseTabs(useTabsBox.isSelected());
        prefs.setTabSize((Integer) tabSizeSpinner.getValue());
        prefs.setButtonHighlightColor(buttonHighlightColor[0]);
        prefs.setPreviewStylesheet(stylesheetChooser.getPath());
        prefs.setAutosaveEnabled(autosaveBox.isSelected());
        String selectedDisplayName = (String) spellCheckLanguageCombo.getSelectedItem();
        prefs.setSpellCheckLanguage(LanguageDownloader.getCodeForDisplayName(selectedDisplayName));
        prefs.setStyleChecks(styleChecksBox.isSelected());
        String selectedUiLang = (String) uiLanguageCombo.getSelectedItem();
        prefs.setUiLanguage(switch (selectedUiLang) {
            case "Español" -> "es";
            case "Français" -> "fr";
            case "Deutsch" -> "de";
            case "Italiano" -> "it";
            case "日本語" -> "ja";
            case "中文" -> "zh";
            case "English" -> "en";
            default -> "";
        });
    }
}
