package com.glowingcat;

import static org.junit.Assert.*;

import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.Test;

public class RichPasteTest {

    private static String md(String html) {
        return RichPaste.toMarkdown(html, null);
    }

    @Test
    public void webPageFormatting() {
        assertEquals("## Title\n\nSome **bold** and *italic* with a [link](https://x.org/a?b=1).\n\n- one\n- two `x`\n\n> quote",
                md("<h2>Title</h2><p>Some <b>bold</b> and <i>italic</i> with a <a href=\"https://x.org/a?b=1\">link</a>.</p>"
                        + "<ul><li>one</li><li>two <code>x</code></li></ul><blockquote>quote</blockquote>"));
    }

    @Test
    public void tableBecomesPipeTable() {
        assertEquals("| A | B |\n|---|---|\n| 1 | 2 |",
                md("<table><tr><th>A</th><th>B</th></tr><tr><td>1</td><td>2</td></tr></table>"));
    }

    @Test
    public void tableWithoutHeaderRowGetsOne() {
        assertEquals("| Name | Qty |\n|------|-----|\n| Pen  | 3   |",
                md("<table><tbody><tr><td><p><span>Name</span></p></td><td><p><span>Qty</span></p></td></tr>"
                        + "<tr><td><p><span>Pen</span></p></td><td><p><span>3</span></p></td></tr></tbody></table>"));
    }

    @Test
    public void googleDocsBoldWrapperAndStyledSpans() {
        String html = "<meta charset='utf-8'><b style=\"font-weight:normal;\" id=\"docs-internal-guid-1\">"
                + "<h1><span style=\"font-weight:700\">Heading</span></h1>"
                + "<p><span style=\"font-weight:400\">Normal </span><span style=\"font-weight:700\">bold</span>"
                + "<span> </span><span style=\"font-style:italic\">ital</span>"
                + "<span style=\"text-decoration:line-through\"> gone</span></p>"
                + "<ul><li><p><span>first</span></p></li><li><p><span>second</span></p></li></ul></b>";
        assertEquals("# Heading\n\nNormal **bold** *ital* ~~gone~~\n\n- first\n- second", md(html));
    }

    @Test
    public void wordParagraphsListsAndNesting() {
        String html = "<html xmlns:o=\"urn:schemas-microsoft-com:office:office\"><head><style>p{margin:0}</style></head><body>"
                + "<!--StartFragment--><h1>Report<o:p></o:p></h1><p class=MsoNormal>Plain <b>bold</b>&nbsp;text<o:p></o:p></p>"
                + "<p class=MsoListParagraphCxSpFirst style='mso-list:l0 level1 lfo1'><![if !supportLists]>"
                + "<span><span style='mso-list:Ignore'>\u00b7<span>&nbsp;&nbsp;&nbsp;</span></span></span><![endif]>Apple<o:p></o:p></p>"
                + "<p class=MsoListParagraphCxSpMiddle style='mso-list:l0 level2 lfo1'><span><span style='mso-list:Ignore'>o<span>&nbsp;&nbsp;</span></span></span>Green</p>"
                + "<p class=MsoListParagraphCxSpLast style='mso-list:l0 level1 lfo1'><span style='mso-list:Ignore'>\u00b7</span>Banana</p>"
                + "<p class=MsoListParagraphCxSpFirst style='mso-list:l1 level1 lfo2'><span style='mso-list:Ignore'>1.<span>&nbsp;</span></span>Step one</p>"
                + "<p class=MsoListParagraphCxSpLast style='mso-list:l1 level1 lfo2'><span style='mso-list:Ignore'>2.<span>&nbsp;</span></span>Step two</p>"
                + "<!--EndFragment--></body></html>";
        assertEquals("# Report\n\nPlain **bold** text\n\n- Apple\n  - Green\n- Banana\n\n1. Step one\n2. Step two", md(html));
    }

    @Test
    public void imagesThatPointToLocalTempFilesAreDropped() {
        assertEquals("See a chart here\n\n![remote](https://x.org/p.png)",
                md("<p>See <img src=\"file:///var/tmp/image001.png\" alt=\"a chart\"> here</p>"
                        + "<p><img src=\"https://x.org/p.png\" alt=\"remote\"></p>"));
    }

    @Test
    public void unformattedTextIsNotConverted() {
        String plain = "Just some text, snake_case and 1*2.";
        assertNull(RichPaste.toMarkdown("<div style=\"color:red\"><span style=\"font-size:12px\">" + plain + "</span></div>", plain));
    }

    @Test
    public void copiedCodeIsNotTurnedIntoAFence() {
        String plain = "int x = 1;\nint y = 2;";
        assertNull(RichPaste.toMarkdown("<pre style=\"background:#fff\"><span>int x = 1;</span>\n<span>int y = 2;</span></pre>", plain));
    }

    @Test
    public void emptyOrBlankHtmlIsNull() {
        assertNull(md("<div> &nbsp; </div>"));
        assertNull(md(""));
    }

    // ---- reading HTML from the clipboard ----

    private static Transferable clip(Map<DataFlavor, Object> data) {
        return new Transferable() {
            public DataFlavor[] getTransferDataFlavors() { return data.keySet().toArray(new DataFlavor[0]); }
            public boolean isDataFlavorSupported(DataFlavor f) { return data.containsKey(f); }
            public Object getTransferData(DataFlavor f) throws UnsupportedFlavorException {
                if (!data.containsKey(f)) throw new UnsupportedFlavorException(f);
                return data.get(f);
            }
        };
    }

