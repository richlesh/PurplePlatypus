/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import javax.swing.text.JTextComponent;
import javax.swing.undo.UndoManager;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Moving a section of a Markdown document (a heading with everything up to the next heading of
 * the same or a higher level) to another place in the heading tree, for dragging in the outline.
 * <p>
 * The moved section's headings are promoted or demoted so it sits at the level of its new
 * neighbours: dropped between two H2s it becomes an H2 (and an H3 inside it an H3 or lower, by
 * the same amount); dropped inside an H2 that has no other subsection it becomes an H3. A move
 * that would take a heading past H6 or above H1 is refused.
 */
final class OutlineSections {

    private OutlineSections() {}

    /** The document after the move, and the line the moved heading is now on. */
    record Move(String text, int headingLine) {}

    private static final Pattern HEADING = Pattern.compile("^( {0,3})(#{1,6})([ \\t]|$)(.*)$");
    private static final Pattern FENCE = Pattern.compile("^ {0,3}(`{3,}|~{3,})(.*)$");

    /**
     * Moves the section whose heading is on line {@code srcLine} to become child number
     * {@code childIndex} of the heading on line {@code parentLine} (-1 for the top level).
     * {@code childIndex} counts the parent's children as they are now, including the moved one.
     *
     * @return the new text, or null if the move is not allowed or would change nothing
     */
    static Move move(String text, int srcLine, int parentLine, int childIndex) {
        OutlineParser.Heading root = OutlineParser.parse(text);
        OutlineParser.Heading src = null, parent = parentLine < 0 ? root : null;
        for (OutlineParser.Heading h : OutlineParser.flatten(root)) {
            if (h.line == srcLine) src = h;
            if (h.line == parentLine) parent = h;
        }
        if (src == null || parent == null || src.contains(parent)) return null;

        List<OutlineParser.Heading> siblings = parent.children;
        childIndex = Math.max(0, Math.min(childIndex, siblings.size()));
        int dest = childIndex < siblings.size() ? siblings.get(childIndex).line : parent.endLine;

        // The level of the neighbours it will sit among
        List<OutlineParser.Heading> others = new ArrayList<>(siblings);
        int srcPos = others.indexOf(src);
        if (srcPos >= 0) {
            others.remove(srcPos);
            if (srcPos < childIndex) childIndex--;
        }
        int targetLevel;
        if (others.isEmpty()) {
            targetLevel = parent.isRoot() ? src.level : parent.level + 1;
        } else {
            targetLevel = others.get(childIndex < others.size() ? childIndex : childIndex - 1).level;
        }
        int delta = targetLevel - src.level;
        boolean inPlace = dest >= src.line && dest <= src.endLine;
        if (inPlace && delta == 0) return null;

        List<String> lines = OutlineParser.lines(text);
        List<String> block = new ArrayList<>(lines.subList(src.line, src.endLine));
        if (delta != 0 && !shiftHeadings(block, delta)) return null;

        int blockLen = block.size();
        List<String> rest = new ArrayList<>(lines.subList(0, src.line));
        rest.addAll(lines.subList(src.endLine, lines.size()));
        int at = dest <= src.line ? dest : dest - blockLen;

        // Keep sections separated by a blank line
        int headingOffset = 0;
        if (!inPlace) {
            if (at > 0 && !rest.get(at - 1).isBlank()) {
                block.add(0, "");
                headingOffset = 1;
            }
            if (at < rest.size() && !block.get(block.size() - 1).isBlank()) block.add("");
        }
        rest.addAll(at, block);
        // A document that didn't end with a blank line doesn't now, whichever section moved last
        boolean endedBlank = !lines.isEmpty() && lines.get(lines.size() - 1).isBlank();
        while (!endedBlank && !rest.isEmpty() && rest.get(rest.size() - 1).isBlank()) {
            rest.remove(rest.size() - 1);
        }

        String out = String.join("\n", rest);
        if (text.endsWith("\n")) out += "\n";
        return new Move(out, at + headingOffset);
    }

    /** Adds {@code delta} to the level of every heading in the lines (outside code fences). */
    private static boolean shiftHeadings(List<String> block, int delta) {
        char fenceChar = 0;
        int fenceLen = 0;
        for (int i = 0; i < block.size(); i++) {
            String line = block.get(i);
            Matcher f = FENCE.matcher(line);
            if (f.matches()) {
                String marker = f.group(1);
                if (fenceChar == 0) {
                    fenceChar = marker.charAt(0);
                    fenceLen = marker.length();
                } else if (marker.charAt(0) == fenceChar && marker.length() >= fenceLen && f.group(2).isBlank()) {
                    fenceChar = 0;
                }
                continue;
            }
            if (fenceChar != 0) continue;
            Matcher h = HEADING.matcher(line);
            if (!h.matches()) continue;
            int level = h.group(2).length() + delta;
            if (level < 1 || level > 6) return false;
            block.set(i, h.group(1) + "#".repeat(level) + line.substring(h.end(2)));
        }
        return true;
    }

    /**
     * Replaces the editor's text with {@code newText} as one undoable edit, touching only the
     * part that differs so the caret and scroll position stay put.
     */
    static void replaceText(JTextComponent editor, UndoManager undoManager, String oldText, String newText) {
        int max = Math.min(oldText.length(), newText.length());
        int p = 0;
        while (p < max && oldText.charAt(p) == newText.charAt(p)) p++;
        int s = 0;
        while (s < max - p && oldText.charAt(oldText.length() - 1 - s) == newText.charAt(newText.length() - 1 - s)) s++;
        WikiLinkExpander.replaceAsOneEdit(editor, undoManager, p, oldText.length() - s,
                newText.substring(p, newText.length() - s));
    }
}
