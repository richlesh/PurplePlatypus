package com.glowingcat;

import static org.junit.Assert.*;

import org.junit.Test;

/** Toggle behavior of the Markdown menu's Bold, Italic, inline wrap, and Block Quote commands. */
public class MarkdownToggleTest {

    /** Applies an edit and returns the new text with the selection marked as [ and ]. */
    private static String apply(String text, MarkdownToggle.Edit e) {
        String out = text.substring(0, e.start()) + e.replacement() + text.substring(e.end());
        return out.substring(0, e.selStart()) + "[" + out.substring(e.selStart(), e.selEnd()) + "]"
                + out.substring(e.selEnd());
    }

    /** Text with the selection written as [ and ]; returns the result in the same form. */
    private static String emph(String marked, int bit) {
        int s = marked.indexOf('['), e = marked.indexOf(']') - 1;
        String text = marked.replace("[", "").replace("]", "");
        return apply(text, MarkdownToggle.toggleEmphasis(text, s, e, bit));
    }

    private static String wrap(String marked, String p, String q) {
        int s = marked.indexOf('['), e = marked.indexOf(']') - 1;
        String text = marked.replace("[", "").replace("]", "");
        return apply(text, MarkdownToggle.toggleWrap(text, s, e, p, q));
    }

    private static String quote(String text, int s, int e) {
        MarkdownToggle.Edit ed = MarkdownToggle.toggleBlockQuote(text, s, e);
        return text.substring(0, ed.start()) + ed.replacement() + text.substring(ed.end());
    }

    @Test
    public void boldAddsAndRemoves() {
        assertEquals("a [**word**] b", emph("a [word] b", MarkdownToggle.BOLD));
        assertEquals("a [word] b", emph("a [**word**] b", MarkdownToggle.BOLD));
        // Markers just outside the selection
        assertEquals("a [word] b", emph("a **[word]** b", MarkdownToggle.BOLD));
    }

    @Test
    public void italicAddsAndRemoves() {
        assertEquals("[*word*]", emph("[word]", MarkdownToggle.ITALIC));
        assertEquals("[word]", emph("[*word*]", MarkdownToggle.ITALIC));
        assertEquals("[word]", emph("*[word]*", MarkdownToggle.ITALIC));
    }

    @Test
    public void boldAndItalicCombine() {
        assertEquals("[***word***]", emph("[**word**]", MarkdownToggle.ITALIC));
        assertEquals("[***word***]", emph("[*word*]", MarkdownToggle.BOLD));
        assertEquals("[*word*]", emph("[***word***]", MarkdownToggle.BOLD));
        assertEquals("[**word**]", emph("[***word***]", MarkdownToggle.ITALIC));
        assertEquals("[**word**]", emph("*[**word**]*", MarkdownToggle.ITALIC));
    }

    @Test
    public void underscoreEmphasisIsRecognized() {
        assertEquals("[word]", emph("[__word__]", MarkdownToggle.BOLD));
        assertEquals("[word]", emph("_[word]_", MarkdownToggle.ITALIC));
    }

    @Test
    public void inlineCodeAndOtherWrapsToggle() {
        assertEquals("[`x`]", wrap("[x]", "`", "`"));
        assertEquals("[x]", wrap("[`x`]", "`", "`"));
        assertEquals("[x]", wrap("`[x]`", "`", "`"));
        assertEquals("[x]", wrap("[~~x~~]", "~~", "~~"));
        assertEquals("[x]", wrap("<sup>[x]</sup>", "<sup>", "</sup>"));
        assertEquals("[<sub>x</sub>]", wrap("[x]", "<sub>", "</sub>"));
    }

    @Test
    public void emptySelectionDoesNothing() {
        assertNull(MarkdownToggle.toggleEmphasis("abc", 1, 1, MarkdownToggle.BOLD));
        assertNull(MarkdownToggle.toggleWrap("abc", 1, 1, "`", "`"));
    }

    @Test
    public void blockQuoteToggles() {
        String text = "before\none\n\ntwo\nafter";
        int s = text.indexOf("one"), e = text.indexOf("two") + 3;
        String quoted = quote(text, s, e);
        assertEquals("before\n> one\n> \n> two\nafter", quoted);
        int qs = quoted.indexOf("> one"), qe = quoted.indexOf("two") + 3;
        assertEquals(text, quote(quoted, qs, qe));
    }

    @Test
    public void blockQuoteRemovesOneLevelAndHandlesBareMarkers() {
        assertEquals("> a\nb", quote("> > a\n>b", 0, 8));
        assertEquals("a\n\nb", quote("> a\n>\n> b", 0, 9));
    }

    @Test
    public void blockQuoteMixedLinesAreQuoted() {
        assertEquals("> > a\n> b", quote("> a\nb", 0, 5));
    }

    @Test
    public void blockQuoteIgnoresLineAfterTrailingNewline() {
        assertEquals("> a\nb", quote("a\nb", 0, 2));
    }
}
