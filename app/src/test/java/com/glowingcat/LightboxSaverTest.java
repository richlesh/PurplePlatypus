/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import com.glowingcat.aichat.LightboxSaver;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

import static org.junit.Assert.*;

/** File names and file writing for the lightbox's Download button. */
public class LightboxSaverTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void fileNameComesFromTheLastPathSegment() {
        assertEquals("mascot.png", LightboxSaver.fileNameFor("file:/Users/me/doc/mascot.png", "Alt"));
        assertEquals("my pic.svg", LightboxSaver.fileNameFor("file:/a/my%20pic.svg?v=3", "Alt"));
        assertEquals("photo.jpg", LightboxSaver.fileNameFor("https://example.com/x/photo.jpg#top", null));
    }

    @Test
    public void addressesWithoutAFileNameUseTheAltText() {
        assertEquals("Chart.png", LightboxSaver.fileNameFor("https://example.com/render?id=7", "Chart"));
        assertEquals("image.png", LightboxSaver.fileNameFor("https://example.com/", null));
    }

    @Test
    public void dataUrlsGetAnExtensionFromTheirType() {
        assertEquals("Logo.svg", LightboxSaver.fileNameFor("data:image/svg+xml;base64,PHN2Zy8+", "Logo"));
        assertEquals("image.jpg", LightboxSaver.fileNameFor("data:image/jpeg;base64,AAAA", null));
        assertEquals("pic.png", LightboxSaver.fileNameFor("data:image/png;base64,AAAA", "pic.png"));
    }

    @Test
    public void unsafeCharactersAreReplaced() {
        assertEquals("a_b_c.png", LightboxSaver.sanitize("a/b:c.png", "x"));
        assertEquals("x", LightboxSaver.sanitize("...", "x"));
        assertEquals("hidden", LightboxSaver.sanitize(".hidden", "x"));
        assertEquals("x", LightboxSaver.sanitize(null, "x"));
    }

    @Test
    public void extensionsAreAddedOrReplaced() {
        assertEquals("diagram.svg", LightboxSaver.withExtension("diagram", "svg"));
        assertEquals("diagram.svg", LightboxSaver.withExtension("diagram.svg", "svg"));
        assertEquals("photo.jpeg", LightboxSaver.withExtension("photo.jpeg", "jpg"));
        assertEquals("Version 1.2.png", LightboxSaver.withExtension("Version 1.2", "png"));
        assertEquals("chart.svg", LightboxSaver.withExtension("chart.png", "svg"));
    }

    @Test
    public void writesALocalFile() throws Exception {
        Path src = tmp.newFile("in.png").toPath();
        Files.write(src, new byte[] {1, 2, 3});
        Path out = tmp.getRoot().toPath().resolve("out.png");
        LightboxSaver.write("url", src.toUri().toString() + "?v=5", out);
        assertArrayEquals(new byte[] {1, 2, 3}, Files.readAllBytes(out));
    }

    @Test
    public void writesABase64DataUrl() throws Exception {
        byte[] bytes = {9, 8, 7, 6};
        Path out = tmp.getRoot().toPath().resolve("d.png");
        LightboxSaver.write("url", "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes), out);
        assertArrayEquals(bytes, Files.readAllBytes(out));
    }

    @Test
    public void writesAPercentEncodedDataUrl() throws Exception {
        Path out = tmp.getRoot().toPath().resolve("d.svg");
        LightboxSaver.write("url", "data:image/svg+xml,%3Csvg%20xmlns%3D%22http%3A%2F%2Fwww.w3.org%2F2000%2Fsvg%22%2F%3E", out);
        assertEquals("<svg xmlns=\"http://www.w3.org/2000/svg\"/>", Files.readString(out));
    }

    @Test
    public void writesDiagramMarkupAsAStandaloneSvgFile() throws Exception {
        Path out = tmp.getRoot().toPath().resolve("diagram.svg");
        LightboxSaver.write("svg", "<svg xmlns=\"http://www.w3.org/2000/svg\"><text>é</text></svg>", out);
        String text = Files.readString(out, StandardCharsets.UTF_8);
        assertTrue(text.startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"));
        assertTrue(text.contains("<text>é</text>"));
    }

    @Test(expected = java.io.IOException.class)
    public void refusesOtherAddresses() throws Exception {
        LightboxSaver.write("url", "javascript:alert(1)", tmp.getRoot().toPath().resolve("x"));
    }
}
