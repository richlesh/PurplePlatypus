/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.UndoableEditListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.JTextComponent;
import javax.swing.undo.CompoundEdit;
import javax.swing.undo.UndoManager;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Wikipedia link shortcut: typing {@code <<Unix>>} in the editor replaces it with
 * {@code [Unix](https://en.wikipedia.org/wiki/Unix)} as soon as the closing {@code >>} is typed.
 * <p>
 * The title must be on one line, at most {@link #MAX_TITLE} characters, contain no {@code <}
 * or {@code >}, and not start or end with whitespace (so {@code a << b >> c} is left alone).
 * Nothing is replaced inside fenced code blocks or inline code spans, or after a backslash
 * ({@code \<<Unix>>}). The replacement is a single undoable edit: Undo restores {@code <<Unix>>}.
 */
final class WikiLinkExpander {

    private WikiLinkExpander() {}

    static final String BASE_URL = "https://en.wikipedia.org/wiki/";
    static final int MAX_TITLE = 100;

    /** A token ending the text: {@code <<title>>} not preceded by another {@code <} or a backslash. */
    private static final Pattern TOKEN = Pattern.compile("(?<![<\\\\])<<([^<>\\r\\n]{1," + MAX_TITLE + "})>>$");
    private static final Pattern FENCE = Pattern.compile("^ {0,3}(`{3,}|~{3,})");

    /** Text {@code [start, end)} of the document to replace with {@code markdown}. */
    record Expansion(int start, int end, String markdown) {}

    /**
     * Returns the expansion for a {@code <<title>>} token that ends exactly at {@code end} in
     * {@code text}, or null if there is no valid token there.
     */
    static Expansion expansionAt(String text, int end) {
        if (end < 5 || end > text.length()) return null;
        int lineStart = Math.max(text.lastIndexOf('\n', end - 1) + 1, 0);
        String line = text.substring(lineStart, end);
        Matcher m = TOKEN.matcher(line);
        if (!m.find()) return null;
        String title = m.group(1);
        if (Character.isWhitespace(title.charAt(0))
                || Character.isWhitespace(title.charAt(title.length() - 1))) return null;
        if (insideInlineCode(line, m.start()) || insideFence(text, lineStart)) return null;
        return new Expansion(lineStart + m.start(), end, markdownLink(title));
    }

    /** {@code [title](https://en.wikipedia.org/wiki/Title_with_underscores)}. */
    static String markdownLink(String title) {
        String text = title.replaceAll("([\\\\\\[\\]])", "\\\\$1");
        return "[" + text + "](" + BASE_URL + urlTitle(title) + ")";
    }

    /**
     * The title as Wikipedia writes it in a URL: runs of whitespace become {@code _}, and
     * characters that would end or break a Markdown link destination are percent-encoded.
     * Letters (including non-ASCII), {@code #} (section links) and balanced parentheses such as
     * {@code Mercury_(planet)} are kept as is.
     */
    static String urlTitle(String title) {
        String t = title.trim().replaceAll("\\s+", "_");
        boolean balanced = parensBalanced(t);
        StringBuilder sb = new StringBuilder(t.length() + 8);
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            switch (c) {
                case '%' -> sb.append("%25");
                case '?' -> sb.append("%3F");
                case '"' -> sb.append("%22");
                case '\\' -> sb.append("%5C");
                case '`' -> sb.append("%60");
                case '(' -> sb.append(balanced ? "(" : "%28");
                case ')' -> sb.append(balanced ? ")" : "%29");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    private static boolean parensBalanced(String s) {
        int depth = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '(') depth++;
            else if (c == ')' && --depth < 0) return false;
        }
        return depth == 0;
    }

    /** True if position {@code pos} of the line is inside an unclosed run of backticks. */
    private static boolean insideInlineCode(String line, int pos) {
        int i = 0;
        String open = null;
        while (i < pos) {
            if (line.charAt(i) == '`') {
                int j = i;
                while (j < line.length() && line.charAt(j) == '`') j++;
                String run = line.substring(i, j);
                if (open == null) open = run;
                else if (open.equals(run)) open = null;
                i = j;
            } else {
                i++;
            }
        }
        return open != null;
    }

    /** True if the line starting at {@code lineStart} is inside a fenced code block. */
    private static boolean insideFence(String text, int lineStart) {
        String fence = null;
        for (String l : text.substring(0, lineStart).split("\n", -1)) {
            Matcher m = FENCE.matcher(l);
            if (!m.find()) continue;
            String marker = m.group(1);
            if (fence == null) {
                fence = marker;
            } else if (marker.charAt(0) == fence.charAt(0) && marker.length() >= fence.length()
                    && l.substring(m.end()).isBlank()) {
                fence = null;
            }
        }
        return fence != null;
    }

    /**
     * Watches {@code editor} for a typed {@code >} that completes a {@code <<title>>} token and
     * replaces the token with a Wikipedia link, recorded in {@code undoManager} as one edit.
     */
    static void install(JTextComponent editor, UndoManager undoManager) {
        editor.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                if (e.getLength() != 1) return;
                Document doc = e.getDocument();
                int end = e.getOffset() + 1;
                try {
                    if (end < 2 || !">>".equals(doc.getText(end - 2, 2))) return;
                } catch (BadLocationException ex) {
                    return;
                }
                // The document can't be changed from inside its own listener
                SwingUtilities.invokeLater(() -> expand(editor, undoManager, end));
            }

            @Override public void removeUpdate(DocumentEvent e) {}
            @Override public void changedUpdate(DocumentEvent e) {}
        });
    }

    private static void expand(JTextComponent editor, UndoManager undoManager, int end) {
        Document doc = editor.getDocument();
        if (end > doc.getLength()) return;
        Expansion x;
        try {
            x = expansionAt(doc.getText(0, end), end);
        } catch (BadLocationException ex) {
            return;
        }
        if (x == null) return;
        replaceAsOneEdit(editor, undoManager, x.start(), x.end(), x.markdown());
    }

    /**
     * The Wikipedia link for selected text, or null if the selection can't be a title (same
     * rules as the {@code <<title>>} shortcut). Whitespace around the selection is kept
     * outside the link.
     */
    static String linkForSelection(String selection) {
        if (selection == null) return null;
        String title = selection.strip();
        if (title.isEmpty() || title.length() > MAX_TITLE
                || title.chars().anyMatch(c -> c == '<' || c == '>' || c == '\n' || c == '\r')) {
            return null;
        }
        int lead = selection.indexOf(title);
        return selection.substring(0, lead) + markdownLink(title)
                + selection.substring(lead + title.length());
    }

    /**
     * Replaces the editor's selection with its Wikipedia link as one undoable edit.
     *
     * @return false if the selection can't be converted
     */
    static boolean convertSelection(JTextComponent editor, UndoManager undoManager) {
        int start = editor.getSelectionStart(), end = editor.getSelectionEnd();
        String link = linkForSelection(editor.getSelectedText());
        if (start == end || link == null) return false;
        replaceAsOneEdit(editor, undoManager, start, end, link);
        return true;
    }

    /** Replaces {@code [start, end)} with {@code text}, recorded as one edit in {@code undoManager}. */
    private static void replaceAsOneEdit(JTextComponent editor, UndoManager undoManager,
                                         int start, int end, String text) {
        Document doc = editor.getDocument();
        // Collect the remove + insert into one edit so a single Undo restores the original
        CompoundEdit compound = new CompoundEdit();
        UndoableEditListener collector = ev -> compound.addEdit(ev.getEdit());
        doc.removeUndoableEditListener(undoManager);
        doc.addUndoableEditListener(collector);
        try {
            doc.remove(start, end - start);
            doc.insertString(start, text, null);
            editor.setCaretPosition(start + text.length());
        } catch (BadLocationException ex) {
            // Document changed underneath us; keep whatever was done
        } finally {
            doc.removeUndoableEditListener(collector);
            doc.addUndoableEditListener(undoManager);
            compound.end();
            if (compound.canUndo()) undoManager.addEdit(compound);
        }
    }
}
