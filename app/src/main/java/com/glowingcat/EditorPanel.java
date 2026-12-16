/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.RSyntaxDocument;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rtextarea.RTextScrollPane;

import javax.swing.*;
import java.awt.*;

/**
 * A panel containing an RSyntaxTextArea configured for Markdown editing
 * with syntax highlighting and line numbers.
 */
public class EditorPanel extends JPanel {

    private final RSyntaxTextArea textArea;
    private final RTextScrollPane scrollPane;

    /** Called before a paste; returns true if it handled the paste itself. */
    private java.util.function.BooleanSupplier pasteInterceptor;

    /** True while {@link #pastePlain()} runs, so the interceptor is skipped. */
    private boolean plainPasteOnce;

    /** Pastes the clipboard's plain text (or whatever the editor normally pastes), ignoring the interceptor. */
    public void pastePlain() {
        plainPasteOnce = true;
        try {
            textArea.paste();
        } finally {
            plainPasteOnce = false;
        }
    }

    /** Lets the owner handle some pastes itself (for example an image on the clipboard). */
    public void setPasteInterceptor(java.util.function.BooleanSupplier interceptor) {
        this.pasteInterceptor = interceptor;
    }

    public EditorPanel(Preferences preferences) {
        super(new BorderLayout());

        // Headings fold the section below them
        org.fife.ui.rsyntaxtextarea.folding.FoldParserManager.get()
                .addFoldParserMapping(SyntaxConstants.SYNTAX_STYLE_MARKDOWN, new MarkdownFoldParser());

        textArea = new RSyntaxTextArea() {
            // Every paste path (Cmd+V, Edit menu, context menu) ends in paste()
            @Override
            public void paste() {
                java.util.function.BooleanSupplier handler = pasteInterceptor;
                if (!plainPasteOnce && handler != null && handler.getAsBoolean()) return;
                super.paste();
            }
        };
        textArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_MARKDOWN);

        // RSyntaxTextArea 3.5.3's stock MarkdownTokenMaker emits an overlapping
        // duplicate token for the character after a non-heading '#', which the
        // painter draws twice (e.g. "#1" renders as "#11"). Install a corrected
        // token maker directly on the document to paint each character once.
        if (textArea.getDocument() instanceof RSyntaxDocument doc) {
            doc.setSyntaxStyle(new FixedMarkdownTokenMaker());
        }

        textArea.setFont(new Font(preferences.getEditorFontFamily(), Font.PLAIN, preferences.getEditorFontSize()));
        textArea.setLineWrap(true);
        textArea.setWrapStyleWord(true);
        textArea.setDragEnabled(false);
        textArea.setCodeFoldingEnabled(true);
        textArea.setAntiAliasingEnabled(true);
        textArea.setTokenPainterFactory(new CustomTokenPainterFactory());
        textArea.setSelectionColor(preferences.getSelectionColorObj());
        textArea.setUseSelectedTextColor(true);
        textArea.setTabSize(preferences.getTabSize());
        textArea.setTabsEmulated(!preferences.isUseTabs());

        scrollPane = new RTextScrollPane(textArea);
        scrollPane.setLineNumbersEnabled(true);
        scrollPane.setFoldIndicatorEnabled(true);
        // A caret that lands in a folded section (a search hit, Go to Line, the outline) opens it
        textArea.addCaretListener(e -> {
            var folds = textArea.getFoldManager();
            if (!folds.isCodeFoldingSupportedAndEnabled()) return;
            int dot = e.getDot();
            int line = textArea.getDocument().getDefaultRootElement().getElementIndex(dot);
            if (folds.isLineHidden(line)) folds.ensureOffsetNotInClosedFold(dot);
        });
        scrollPane.setBorder(BorderFactory.createTitledBorder(Messages.get("editor.borderTitle")));

        add(scrollPane, BorderLayout.CENTER);
    }

    /** Returns the text area component. */
    public RSyntaxTextArea getTextArea() {
        return textArea;
    }

    /** Returns the scroll pane wrapping the text area. */
    public RTextScrollPane getScrollPane() {
        return scrollPane;
    }

    /** Folds every section, or opens them all. */
    public void setAllFolded(boolean folded) {
        invokeFoldAction(folded
                ? org.fife.ui.rsyntaxtextarea.RSyntaxTextAreaEditorKit.rstaCollapseAllFoldsAction
                : org.fife.ui.rsyntaxtextarea.RSyntaxTextAreaEditorKit.rstaExpandAllFoldsAction);
    }

    /** Folds or opens the innermost section around the caret. */
    public void toggleFoldAtCaret() {
        invokeFoldAction(org.fife.ui.rsyntaxtextarea.RSyntaxTextAreaEditorKit.rstaToggleCurrentFoldAction);
    }

    private void invokeFoldAction(String name) {
        javax.swing.Action action = textArea.getActionMap().get(name);
        if (action != null) {
            action.actionPerformed(new java.awt.event.ActionEvent(textArea, java.awt.event.ActionEvent.ACTION_PERFORMED, name));
        }
    }

    /** Applies font and editor preferences. */
    public void applyPreferences(Preferences preferences) {
        textArea.setFont(new Font(preferences.getEditorFontFamily(), Font.PLAIN, preferences.getEditorFontSize()));
        textArea.setSelectionColor(preferences.getSelectionColorObj());
        textArea.setTabSize(preferences.getTabSize());
        textArea.setTabsEmulated(!preferences.isUseTabs());
    }
}