    @Test
    public void convertsStringHtmlFlavor() throws Exception {
        Map<DataFlavor, Object> m = new LinkedHashMap<>();
        m.put(new DataFlavor("text/html;class=java.lang.String"), "<p>Hi <b>there</b></p>");
        m.put(DataFlavor.stringFlavor, "Hi there");
        assertEquals("Hi **there**", RichPaste.convert(clip(m)));
    }

    @Test
    public void convertsStreamHtmlFlavorUsingItsCharset() throws Exception {
        Map<DataFlavor, Object> m = new LinkedHashMap<>();
        m.put(new DataFlavor("text/html;class=java.io.InputStream;charset=UTF-8"),
                new ByteArrayInputStream("<p>caf\u00e9 <i>au lait</i></p>".getBytes(StandardCharsets.UTF_8)));
        assertEquals("caf\u00e9 *au lait*", RichPaste.convert(clip(m)));
    }

    @Test
    public void noHtmlOnTheClipboardMeansNormalPaste() {
        assertNull(RichPaste.convert(new java.awt.datatransfer.StringSelection("plain")));
        assertNull(RichPaste.convert(null));
    }

    @Test
    public void markdownCopiedFromTheEditorPastesAsItIs() throws Exception {
        // The editor's Cmd+C is RSyntaxTextArea's "copy as styled text": HTML in one <pre>
        String md = "# Heading\n\nSome **bold** text\n\n```java\nint x = 1;\n```\n\n- item one\n- item two\n";
        java.awt.datatransfer.Transferable[] clip = new java.awt.datatransfer.Transferable[1];
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            org.fife.ui.rsyntaxtextarea.RSyntaxTextArea area = new org.fife.ui.rsyntaxtextarea.RSyntaxTextArea(md);
            area.setSyntaxEditingStyle(org.fife.ui.rsyntaxtextarea.SyntaxConstants.SYNTAX_STYLE_MARKDOWN);
            area.selectAll();
            java.awt.datatransfer.Clipboard local = new java.awt.datatransfer.Clipboard("test");
            area.getTransferHandler().exportToClipboard(area, local, javax.swing.TransferHandler.COPY);
            String html = org.fife.ui.rsyntaxtextarea.HtmlUtil.getTextAsHtml(area, 0, md.length());
            Map<DataFlavor, Object> m = new LinkedHashMap<>();
            m.put(DataFlavor.fragmentHtmlFlavor, html);
            m.put(DataFlavor.stringFlavor, md);
            clip[0] = clip(m);
            assertTrue(html, html.startsWith("<pre"));
        });
        assertNull(RichPaste.convert(clip[0]));
    }

    @Test
    public void aSinglePreBlockIsPlainTextButPreAmongOtherContentConverts() {
        assertNull(md("<div><pre>code\nmore</pre></div>"));
        assertNull(md("  <pre style=\"x\"><span>a</span><br><span>b</span></pre>  "));
        String mixed = md("<p>Intro</p><pre>code</pre>");
        assertTrue(mixed, mixed.contains("Intro") && mixed.contains("```"));
    }

    /** The visible text of Markdown rendered by CommonMark. */
    private static String rendered(String markdown) {
        String html = org.commonmark.renderer.html.HtmlRenderer.builder().build()
                .render(org.commonmark.parser.Parser.builder().build().parse(markdown));
        return org.jsoup.Jsoup.parse(html).text();
    }

    @Test
    public void angleBracketsAreOnlyEscapedWhereMarkdownNeedsIt() {
        assertEquals("Use **bold** when a < b and b > c.",
                md("<p>Use <b>bold</b> when a &lt; b and b &gt; c.</p>"));
        assertEquals("**Arrow** -> and <- and x<=y, 3 > 2",
                md("<p><b>Arrow</b> -&gt; and &lt;- and x&lt;=y, 3 &gt; 2</p>"));
        // A < that could start a tag keeps its backslash, so the text isn't turned into HTML
        assertEquals("The **tag** \\<div> wraps \\<span class=\"x\">text\\</span>.",
                md("<p>The <b>tag</b> &lt;div&gt; wraps &lt;span class=\"x\"&gt;text&lt;/span&gt;.</p>"));
        // A > at the start of a line would begin a quote
        assertEquals("**x**\n\n\\> not a quote", md("<p><b>x</b></p><p>&gt; not a quote</p>"));
        // Code is left alone
        assertEquals("*code* `<div>`", md("<p><i>code</i> <code>&lt;div&gt;</code></p>"));
    }

    @Test
    public void pastedTextRendersBackToWhatWasCopied() {
        String[] pages = {
            "<p>Use <b>bold</b> when a &lt; b and b &gt; c.</p>",
            "<p>The <b>tag</b> &lt;div&gt; wraps &lt;span class=\"x\"&gt;text&lt;/span&gt;.</p>",
            "<p><b>Arrow</b> -&gt; and &lt;- and x&lt;=y, 3 &gt; 2</p>",
            "<p><b>Email</b> &lt;me@example.com&gt; and &lt;https://x.org&gt;</p>",
            "<p><b>Comment</b> &lt;!-- hidden --&gt; and &lt;?php ?&gt;</p>",
            "<ul><li><b>a</b> &gt; b</li><li>&lt;tag&gt;</li></ul>",
            "<blockquote><p><b>q</b> &gt; inside</p></blockquote>",
        };
        for (String page : pages) {
            String text = org.jsoup.Jsoup.parse(page).text();
            assertEquals(page, text, rendered(md(page)));
        }
    }

    @Test
    public void unescapeKeepsFencedCodeAndCodeSpans() {
        assertEquals("```\n\\<raw\\>\n```\na > b `\\>`",
                RichPaste.unescapeAngleBrackets("```\n\\<raw\\>\n```\na \\> b `\\>`"));
    }
}
