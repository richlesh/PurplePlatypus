/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.spellcheck;

import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;

import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.Highlighter;
import javax.swing.text.JTextComponent;
import javax.swing.text.Position;
import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Draws squiggly underlines on the editor: red for misspelled words and blue for
 * grammar/style issues.
 * <p>
 * All errors are drawn by one highlight whose painter draws only the errors on the visible
 * lines. Swing's highlighter repaints every highlight on every repaint, visible or not, so one
 * highlight per error made scrolling a long document slow. Each error keeps its place through
 * edits with a pair of {@link Position}s, as highlights do.
 */
public class SpellCheckHighlighter {

    private static final Color SPELLING_COLOR = new Color(255, 0, 0, 180);
    private static final Color GRAMMAR_COLOR = new Color(0, 100, 220, 190);

    /** An error and where it is now in the document. */
    private record Mark(Position start, Position end, SpellCheckService.SpellError error) {
        int startOffset() { return start.getOffset(); }
        int endOffset() { return end.getOffset(); }

        /** The error with its current offsets. */
        SpellCheckService.SpellError current() {
            return new SpellCheckService.SpellError(startOffset(), endOffset(), error.message(),
                    error.suggestions(), error.type());
        }
    }

    private final RSyntaxTextArea textArea;
    /** Sorted by position; edits move positions but never reorder them. */
    private List<Mark> marks = Collections.emptyList();
    /** Length of the longest error when the marks were set, for searching by offset. */
    private int longest = 0;
    private Object highlightTag;

    public SpellCheckHighlighter(RSyntaxTextArea textArea) {
        this.textArea = textArea;
    }

    /**
     * Shows the given errors, replacing all current ones. Errors inside skip regions are dropped.
     *
     * @param errors      errors found in the text, with offsets into the current document
     * @param skipRegions regions of text to ignore (code blocks, URLs, etc.)
     */
    public void applyHighlights(List<SpellCheckService.SpellError> errors, List<int[]> skipRegions) {
        applyHighlights(errors, skipRegions, null);
    }

    /**
     * Shows the given errors in the given ranges of the document and keeps the current errors
     * elsewhere, so part of a long document can be updated before the rest has been checked.
     *
     * @param ranges sorted, non-overlapping [start, end) ranges the errors cover, or null for the
     *               whole document
     */
    void applyHighlights(List<SpellCheckService.SpellError> errors, List<int[]> skipRegions, List<int[]> ranges) {
        Document doc = textArea.getDocument();
        int length = doc.getLength();
        List<Mark> next = new ArrayList<>();
        if (ranges != null) {
            for (Mark m : marks) {
                if (!inRanges(m.startOffset(), m.endOffset(), ranges)) next.add(m);
            }
        }
        for (SpellCheckService.SpellError e : errors) {
            if (e.endOffset() <= e.startOffset() || e.endOffset() > length) continue;
            if (isInSkipRegion(e.startOffset(), e.endOffset(), skipRegions)) continue;
            try {
                next.add(new Mark(doc.createPosition(e.startOffset()), doc.createPosition(e.endOffset()), e));
            } catch (BadLocationException ex) {
                // out of range: skip
            }
        }
        next.sort((a, b) -> Integer.compare(a.startOffset(), b.startOffset()));
        int max = 0;
        for (Mark m : next) max = Math.max(max, m.endOffset() - m.startOffset());
        longest = max;
        marks = next;
        install();
        textArea.repaint();
    }

    /** Removes all spell-check underlines from the editor. */
    public void clearHighlights() {
        marks = Collections.emptyList();
        longest = 0;
        if (highlightTag != null) {
            textArea.getHighlighter().removeHighlight(highlightTag);
            highlightTag = null;
        }
        textArea.repaint();
    }

    /**
     * Returns the spell error at the given document offset, with its current offsets, or null
     * if there is none.
     */
    public SpellCheckService.SpellError getErrorAtOffset(int offset) {
        List<Mark> list = marks;
        for (int i = firstEndingAtOrAfter(list, offset); i < list.size(); i++) {
            Mark m = list.get(i);
            if (m.startOffset() > offset) break;
            if (offset <= m.endOffset() && m.endOffset() > m.startOffset()) return m.current();
        }
        return null;
    }

