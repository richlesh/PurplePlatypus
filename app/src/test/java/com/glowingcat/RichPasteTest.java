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
}
