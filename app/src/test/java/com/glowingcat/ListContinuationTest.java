package com.glowingcat;

import static org.junit.Assert.*;

import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.undo.UndoManager;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.junit.Test;

public class ListContinuationTest {

    /** Return with the caret at the marker "|" in the text; returns the result with "|" at the new caret. */
    private static String ret(String withCaret) {
        int caret = withCaret.indexOf('|');
        String text = withCaret.replace("|", "");
        ListContinuation.Result r = ListContinuation.onReturn(text, caret);
        if (r == null) return null;
        return r.text().substring(0, r.caret()) + "|" + r.text().substring(r.caret());
    }

    @Test
    public void bulletsContinueWithTheSameMarker() {
        assertEquals("- item\n- |", ret("- item|"));
        assertEquals("* item\n* |", ret("* item|"));
        assertEquals("+ item\n+ |", ret("+ item|"));
        assertEquals("a\n\n- one\n- |\nb", ret("a\n\n- one|\nb"));
    }

    @Test
    public void nestedItemsKeepTheirIndent() {
        assertEquals("- a\n    - b\n    - |", ret("- a\n    - b|"));
        assertEquals("\t- b\n\t- |", ret("\t- b|"));
    }

    @Test
    public void tasksContinueUnchecked() {
        assertEquals("- [ ] write\n- [ ] |", ret("- [ ] write|"));
        assertEquals("- [x] done\n- [ ] |", ret("- [x] done|"));
    }

    @Test
    public void orderedListsCountUp() {
        assertEquals("1. a\n2. |", ret("1. a|"));
        assertEquals("9. a\n10. |", ret("9. a|"));
        assertEquals("1) a\n2) |", ret("1) a|"));
    }

    @Test
    public void insertingInTheMiddleRenumbersTheRest() {
        assertEquals("1. a\n2. |\n3. b\n4. c\n\nafter", ret("1. a|\n2. b\n3. c\n\nafter"));
    }

    @Test
    public void renumberingSkipsNestedItemsAndStopsAtTheListEnd() {
        assertEquals("1. a\n2. |\n3. b\n    1. nested\n4. c\ntext\n5. other",
                ret("1. a|\n2. b\n    1. nested\n3. c\ntext\n5. other"));
    }

    @Test
    public void listsNumberedWithTheSameNumberStayThatWay() {
        assertEquals("1. a\n1. |\n1. b\n1. c", ret("1. a|\n1. b\n1. c"));
    }

    @Test
    public void returnOnAnEmptyItemEndsTheList() {
        assertEquals("- a\n|", ret("- a\n- |"));
        assertEquals("1. a\n|", ret("1. a\n2. |"));
        assertEquals("- [ ] a\n|", ret("- [ ] a\n- [ ] |"));
        assertEquals("- a\n|\nb", ret("- a\n    - |\nb"));
    }

    @Test
    public void returnInTheMiddleSplitsTheItem() {
        assertEquals("- hello\n- |world", ret("- hello|world"));
        assertEquals("1. hello\n2. |world", ret("1. hello| world"));
    }

    @Test
    public void notAListItemOrNotWhereItApplies() {
        assertNull(ret("plain text|"));
        assertNull(ret("**bold** text|"));
        assertNull(ret("---|"));
        assertNull(ret("|- item"));
        assertNull(ret("-| item"));
        assertNull(ret("```\n- code|\n```"));
        assertNotNull(ret("```\ncode\n```\n- item|"));
    }

    @Test
    public void worksInTheEditorAsOneUndoStep() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            RSyntaxTextArea area = new RSyntaxTextArea();
            UndoManager undo = new UndoManager();
            area.getDocument().addUndoableEditListener(undo);
            area.setText("1. a\n2. b\n3. c");
            undo.discardAllEdits();
            ListContinuation.install(area, undo);
            area.setCaretPosition(4); // end of "1. a"
            Object key = area.getInputMap().get(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0));
            area.getActionMap().get(key).actionPerformed(new ActionEvent(area, 0, ""));
            assertEquals("1. a\n2. \n3. b\n4. c", area.getText());
            assertEquals(8, area.getCaretPosition());
            undo.undo();
            assertEquals("1. a\n2. b\n3. c", area.getText());
            assertFalse(undo.canUndo());

            // Not a list item: the editor's own line break
            area.setText("plain");
            area.setCaretPosition(5);
            area.getActionMap().get(key).actionPerformed(new ActionEvent(area, 0, ""));
            assertEquals("plain\n", area.getText());
        });
    }
}
