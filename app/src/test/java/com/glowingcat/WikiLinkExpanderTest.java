package com.glowingcat;

import static org.junit.Assert.*;

import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.undo.UndoManager;
import org.junit.Test;

public class WikiLinkExpanderTest {

    private static String expand(String text) {
        WikiLinkExpander.Expansion x = WikiLinkExpander.expansionAt(text, text.length());
        return x == null ? null : text.substring(0, x.start()) + x.markdown() + text.substring(x.end());
    }

    @Test
    public void simpleTitles() {
        assertEquals("See [Unix](https://en.wikipedia.org/wiki/Unix)", expand("See <<Unix>>"));
        assertEquals("[Forrest Gump](https://en.wikipedia.org/wiki/Forrest_Gump)", expand("<<Forrest Gump>>"));
    }

    @Test
    public void urlCharacters() {
        assertEquals("[Mercury (planet)](https://en.wikipedia.org/wiki/Mercury_(planet))",
                expand("<<Mercury (planet)>>"));
        assertEquals("[Smiley :)](https://en.wikipedia.org/wiki/Smiley_:%29)", expand("<<Smiley :)>>"));
        assertEquals("[Who?](https://en.wikipedia.org/wiki/Who%3F)", expand("<<Who?>>"));
        assertEquals("[Unix#History](https://en.wikipedia.org/wiki/Unix#History)", expand("<<Unix#History>>"));
        assertEquals("[Zürich](https://en.wikipedia.org/wiki/Zürich)", expand("<<Zürich>>"));
        assertEquals("[C\\[1\\]](https://en.wikipedia.org/wiki/C[1])", expand("<<C[1]>>"));
    }

    @Test
    public void notATitle() {
        assertNull(expand("a << b >>"));
        assertNull(expand("<< Unix>>"));
        assertNull(expand("<<>>"));
        assertNull(expand("\\<<Unix>>"));
        assertNull(expand("<<<Unix>>"));
        assertNull(expand("<<Unix>> trailing"));
        assertNull(expand("<<" + "x".repeat(WikiLinkExpander.MAX_TITLE + 1) + ">>"));
    }

    @Test
    public void codeIsLeftAlone() {
        assertNull(expand("run `cat <<EOF>>"));
        assertNotNull(expand("`code` then <<Unix>>"));
        assertNull(expand("```\ncat <<END>>"));
        assertNull(expand("~~~~\n```\n<<Unix>>"));
        assertNotNull(expand("```\ncode\n```\n<<Unix>>"));
    }

    @Test
    public void selectionLinks() {
        assertEquals("[Unix](https://en.wikipedia.org/wiki/Unix)", WikiLinkExpander.linkForSelection("Unix"));
        assertEquals(" [Forrest Gump](https://en.wikipedia.org/wiki/Forrest_Gump) ",
                WikiLinkExpander.linkForSelection(" Forrest Gump "));
        assertNull(WikiLinkExpander.linkForSelection("   "));
        assertNull(WikiLinkExpander.linkForSelection("two\nlines"));
        assertNull(WikiLinkExpander.linkForSelection("a <b>"));
        assertNull(WikiLinkExpander.linkForSelection("x".repeat(WikiLinkExpander.MAX_TITLE + 1)));
    }

    @Test
    public void convertSelectionIsOneUndo() throws Exception {
        JTextArea area = new JTextArea("I like Forrest Gump a lot");
        UndoManager undo = new UndoManager();
        SwingUtilities.invokeAndWait(() -> {
            area.getDocument().addUndoableEditListener(undo);
            area.select(7, 19);
            assertTrue(WikiLinkExpander.convertSelection(area, undo));
        });
        assertEquals("I like [Forrest Gump](https://en.wikipedia.org/wiki/Forrest_Gump) a lot", area.getText());
        SwingUtilities.invokeAndWait(undo::undo);
        assertEquals("I like Forrest Gump a lot", area.getText());
        assertFalse(undo.canUndo());
    }

    @Test
    public void typingExpandsAndOneUndoRestores() throws Exception {
        JTextArea area = new JTextArea();
        UndoManager undo = new UndoManager();
        SwingUtilities.invokeAndWait(() -> {
            area.getDocument().addUndoableEditListener(undo);
            WikiLinkExpander.install(area, undo);
            for (char c : "Hi <<Unix>>".toCharArray()) {
                area.replaceSelection(String.valueOf(c));
            }
        });
        SwingUtilities.invokeAndWait(() -> {}); // let the queued expansion run
        assertEquals("Hi [Unix](https://en.wikipedia.org/wiki/Unix)", area.getText());
        assertEquals(area.getText().length(), area.getCaretPosition());
        SwingUtilities.invokeAndWait(undo::undo);
        assertEquals("Hi <<Unix>>", area.getText());
    }

    @Test
    public void pastedTextIsNotExpanded() throws Exception {
        JTextArea area = new JTextArea();
        UndoManager undo = new UndoManager();
        SwingUtilities.invokeAndWait(() -> {
            WikiLinkExpander.install(area, undo);
            area.replaceSelection("Hi <<Unix>>");
        });
        SwingUtilities.invokeAndWait(() -> {});
        assertEquals("Hi <<Unix>>", area.getText());
    }
}
