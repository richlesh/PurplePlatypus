/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.KeyStroke;
import javax.swing.text.BadLocationException;
import javax.swing.undo.UndoManager;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Return in a Markdown list continues the list: after {@code - item}, {@code * item},
 * {@code 1. item}, or {@code - [ ] task} the next line starts with the next marker
 * ({@code - [ ] } for tasks, the next number for ordered lists). Return on an empty item ends
 * the list by removing its marker.
 * <p>
 * Inserting an item in the middle of an ordered list renumbers the items after it, unless the
 * list uses one number throughout ({@code 1. 1. 1.}). Return inside a fenced code block, with
 * text selected, or before the marker is left to the editor.
 */
final class ListContinuation {

    private ListContinuation() {}

    /** indent, marker, delimiter of an ordered marker, spacing, task checkbox, content */
    private static final Pattern ITEM = Pattern.compile(
            "^([ \\t]*)([-*+]|(\\d{1,9})([.)]))([ \\t]+)(\\[[ xX]\\][ \\t]+)?(.*)$");
    private static final int INDENT = 1, MARKER = 2, NUMBER = 3, DELIM = 4, SPACING = 5, CHECKBOX = 6, CONTENT = 7;

    /** The document after Return, and where the caret goes. */
    record Result(String text, int caret) {}

    /**
     * What pressing Return at {@code caret} in {@code text} should do, or null if it is not a list
     * item (the editor then inserts a plain line break).
     */
    static Result onReturn(String text, int caret) {
        int lineStart = text.lastIndexOf('\n', caret - 1) + 1;
        int lineEnd = text.indexOf('\n', caret);
        if (lineEnd < 0) lineEnd = text.length();
        String line = text.substring(lineStart, lineEnd);
        Matcher m = ITEM.matcher(line);
        if (!m.matches()) return null;
        int col = caret - lineStart;
        if (col < m.start(CONTENT)) return null; // caret inside the marker
        if (WikiLinkExpander.insideFence(text, lineStart)) return null;

        // Empty item: end the list
        if (m.group(CONTENT).isBlank()) {
            return new Result(text.substring(0, lineStart) + text.substring(lineEnd), lineStart);
        }

        String indent = m.group(INDENT);
        boolean ordered = m.group(NUMBER) != null;
        String delim = ordered ? m.group(DELIM) : "";
        String rest = text.substring(lineEnd);

        long number = 0;
        boolean renumber = false;
        if (ordered) {
            long current = Long.parseLong(m.group(NUMBER));
            Long next = nextSiblingNumber(rest, indent, delim);
            // "1. 1. 1." style: every item has the same number, so the new one does too
            number = next != null && next == current ? current : current + 1;
            renumber = next != null && next != current;
        }
        String marker = ordered ? number + delim : m.group(MARKER);
        String checkbox = m.group(CHECKBOX) != null ? "[ ] " : "";
        String newPrefix = indent + marker + m.group(SPACING) + checkbox;

        String before = line.substring(0, col);
        String after = line.substring(col);
        if (!after.isBlank()) before = before.stripTrailing();
        else after = "";
        String newLine = newPrefix + after.stripLeading();

        if (renumber) rest = renumberFollowing(rest, indent, delim, number + 1);
        String out = text.substring(0, lineStart) + before + "\n" + newLine + rest;
        return new Result(out, lineStart + before.length() + 1 + newPrefix.length());
    }

    /** The number of the next ordered item at the same indent after this one, or null. */
    private static Long nextSiblingNumber(String rest, String indent, String delim) {
        for (String l : rest.split("\n", -1)) {
            if (l.isBlank()) continue;
            Matcher m = ITEM.matcher(l);
            if (m.matches() && m.group(INDENT).equals(indent)) {
                return m.group(NUMBER) != null && m.group(DELIM).equals(delim) ? Long.valueOf(m.group(NUMBER)) : null;
            }
            if (leading(l) > indent.length()) continue; // nested item or continuation text
            return null;
        }
        return null;
    }

    /** Renumbers the ordered items that follow, starting with {@code first}. */
    private static String renumberFollowing(String rest, String indent, String delim, long first) {
        String[] lines = rest.split("\n", -1);
        long n = first;
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i];
            if (l.isBlank()) continue;
            Matcher m = ITEM.matcher(l);
            if (m.matches() && m.group(INDENT).equals(indent)) {
                if (m.group(NUMBER) == null || !m.group(DELIM).equals(delim)) break;
                lines[i] = indent + n + delim + l.substring(m.start(SPACING));
                n++;
            } else if (leading(l) <= indent.length()) {
                break;
            }
        }
        return String.join("\n", lines);
    }

    private static int leading(String line) {
        int i = 0;
        while (i < line.length() && (line.charAt(i) == ' ' || line.charAt(i) == '\t')) i++;
        return i;
    }

    /** Makes Return in {@code area} continue lists; other Returns behave as before. */
    static void install(RSyntaxTextArea area, UndoManager undoManager) {
        KeyStroke enter = KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0);
        Object key = area.getInputMap().get(enter);
        final Action original = key != null ? area.getActionMap().get(key) : null;
        area.getInputMap().put(enter, "pp.continueList");
        area.getActionMap().put("pp.continueList", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (!handle(area, undoManager) && original != null) original.actionPerformed(e);
            }
        });
    }

    /** Applies Return to the editor if the caret is in a list item; returns false if not. */
    private static boolean handle(RSyntaxTextArea area, UndoManager undoManager) {
        if (!area.isEditable() || area.getSelectionStart() != area.getSelectionEnd()) return false;
        try {
            String text = area.getText(0, area.getDocument().getLength());
            Result r = onReturn(text, area.getCaretPosition());
            if (r == null) return false;
            // Replace only the part of the document that changed, as one undoable edit
            int max = Math.min(text.length(), r.text().length());
            int p = 0;
            while (p < max && text.charAt(p) == r.text().charAt(p)) p++;
            int s = 0;
            while (s < max - p && text.charAt(text.length() - 1 - s) == r.text().charAt(r.text().length() - 1 - s)) s++;
            WikiLinkExpander.replaceAsOneEdit(area, undoManager, p, text.length() - s,
                    r.text().substring(p, r.text().length() - s));
            area.setCaretPosition(Math.min(r.caret(), area.getDocument().getLength()));
            return true;
        } catch (BadLocationException ex) {
            return false;
        }
    }
}
