package com.glowingcat;

import static org.junit.Assert.*;

import java.io.File;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Exports can leave out PurplePlatypus's own stylesheet (preview.css / preview_dark.css). */
public class BuiltinStyleOptionTest {

    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    /** A rule that is only in preview.css, and one only in preview_dark.css. */
    private static final String LIGHT_MARKER = "tr:nth-child(odd)";
    private static final String DARK_MARKER = "body.dark-mode";

    private static String page(Preferences prefs) {
        return PreviewPanel.getStyledHtml("<h1>Hi</h1><table><tr><td>x</td></tr></table>", null, prefs, true, "# Hi");
    }

    @Test
    public void builtinStyleIsIncludedByDefault() {
        Preferences p = new Preferences();
        assertFalse(p.isBuiltinStyleOmitted());
        String html = page(p);
        assertTrue(html.contains(LIGHT_MARKER));
        assertEquals(page(null).contains(LIGHT_MARKER), html.contains(LIGHT_MARKER));
    }

    /** A page that would otherwise pull in every kind of built-in style. */
    private static final String RICH_BODY = "<h1>Hi</h1><table><tr><td>x</td></tr></table>"
            + "<p>:) <img src=\"x.png\" alt=\"pic\"> <img src=\"e.svg\" alt=\"e\" class=\"emoji\"></p>"
            + "<pre><code class=\"language-java\">int x;</code></pre>"
            + "<pre><code class=\"language-mermaid\">graph TD; A-->B;</code></pre>"
            + "<svg class=\"embedded-svg\" style=\"" + HtmlExportProcessor.DEFAULT_SVG_STYLE + "\"></svg>";
    private static final String RICH_MD = "# Hi\n\n```java\nint x;\n```\n\n```mermaid\ngraph TD; A-->B;\n```\n";

    /** The page without the bodies of its scripts, which can contain the text "<style" themselves. */
    private static String withoutScripts(String html) {
        return html.replaceAll("(?is)<script\\b[^>]*>.*?</script>", "<script></script>");
    }

    private static String richPage(Preferences prefs, boolean forExport) {
        return PreviewPanel.getStyledHtml(RICH_BODY, null, prefs, forExport, RICH_MD);
    }

    @Test
    public void omittingAddsNoStylesAtAll() {
        for (boolean dark : new boolean[] {false, true}) {
            for (boolean forExport : new boolean[] {true, false}) {
                Preferences p = new Preferences();
                p.setDarkMode(dark);
                String with = richPage(p, forExport);
                assertTrue(with.contains("<style>"));

                p.setBuiltinStyleOmitted(true);
                String full = richPage(p, forExport);
                String without = withoutScripts(full);
                String where = "dark=" + dark + " export=" + forExport;
                assertFalse(where, without.contains("<style"));
                assertFalse(where, without.contains("font-family"));
                assertFalse(where, without.contains(LIGHT_MARKER));
                assertFalse(where, without.contains("img.emoji"));
                assertFalse(where, without.contains(".lightbox"));
                assertFalse(where, without.contains("lightbox-overlay"));
                assertFalse(where, without.contains("::selection"));
                assertTrue(where, with.length() > without.length() + 5000);
                // The page itself, and the scripts that don't depend on styles, are still there
                assertTrue(where, without.contains("<h1>Hi</h1>"));
                assertTrue(where, full.contains("emojiFallback"));
                assertTrue(where, full.contains("mermaid.initialize"));
                assertEquals(where, dark, without.contains("class=\"dark-mode\""));
            }
        }
    }

    /** Strings from the styles PurplePlatypus adds: fonts, emoji, keyboard symbols, code theme, lightbox. */
    private static final String[] BUILTIN_STYLE_TEXT = {
        "font-family: 'SansSerif'", "::selection", "img.emoji", "img.kbd-symbol",
        "pre code.hljs", ".hljs-keyword",
        "tr:nth-child(odd)", "lightbox-overlay", ".lightbox"};

