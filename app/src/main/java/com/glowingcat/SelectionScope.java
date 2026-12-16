/*
 * (c) 2026 Glowing Cat Software
 */

/**
 * SelectionScope.java
 *
 * The selected text as a stand-in for the whole document, for one AI request.
 */
package com.glowingcat;

import com.glowingcat.aichat.DocumentEditor;
import org.fife.ui.rtextarea.RTextArea;

/**
 * Lets the AI chat work on a selection without being sent the rest of the document. The AI
 * is given the selected text as "the document", and what it returns replaces the selection in
 * the real editor as one undo step.
 * <p>
 * If the text has moved since the request, it is found again. If it has changed, or it now
 * appears more than once, nothing is replaced and {@code onMismatch} is run so the user is told.
 */
final class SelectionScope implements DocumentEditor {

    private final RTextArea area;
    private final String filepath;
    private final String original;
    private final int start;
    private final Runnable onMismatch;

    /**
     * @param area       the editor holding the document
     * @param filepath   the document's path, or null if it is unsaved
     * @param original   the selected text
     * @param start      the offset where the selection begins
     * @param onMismatch run (on the event thread) when the selection can't be found again
     */
    SelectionScope(RTextArea area, String filepath, String original, int start, Runnable onMismatch) {
        this.area = area;
        this.filepath = filepath;
        this.original = original;
        this.start = start;
        this.onMismatch = onMismatch;
    }

    /** The selected text, which is all the AI sees. */
    @Override
    public String getText() {
        return original;
    }

    @Override
    public String getFilepath() {
        return filepath;
    }

    /** Replaces the selection with the AI's rewrite. */
    @Override
    public void setText(String rewritten) {
        if (java.awt.EventQueue.isDispatchThread()) {
            replace(rewritten);
        } else {
            java.awt.EventQueue.invokeLater(() -> replace(rewritten));
        }
    }

    private void replace(String rewritten) {
        String doc = area.getText();
        int at = locate(doc);
        if (at < 0) {
            onMismatch.run();
            return;
        }
        String text = keepEnding(original, rewritten);
        area.beginAtomicEdit();
        try {
            area.replaceRange(text, at, at + original.length());
        } finally {
            area.endAtomicEdit();
        }
        area.select(at, at + text.length());
    }

    /** Where the selected text is in the document now, or -1 if it can't be found unambiguously. */
    private int locate(String doc) {
        if (start >= 0 && doc.startsWith(original, start)) return start;
        int first = doc.indexOf(original);
        return first >= 0 && doc.indexOf(original, first + 1) < 0 ? first : -1;
    }

    /**
     * {@code rewritten} with the same trailing line break (or lack of one) as {@code original},
     * so a rewrite never merges the selection into the next line or leaves a stray blank line.
     */
    static String keepEnding(String original, String rewritten) {
        boolean wants = original.endsWith("\n");
        boolean has = rewritten.endsWith("\n");
        if (wants && !has) return rewritten + "\n";
        if (!wants && has) return rewritten.replaceFirst("\n+$", "");
        return rewritten;
    }
}
