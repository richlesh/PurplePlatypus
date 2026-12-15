package com.glowingcat;

import static org.junit.Assert.*;

import java.io.File;
import java.nio.file.Files;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Images 128px wide or less are plain <img> tags, never figures, alone or in a row. */
public class SmallImageFigureTest {

    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private File dir;

    /** Writes a minimal PNG of the given size (only its header is read). */
    private void png(String name, int w, int h) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        out.write(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'});
        java.nio.ByteBuffer ihdr = java.nio.ByteBuffer.allocate(13).putInt(w).putInt(h)
                .put((byte) 8).put((byte) 2).put((byte) 0).put((byte) 0).put((byte) 0);
        chunk(out, "IHDR", ihdr.array());
        byte[] raw = new byte[h * (1 + 3 * w)];
        Deflater d = new Deflater();
        d.setInput(raw);
        d.finish();
        byte[] buf = new byte[raw.length + 64];
        int n = d.deflate(buf);
        chunk(out, "IDAT", java.util.Arrays.copyOf(buf, n));
        chunk(out, "IEND", new byte[0]);
        Files.write(new File(dir, name).toPath(), out.toByteArray());
    }

    private static void chunk(java.io.ByteArrayOutputStream out, String type, byte[] data) throws Exception {
        out.write(java.nio.ByteBuffer.allocate(4).putInt(data.length).array());
        byte[] t = type.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        out.write(t);
        out.write(data);
        CRC32 crc = new CRC32();
        crc.update(t);
        crc.update(data);
        out.write(java.nio.ByteBuffer.allocate(4).putInt((int) crc.getValue()).array());
    }

    @Before
    public void images() throws Exception {
        dir = tmp.getRoot();
        png("small.png", 64, 64);
        png("big.png", 400, 200);
    }

    private String render(String md) {
        return DocumentExporter.renderHtmlBody(md, dir);
    }

    private static int count(String s, String what) {
        return s.split(java.util.regex.Pattern.quote(what), -1).length - 1;
    }

    @Test
    public void unitsAreConverted() {
        assertEquals(96, ImageCaptions.lengthPx("1inch"), 0.01);
        assertEquals(96, ImageCaptions.lengthPx("1in"), 0.01);
        assertEquals(128, ImageCaptions.lengthPx("8em"), 0.01);
        assertEquals(160, ImageCaptions.lengthPx("10rem"), 0.01);
        assertEquals(32, ImageCaptions.lengthPx("2pc"), 0.01);
    }

    @Test
    public void smallSizesInAnyUnitAreNotFigures() {
        assertFalse(render("![Big](big.png){width=1inch}").contains("<figure"));
        assertFalse(render("![Big](big.png){width=8em}").contains("<figure"));
        assertTrue(render("![Big](big.png){width=9em}").contains("<figure"));
    }

    @Test
    public void smallImagesInARowArePlainImages() {
        String html = render("![Small](small.png) ![Big](big.png) ![Tiny big](big.png){width=100}");
        assertTrue(html.contains("figure-row"));
        assertEquals("only the big image is a figure", 1, count(html, "<figure>"));
        assertEquals(1, count(html, "<figcaption>"));
        assertEquals(3, count(html, "<img"));
    }

    @Test
    public void rowOfOnlySmallImagesIsAPlainParagraph() {
        String html = render("![a](small.png) ![b](small.png)");
        assertFalse(html.contains("figure"));
        assertTrue(html.startsWith("<p>"));
    }

    @Test
    public void smallWebImagesAreMeasuredDuringExport() {
        String badge = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"90\" height=\"20\"></svg>";
        String md = "![Badge](https://example.com/badge)";
        // Preview: not downloaded, so treated as wide
        assertTrue(render(md).contains("<figure"));
        // Export: downloaded and measured
        String html = ImageCaptions.withWebImages(
                url -> badge.getBytes(java.nio.charset.StandardCharsets.UTF_8), () -> render(md));
        assertFalse(html, html.contains("<figure"));
    }
}