    @Test
    public void realExportHasNoPurplePlatypusStylesWhenOmitted() throws Exception {
        File img = tmp.newFile("a.png");
        Files.write(img.toPath(), new byte[] {1, 2, 3});
        String md = "# Title :tada:\n\nPress \u2318S and see ![pic](a.png) and ![svg](b.svg).\n\n"
                + "```java\nint x = 1;\n```\n\n| a | b |\n|---|---|\n| 1 | 2 |\n\n> [!NOTE]\n> Hi\n";
        File doc = new File(tmp.getRoot(), "doc.md");
        for (boolean dark : new boolean[] {false, true}) {
            Preferences p = new Preferences();
            p.setDarkMode(dark);
            HtmlExportProcessor.Options opts = new HtmlExportProcessor.Options(true, true, false, false, false, false);

            String with = withoutScripts(DocumentExporter.exportHtml(md, doc, opts, p, url -> null).html());
            for (String text : BUILTIN_STYLE_TEXT) {
                assertTrue("normal export should contain " + text, with.contains(text));
            }

            p.setBuiltinStyleOmitted(true);
            String without = withoutScripts(DocumentExporter.exportHtml(md, doc, opts, p, url -> null).html());
            for (String text : BUILTIN_STYLE_TEXT) {
                assertFalse("dark=" + dark + " should not contain " + text, without.contains(text));
            }
            assertFalse(without.contains("<style"));
            assertFalse(without.contains("<link"));
        }
    }

    @Test
    public void exportRemovesTheDefaultSizeStyleFromEmbeddedSvgs() {
        Preferences p = new Preferences();
        p.setBuiltinStyleOmitted(true);
        DocumentExporter.HtmlResult r = DocumentExporter.exportHtml(
                "![s](" + "s.svg)\n", null,
                new HtmlExportProcessor.Options(false, true, false, false, false, false), p, url -> null);
        assertFalse(r.html().contains("<style"));
    }

    @Test
    public void userStylesheetIsStillUsedWhenBuiltinIsOmitted() throws Exception {
        File css = tmp.newFile("mine.css");
        Files.writeString(css.toPath(), "h1 { color: #123456; }", StandardCharsets.UTF_8);
        Preferences p = new Preferences();
        p.setPreviewStylesheet(css.getPath());
        p.setBuiltinStyleOmitted(true);
        String html = withoutScripts(richPage(p, true));
        assertTrue(html.contains("#123456"));
        assertFalse(html.contains(LIGHT_MARKER));
        assertEquals("only the user's stylesheet is a style element", 1, html.split("<style", -1).length - 1);
        assertTrue(html.contains("<style id=\"pp-user-stylesheet\">"));
    }

    @Test
    public void copyKeepsTheFlagButItIsNeverSaved() {
        Preferences p = new Preferences();
        p.setBuiltinStyleOmitted(true);
        assertTrue(p.copy().isBuiltinStyleOmitted());
        assertFalse(new com.google.gson.Gson().toJson(p).contains("uiltin"));
    }

    @Test
    public void commandLineOptionOmitsTheBuiltinStyle() throws Exception {
        File md = tmp.newFile("doc.md");
        Files.writeString(md.toPath(), "# Title\n\n| a |\n|---|\n| 1 |\n| 2 |\n");
        File with = new File(tmp.getRoot(), "with.html");
        File without = new File(tmp.getRoot(), "without.html");
        PrintStream quiet = new PrintStream(java.io.OutputStream.nullOutputStream());
        // "--css=" (no file) keeps this test independent of any stylesheet set in the user's Settings
        assertEquals(ExportCli.OK, ExportCli.run(
                new String[] {"-i", md.getPath(), "-o", with.getPath(), "--css="}, quiet, quiet));
        assertEquals(ExportCli.OK, ExportCli.run(
                new String[] {"-i", md.getPath(), "-o", without.getPath(), "--css=", "--no-builtin-css"}, quiet, quiet));
        assertTrue(Files.readString(with.toPath()).contains(LIGHT_MARKER));
        assertFalse(Files.readString(without.toPath()).contains(LIGHT_MARKER));
        assertTrue(ExportCli.parse(new String[] {"-i", "a", "-o", "b.html", "-no-builtin-css"}).noBuiltinCss());
    }
}
