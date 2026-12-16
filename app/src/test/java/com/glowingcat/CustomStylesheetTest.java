package com.glowingcat;

import static org.junit.Assert.*;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

public class CustomStylesheetTest {

    private static File dir() throws Exception {
        return Files.createTempDirectory("pp-css").toFile();
    }

    private static File write(File dir, String name, String text) throws Exception {
        File f = new File(dir, name);
        Files.createDirectories(f.getParentFile().toPath());
        Files.writeString(f.toPath(), text, StandardCharsets.UTF_8);
        return f;
    }

    @Test
    public void readsTheFileAndIgnoresMissingOnes() throws Exception {
        File css = write(dir(), "my.css", "h1 { color: red; }");
        assertEquals("h1 { color: red; }", UserStylesheet.css(css.getPath(), false));
        assertEquals("", UserStylesheet.css("", false));
        assertEquals("", UserStylesheet.css(null, false));
        assertEquals("", UserStylesheet.css(new File(css.getParentFile(), "nope.css").getPath(), false));
        assertTrue(UserStylesheet.isUsable(css.getPath()));
        assertFalse(UserStylesheet.isUsable(css.getParent()));
    }

    @Test
    public void picksUpChangesToTheFile() throws Exception {
        File css = write(dir(), "my.css", "p { color: red; }");
        assertEquals("p { color: red; }", UserStylesheet.css(css.getPath(), false));
        Files.writeString(css.toPath(), "p { color: blue; }  ");
        css.setLastModified(css.lastModified() + 5000);
        assertEquals("p { color: blue; }  ", UserStylesheet.css(css.getPath(), false));
    }

    @Test
    public void localImportsAreInlinedRelativeToTheStylesheet() throws Exception {
        File d = dir();
        write(d, "parts/base.css", "body { margin: 0; }");
        File css = write(d, "my.css", "@import \"parts/base.css\";\n@import url(https://x.org/f.css);\nh1 { top: 0; }");
        String out = UserStylesheet.css(css.getPath(), false);
        assertTrue(out, out.contains("body { margin: 0; }"));
        assertTrue(out, out.contains("@import url(https://x.org/f.css);"));
        assertFalse(out, out.contains("parts/base.css"));
    }

    @Test
    public void relativeUrlsBecomeAbsoluteOnlyWhenAsked() throws Exception {
        File d = dir();
        File css = write(d, "my.css",
                "a { background: url(img/a.png); } b { background: url('b.png') } c { background: url(https://x.org/c.png) }"
                        + " d { background: url(data:image/png;base64,AAAA) } e { fill: url(#grad) }");
        String kept = UserStylesheet.css(css.getPath(), false);
        assertTrue(kept, kept.contains("url(img/a.png)"));

        String abs = UserStylesheet.css(css.getPath(), true);
        java.net.URI base = d.toPath().toUri();
        assertTrue(abs, abs.contains("url(\"" + base.resolve("img/a.png") + "\")"));
        assertTrue(abs, abs.contains("url(\"" + base.resolve("b.png") + "\")"));
        assertTrue(abs, abs.contains("url(https://x.org/c.png)"));
        assertTrue(abs, abs.contains("url(data:image/png;base64,AAAA)"));
        assertTrue(abs, abs.contains("url(#grad)"));
    }

    @Test
    public void aStylesheetCannotCloseItsStyleElement() throws Exception {
        File css = write(dir(), "evil.css", "p { color: red; } </style><script>alert(1)</script>");
        assertFalse(UserStylesheet.css(css.getPath(), false).toLowerCase().contains("</style"));
    }

    // ---- in the page ----

    @Test
    public void thePageIncludesTheStylesheetLastSoItWins() throws Exception {
        File css = write(dir(), "my.css", "h1 { color: hotpink; } .x { background: url(i.png); }");
        Preferences prefs = new Preferences();
        prefs.setPreviewStylesheet(css.getPath());

        String preview = PreviewPanel.getStyledHtml("<h1>Hi</h1>", null, prefs, false);
        int user = preview.indexOf("<style id=\"pp-user-stylesheet\">");
        assertTrue(preview, user > 0);
        assertTrue(preview, preview.indexOf("h1 { color: hotpink; }") > user);
        assertTrue(preview.indexOf("</head>") > preview.indexOf("hotpink"));
        assertTrue(preview, preview.contains("url(\"file:"));          // absolute for the preview

        String export = PreviewPanel.getStyledHtml("<h1>Hi</h1>", null, prefs, true);
        assertTrue(export, export.contains("hotpink"));
        assertTrue(export, export.contains("url(i.png)"));              // as written in a saved export
    }

    @Test
    public void noStylesheetMeansNoStyleBlock() {
        String page = PreviewPanel.getStyledHtml("<p>x</p>", null, new Preferences(), false);
        assertFalse(page.contains("pp-user-stylesheet"));
    }

    @Test
    public void exportCanUseADifferentStylesheetThanSettings() throws Exception {
        File a = write(dir(), "a.css", "p { color: red; }");
        File b = write(dir(), "b.css", "p { color: green; }");
        Preferences prefs = new Preferences();
        prefs.setPreviewStylesheet(a.getPath());
        Preferences copy = prefs.copy();
        copy.setPreviewStylesheet(b.getPath());
        assertEquals(a.getPath(), prefs.getPreviewStylesheet());
        assertEquals(b.getPath(), copy.getPreviewStylesheet());
        assertTrue(PreviewPanel.getStyledHtml("<p>x</p>", null, copy, true).contains("color: green"));
        copy.setPreviewStylesheet("");
        assertFalse(PreviewPanel.getStyledHtml("<p>x</p>", null, copy, true).contains("pp-user-stylesheet"));
    }

    // ---- command line ----

    @Test
    public void commandLineAcceptsCss() throws Exception {
        assertEquals("my.css", ExportCli.parse(new String[] {"-i", "a.md", "-o", "a.html", "--css", "my.css"}).css());
        assertEquals("my.css", ExportCli.parse(new String[] {"-i", "a.md", "-o", "a.pdf", "-css=my.css"}).css());
        assertEquals("", ExportCli.parse(new String[] {"-i", "a.md", "-o", "a.html", "--css="}).css());
        assertNull(ExportCli.parse(new String[] {"-i", "a.md", "-o", "a.html"}).css());
        assertThrows(ExportCli.UsageException.class,
                () -> ExportCli.parse(new String[] {"-i", "a.md", "-o", "a.html", "--css"}));
    }

    @Test
    public void commandLineRejectsAMissingStylesheetAndExportsWithAGoodOne() throws Exception {
        File d = dir();
        File md = write(d, "in.md", "# Hello\n");
        ByteArrayOutputStream out = new ByteArrayOutputStream(), err = new ByteArrayOutputStream();
        int status = ExportCli.run(new String[] {"-i", md.getPath(), "-o", new File(d, "o.html").getPath(),
                "--css", new File(d, "missing.css").getPath()}, new PrintStream(out), new PrintStream(err));
        assertEquals(ExportCli.FAILED, status);
        assertTrue(err.toString(), err.toString().contains("stylesheet not found"));

        File css = write(d, "my.css", "h1 { color: hotpink; }");
        File html = new File(d, "o2.html");
        status = ExportCli.run(new String[] {"-i", md.getPath(), "-o", html.getPath(), "--css", css.getPath()},
                new PrintStream(out), new PrintStream(err));
        assertEquals(err.toString(), ExportCli.OK, status);
        assertTrue(Files.readString(html.toPath()).contains("h1 { color: hotpink; }"));
    }
}
