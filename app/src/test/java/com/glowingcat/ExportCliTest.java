package com.glowingcat;

import static org.junit.Assert.*;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Command-line parsing and the formats that don't need JavaFX. */
public class ExportCliTest {

    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void parsesFilesAndOptionsWithOneOrTwoDashes() throws Exception {
        ExportCli.Args a = ExportCli.parse(new String[] {"-i", "in.md", "--output=out.html", "-embed-images",
                "--embed-math", "-dark"});
        assertEquals("in.md", a.input().getPath());
        assertEquals("out.html", a.output().getPath());
        assertTrue(a.options().embedImages());
        assertTrue(a.options().mathMl());
        assertFalse(a.options().embedSvg());
        assertEquals(Boolean.TRUE, a.dark());
    }

    @Test
    public void selfContainedTurnsOnAllEmbeddingOptions() throws Exception {
        ExportCli.Args a = ExportCli.parse(new String[] {"-i", "a.md", "-o", "b.html", "-self-contained"});
        assertTrue(a.options().selfContained());
        assertFalse(a.options().convertLinks());
    }

    @Test
    public void badCommandLinesAreRejected() {
        String[][] bad = {
            {"-o", "b.html"},                          // no input
            {"-i", "a.md"},                            // no output
            {"-i", "a.md", "-o", "b.xyz"},             // unknown format
            {"-i", "a.md", "-o", "b.html", "-bogus"},  // unknown option
            {"-i", "a.md", "-o", "b.html", "stray"},   // stray argument
            {"-i"},                                    // missing value
            {"-i", "a.md", "-o", "b.html", "--dark=yes"},
        };
        for (String[] args : bad) {
            try {
                ExportCli.parse(args);
                fail("accepted " + String.join(" ", args));
            } catch (ExportCli.UsageException expected) {
                // ok
            }
        }
    }

    @Test
    public void helpNeedsNoFiles() throws Exception {
        assertTrue(ExportCli.parse(new String[] {"--help"}).help());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertEquals(ExportCli.OK, ExportCli.run(new String[] {"-h"}, new PrintStream(out), System.err));
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("--self-contained"));
    }

    @Test
    public void usageErrorsExitWithStatus2() {
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        assertEquals(ExportCli.USAGE, ExportCli.run(new String[] {"-i", "a.md"}, System.out, new PrintStream(err)));
        assertTrue(err.toString(StandardCharsets.UTF_8).contains("no output file"));
    }

    @Test
    public void missingInputExitsWithStatus1() {
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        String out = new File(tmp.getRoot(), "x.txt").getPath();
        assertEquals(ExportCli.FAILED, ExportCli.run(new String[] {"-i", "/no/such/file.md", "-o", out},
                System.out, new PrintStream(err)));
    }

    @Test
    public void exportsPlainTextRtfAndTextPack() throws Exception {
        File dir = tmp.getRoot();
        File md = new File(dir, "doc.md");
        Files.writeString(md.toPath(), "# Title\n\nSome **bold** text.\n\n![pic](pic.png)\n");
        Files.write(new File(dir, "pic.png").toPath(), new byte[] {1, 2, 3});

        File txt = new File(dir, "out/doc.txt");
        assertEquals(ExportCli.OK, ExportCli.run(new String[] {"-i", md.getPath(), "-o", txt.getPath()},
                System.out, System.err));
        assertTrue(Files.readString(txt.toPath()).contains("Some bold text."));

        File rtf = new File(dir, "doc.rtf");
        assertEquals(ExportCli.OK, ExportCli.run(new String[] {"-i", md.getPath(), "-o", rtf.getPath()},
                System.out, System.err));
        assertTrue(Files.readString(rtf.toPath()).startsWith("{\\rtf1"));

        File pack = new File(dir, "doc.textpack");
        assertEquals(ExportCli.OK, ExportCli.run(new String[] {"-i", md.getPath(), "-o", pack.getPath()},
                System.out, System.err));
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(pack)) {
            assertNotNull(zip.getEntry("text.md"));
            assertNotNull(zip.getEntry("info.json"));
            assertNotNull(zip.getEntry("assets/pic.png"));
        }

        File bundle = new File(dir, "doc.textbundle");
        assertEquals(ExportCli.OK, ExportCli.run(new String[] {"-i", md.getPath(), "-o", bundle.getPath()},
                System.out, System.err));
        assertTrue(Files.readString(new File(bundle, "text.md").toPath()).contains("](assets/pic.png)"));

        // A .textbundle folder works as input too
        File fromBundle = new File(dir, "again.txt");
        assertEquals(ExportCli.OK, ExportCli.run(new String[] {"-i", bundle.getPath(), "-o", fromBundle.getPath()},
                System.out, System.err));
        assertTrue(Files.readString(fromBundle.toPath()).contains("Title"));
    }

    @Test
    public void formatComesFromTheExtension() {
        assertEquals(DocumentExporter.Format.HTML, DocumentExporter.Format.forFileName("a.HTM"));
        assertEquals(DocumentExporter.Format.DOCX, DocumentExporter.Format.forFileName("a.b.docx"));
        assertNull(DocumentExporter.Format.forFileName("noextension"));
    }
}