    /** Returns the errors currently shown, with their current offsets. */
    public List<SpellCheckService.SpellError> getCurrentErrors() {
        List<SpellCheckService.SpellError> out = new ArrayList<>(marks.size());
        for (Mark m : marks) out.add(m.current());
        return Collections.unmodifiableList(out);
    }

    /** Adds the single highlight that draws all the errors, if it isn't there. */
    private void install() {
        if (highlightTag != null) return;
        try {
            highlightTag = textArea.getHighlighter().addHighlight(0, 0, new Painter());
        } catch (BadLocationException ex) {
            // offset 0 is always valid
        }
    }

    /** Index of the first mark that may end at or after {@code offset} (marks are sorted by start). */
    private int firstEndingAtOrAfter(List<Mark> list, int offset) {
        // No mark is longer than the longest one (plus a margin for typing inside it)
        int lo = 0, hi = list.size();
        int target = offset - longest - 64;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (list.get(mid).startOffset() < target) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    private static boolean inRanges(int start, int end, List<int[]> ranges) {
        for (int[] r : ranges) {
            if (start < r[1] && end > r[0]) return true;
            if (r[0] >= end) break;
        }
        return false;
    }

    private static boolean isInSkipRegion(int start, int end, List<int[]> skipRegions) {
        for (int[] region : skipRegions) {
            if (start < region[1] && end > region[0]) return true;
        }
        return false;
    }

    /** Draws the squiggles of the errors on the lines being painted. */
    private final class Painter implements Highlighter.HighlightPainter {

        private static final int WAVE_HEIGHT = 2;
        private static final int WAVE_WIDTH = 4;

        @Override
        public void paint(Graphics g, int offs0, int offs1, Shape bounds, JTextComponent c) {
            List<Mark> list = marks;
            if (list.isEmpty()) return;
            Rectangle clip = g.getClipBounds();
            if (clip == null) clip = c.getVisibleRect();
            int from = c.viewToModel2D(new Point(0, clip.y));
            int to = c.viewToModel2D(new Point(c.getWidth(), clip.y + clip.height));
            if (from < 0 || to < 0) return;

            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setStroke(new BasicStroke(1.0f));
                var folds = textArea.getFoldManager();
                boolean folding = folds.isCodeFoldingSupportedAndEnabled();
                var root = c.getDocument().getDefaultRootElement();
                for (int i = firstEndingAtOrAfter(list, from); i < list.size(); i++) {
                    Mark m = list.get(i);
                    int s = m.startOffset(), e = m.endOffset();
                    if (s > to) break;
                    if (e <= s || e < from) continue;
                    if (folding && folds.isLineHidden(root.getElementIndex(s))) continue;
                    g2.setColor(m.error().isGrammar() ? GRAMMAR_COLOR : SPELLING_COLOR);
                    drawUnderline(g2, c, s, e);
                }
            } finally {
                g2.dispose();
            }
        }

        private void drawUnderline(Graphics2D g2, JTextComponent c, int s, int e) {
            try {
                Rectangle2D a = c.modelToView2D(s);
                Rectangle2D b = c.modelToView2D(e);
                if (a == null || b == null) return;
                Rectangle r0 = a.getBounds(), r1 = b.getBounds();
                if (r0.y == r1.y) {
                    drawWave(g2, r0.x, r1.x + r1.width, r0.y + r0.height - 1);
                } else {
                    // The error wraps onto more lines: underline each part
                    int textWidth = c.getWidth();
                    drawWave(g2, r0.x, textWidth, r0.y + r0.height - 1);
                    drawWave(g2, 0, r1.x + r1.width, r1.y + r1.height - 1);
                    int lineHeight = Math.max(1, r0.height);
                    for (int y = r0.y + lineHeight; y < r1.y; y += lineHeight) {
                        drawWave(g2, 0, textWidth, y + lineHeight - 1);
                    }
                }
            } catch (BadLocationException ex) {
                // the text changed: it is repainted again shortly
            }
        }

        private void drawWave(Graphics2D g2, int x1, int x2, int y) {
            int x = x1;
            while (x < x2) {
                int nextX = Math.min(x + WAVE_WIDTH, x2);
                int midX = Math.min(x + WAVE_WIDTH / 2, x2);
                g2.drawLine(x, y, midX, y - WAVE_HEIGHT);
                g2.drawLine(midX, y - WAVE_HEIGHT, nextX, y);
                x = nextX;
            }
        }
    }
}
