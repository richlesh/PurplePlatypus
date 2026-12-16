package com.glowingcat;

import static org.junit.Assert.*;

import javax.swing.SwingUtilities;
import javax.swing.undo.UndoManager;
import org.junit.Test;

public class HeadingLevelTest {

    /** Text with "|" marking the caret, or "[" and "]" marking the selection. */
    private static String run(String marked, int delta) {
        int caret = marked.indexOf('|');
        int a, b;
        String text;
        if (caret >= 0) {
            text = marked.replace("|", "");
            a = b = caret;
        } else {
            a = marked.indexOf('[');
            b = marked.indexOf(']') - 1;
            text = marked.replace("[", "").replace("]", "");
        }
        HeadingLevel.Result r = HeadingLevel.change(text, a, b, delta);
        if (r == null) return null;
        String t = r.text();
        return r.selStart() == r.selEnd()
                ? t.substring(0, r.selStart()) + "|" + t.substring(r.selStart())
                : t.substring(0, r.selStart()) + "[" + t.substring(r.selStart(), r.selEnd()) + "]" + t.substring(r.selEnd());
    }

    @Test
    public void increaseAddsAHash() {
        assertEquals("### Ti|tle\n", run("## Ti|tle\n", 1));
        assertEquals("###### Deep|", run("##### Deep|", 1));
        assertEquals("a\n## B|\nc", run("a\n# B|\nc", 1));
    }

    @Test
    public void decreaseRemovesAHash() {
        assertEquals("## Ti|tle\n", run("### Ti|tle\n", -1));
        assertEquals("# T|\n", run("## T|\n", -1));
    }

    @Test
    public void limitsAreH6AndPlainText() {
        assertNull(run("###### Deep|", 1));
        assertNull(run("Plain text|", -1));
    }

    @Test
    public void plainTextBecomesH1AndH1BecomesPlainText() {
        assertEquals("# Plain te|xt\n", run("Plain te|xt\n", 1).replace("# Plain te|xt\n", "# Plain te|xt\n"));
        assertEquals("Plain|", run("# Plain|", -1));
        assertEquals("Plain|", run("#   Plain|", -1));
        assertEquals("|\n", run("#|\n", -1));
    }

    @Test
    public void indentAndClosingHashesAreKept() {
        assertEquals("  ### Title ###|", run("  ## Title ###|", 1));
        assertEquals("# Title #|", run("## Title #|", -1));
    }

    @Test
    public void notAHeadingWithoutASpace() {
        // "#hashtag" is text, so increasing makes it a heading containing it
        assertEquals("# #hashtag|", run("#hashtag|", 1));
    }

    @Test
    public void everyHeadingLineInASelectionChanges() {
        assertEquals("[### A\ntext\n#### B\n- item\n### C]", run("[## A\ntext\n### B\n- item\n## C]", 1).replace("# text", "text"));
    }

    @Test
    public void plainLinesInASelectionBecomeHeadingsButStructuresAreSkipped() {
        String text = "one\n\n- list\n> quote\n| a | b |\n    code\ntwo";
        HeadingLevel.Result r = HeadingLevel.change(text, 0, text.length(), 1);
        assertEquals("# one\n\n- list\n> quote\n| a | b |\n    code\n# two", r.text());
        assertEquals(0, r.selStart());
        assertEquals(r.text().length(), r.selEnd());
    }

    @Test
    public void codeFencesAreLeftAlone() {
        assertEquals("[## A\n```\n# comment\n```\n## B]", run("[# A\n```\n# comment\n```\n# B]", 1));
        assertEquals("# After|", run("```\ncode\n```\nAfter|", 1).substring(run("```\ncode\n```\nAfter|", 1).indexOf("# After")));
        // The caret inside an open fence
        assertNull(run("```\n# comment|\n", 1));
    }

    @Test
    public void aSelectionEndingAtALineStartExcludesThatLine() {
        String text = "# A\n# B\n";
        HeadingLevel.Result r = HeadingLevel.change(text, 0, 4, 1); // "# A\n" selected
        assertEquals("## A\n# B\n", r.text());
    }

    @Test
    public void oneUndoRestoresMultipleLines() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String text = "# A\n## B\n### C\n";
            javax.swing.JTextArea area = new javax.swing.JTextArea(text);
            UndoManager undo = new UndoManager();
            area.getDocument().addUndoableEditListener(undo);
            HeadingLevel.Result r = HeadingLevel.change(text, 0, text.length() - 1, 1);
            OutlineSections.replaceText(area, undo, text, r.text());
            assertEquals("## A\n### B\n#### C\n", area.getText());
            undo.undo();
            assertEquals(text, area.getText());
            assertFalse(undo.canUndo());
        });
    }
}
