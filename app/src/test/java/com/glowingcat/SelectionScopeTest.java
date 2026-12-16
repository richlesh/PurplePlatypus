package com.glowingcat;

import static org.junit.Assert.*;

import java.util.concurrent.atomic.AtomicInteger;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.junit.Test;

/** Improve Writing on a selection sends only the selection and replaces only the selection. */
public class SelectionScopeTest {

    private static final String DOC = "# Title\n\nFirst paragraph.\n\nTHIS has teh typo.\n\nLast paragraph.\n";
    private static final String SEL = "THIS has teh typo.";

    private final AtomicInteger mismatches = new AtomicInteger();

    private RSyntaxTextArea area(String text) {
        RSyntaxTextArea a = new RSyntaxTextArea();
        a.setText(text);
        return a;
    }

    /** Applies a rewrite the way the chat panel does: on the event thread. */
    private static void rewrite(SelectionScope scope, String text) {
        try {
            javax.swing.SwingUtilities.invokeAndWait(() -> scope.setText(text));
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private SelectionScope scope(RSyntaxTextArea a, String selected, int start) {
        return new SelectionScope(a, "/tmp/doc.md", selected, start, mismatches::incrementAndGet);
    }

    @Test
    public void theAiSeesOnlyTheSelection() {
        SelectionScope s = scope(area(DOC), SEL, DOC.indexOf(SEL));
        assertEquals(SEL, s.getText());
        assertEquals(SEL, s.getContextText());
        assertEquals("/tmp/doc.md", s.getFilepath());
    }

    @Test
    public void rewriteReplacesOnlyTheSelectionAndSelectsIt() {
        RSyntaxTextArea a = area(DOC);
        rewrite(scope(a, SEL, DOC.indexOf(SEL)), "THIS has the typo.");
        assertEquals(DOC.replace(SEL, "THIS has the typo."), a.getText());
        assertEquals("THIS has the typo.", a.getSelectedText());
        assertEquals(0, mismatches.get());
    }

    @Test
    public void oneUndoRestoresTheOriginal() {
        RSyntaxTextArea a = area(DOC);
        a.discardAllEdits();
        rewrite(scope(a, SEL, DOC.indexOf(SEL)), "Something quite different, and longer.");
        assertNotEquals(DOC, a.getText());
        a.undoLastAction();
        assertEquals(DOC, a.getText());
    }

    @Test
    public void textThatMovedIsFoundAgain() {
        RSyntaxTextArea a = area(DOC);
        int oldStart = DOC.indexOf(SEL);
        a.insert("A new first line.\n", 0);
        rewrite(scope(a, SEL, oldStart), "fixed");
        assertEquals("A new first line.\n" + DOC.replace(SEL, "fixed"), a.getText());
        assertEquals(0, mismatches.get());
    }

    @Test
    public void changedOrAmbiguousTextIsNotReplaced() {
        RSyntaxTextArea changed = area(DOC.replace("teh", "the"));
        rewrite(scope(changed, SEL, DOC.indexOf(SEL)), "fixed");
        assertEquals(DOC.replace("teh", "the"), changed.getText());
        assertEquals(1, mismatches.get());

        RSyntaxTextArea twice = area(DOC + "\n" + SEL + "\n");
        rewrite(scope(twice, SEL, 3), "fixed");   // start no longer matches, and the text is in two places
        assertEquals(DOC + "\n" + SEL + "\n", twice.getText());
        assertEquals(2, mismatches.get());
    }

    @Test
    public void trailingLineBreakIsKept() {
        assertEquals("fixed\n", SelectionScope.keepEnding("old\n", "fixed"));
        assertEquals("fixed", SelectionScope.keepEnding("old", "fixed\n"));
        assertEquals("fixed", SelectionScope.keepEnding("old", "fixed\n\n"));
        assertEquals("fixed\n", SelectionScope.keepEnding("old\n", "fixed\n"));

        RSyntaxTextArea a = area("one\ntwo\nthree\n");
        rewrite(scope(a, "two\n", 4), "2");
        assertEquals("one\n2\nthree\n", a.getText());
    }
}
