/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Markdown &gt; Increase Heading / Decrease Heading: adds or removes one {@code #} on each heading
 * line the selection touches (the caret's line when nothing is selected).
 * <p>
 * {@code ## Title} becomes {@code ### Title} (increase) or {@code # Title} (decrease). A plain text
 * line counts as level 0, so increasing it makes an H1 and decreasing an H1 turns it back into plain
 * text. Headings stop at H6 and plain text can't go below level 0. Blank lines, lines inside code
 * fences, and lines that are already something else (list items, quotes, tables, indented code,
 * HTML) are left alone.
 */
final class HeadingLevel {

    private HeadingLevel() {}

    /** The new document text and where the selection (or caret) goes. */
    record Result(String text, int selStart, int selEnd) {}

    private static final Pattern HEADING = Pattern.compile("^( {0,3})(#{1,6})(?:[ \\t]+(.*))?$");
    private static final Pattern FENCE = Pattern.compile("^ {0,3}(```|~~~)");
    private static final Pattern NOT_PLAIN = Pattern.compile(
            "^(?:\\s{4,}|\\t|[-*+]\\s|\\d+[.)]\\s|>|\\||<|[-*_=]{3,}\\s*$|```|~~~|\\[[^\\]]*\\]:\\s|\\||:::)");

    /**
     * @param delta +1 to add a {@code #}, -1 to remove one
     * @return the change, or null if no line would change
     */
    static Result change(String text, int selStart, int selEnd, int delta) {
        int first = text.lastIndexOf('\n', Math.max(selStart - 1, 0)) + 1;
        if (selStart == 0) first = 0;
        // A selection that ends at the very start of a line doesn't include that line
        int lastPos = selEnd > selStart && selEnd > 0 && text.charAt(selEnd - 1) == '\n' ? selEnd - 1 : selEnd;
        int lastEnd = text.indexOf('\n', lastPos);
        if (lastEnd < 0) lastEnd = text.length();

        boolean inFence = WikiLinkExpander.insideFence(text, first);
        List<String> out = new ArrayList<>();
        boolean changed = false;
        int caretColDelta = 0;
        for (String line : text.substring(first, lastEnd).split("\n", -1)) {
            String updated = line;
            if (FENCE.matcher(line).find()) {
                inFence = !inFence;
            } else if (!inFence) {
                updated = changeLine(line, delta);
            }
            if (!updated.equals(line)) changed = true;
            if (selStart == selEnd) caretColDelta = updated.length() - line.length(); // one line only
            out.add(updated);
        }
        if (!changed) return null;

        String block = String.join("\n", out);
        String result = text.substring(0, first) + block + text.substring(lastEnd);
        if (selStart == selEnd) {
            // With no selection only the caret's line was processed
            int newCaret = Math.max(first, Math.min(selStart + caretColDelta, first + block.length()));
            return new Result(result, newCaret, newCaret);
        }
        return new Result(result, first, first + block.length());
    }

    /** One line, one level up or down. */
    static String changeLine(String line, int delta) {
        Matcher m = HEADING.matcher(line);
        if (m.matches()) {
            int level = m.group(2).length();
            String indent = m.group(1);
            String content = m.group(3);
            int newLevel = level + delta;
            if (newLevel > 6) return line;
            if (newLevel < 1) {
                // H1 back to plain text; an empty heading becomes an empty line
                return content == null ? "" : indent + content;
            }
            return indent + "#".repeat(newLevel) + (content == null ? "" : line.substring(m.end(2)));
        }
        if (delta > 0 && !line.isBlank() && !NOT_PLAIN.matcher(line).find()) {
            return "# " + line;
        }
        return line;
    }
}
