package com.glowingcat;

import static org.junit.Assert.*;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Image, SVG, and emoji embedding for self-contained HTML export. */
public class HtmlExportProcessorTest {

    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static final String SVG = "<?xml version=\"1.0\"?><svg xmlns=\"http://www.w3.org/2000/svg\" "
            + "viewBox=\"0 0 10 10\"><rect width=\"10\" height=\"10\"/></svg>";

    /** Fake downloads: URL -> content; records every URL requested. */
    private static class FakeFetcher implements HtmlExportProcessor.Fetcher {
        final Map<String, byte[]> content = new HashMap<>();
        final List<String> requested = new ArrayList<>();
        FakeFetcher put(String url, String body) {
            content.put(url, body.getBytes(StandardCharsets.UTF_8));
            return this;
        }
        @Override public synchronized byte[] fetch(String url) {
            requested.add(url);
            return content.get(url);
        }
    }

    @Test
    public void bitmapsAndSvgsAreSeparateOptions() throws Exception {
        File dir = tmp.getRoot();
        Files.write(new File(dir, "a.png").toPath(), new byte[] {(byte) 0x89, 'P', 'N', 'G'});
        Files.writeString(new File(dir, "b.svg").toPath(), SVG);
        String html = "<img src=\"a.png\" alt=\"A\"><img src=\"b.svg\" alt=\"B\">";

        String bitmapsOnly = HtmlExportProcessor.embedImages(html, dir, true, false, null);
        assertTrue(bitmapsOnly.contains("src=\"data:image/png;base64,"));
        assertTrue(bitmapsOnly.contains("<img src=\"b.svg\""));

        String svgsOnly = HtmlExportProcessor.embedImages(html, dir, false, true, null);
        assertTrue(svgsOnly.contains("<img src=\"a.png\""));
        assertTrue(svgsOnly.contains("<svg xmlns="));
        assertTrue(svgsOnly.contains("aria-label=\"B\""));
        assertTrue(svgsOnly.contains("class=\"embedded-svg\""));
        assertFalse(svgsOnly.contains("<?xml"));
    }

    @Test
    public void webSvgsAreDownloadedAndInlined() {
        FakeFetcher f = new FakeFetcher()
                .put("https://example.com/logo.svg", SVG)
                .put("https://img.shields.io/badge/build-passing-green", SVG);
        String html = "<img src=\"https://example.com/logo.svg\" alt=\"logo\">"
                + "<img src=\"https://img.shields.io/badge/build-passing-green\" alt=\"badge\">"
                + "<img src=\"https://example.com/photo.png\" alt=\"photo\">";
        String out = HtmlExportProcessor.embedImages(html, null, false, true, f);
        assertEquals(2, out.split("<svg ", -1).length - 1);
        assertTrue(out.contains("<img src=\"https://example.com/photo.png\""));
        // A bitmap address is never downloaded for SVG embedding
        assertFalse(f.requested.contains("https://example.com/photo.png"));
    }

    @Test
    public void existingSvgClassIsKept() {
        String out = HtmlExportProcessor.inlineSvg("<svg class=\"logo\" viewBox=\"0 0 1 1\"></svg>", "<img src=\"x\">");
        assertTrue(out.contains("class=\"embedded-svg logo\""));
    }

    @Test
    public void webDownloadThatIsNotSvgKeepsTheLink() {
        FakeFetcher f = new FakeFetcher().put("https://example.com/thing", "not an svg");
        String html = "<img src=\"https://example.com/thing\" alt=\"x\">";
        assertEquals(html, HtmlExportProcessor.embedImages(html, null, true, true, f));
    }

    @Test
    public void svgScriptsAndHandlersAreRemoved() {
        String evil = "<svg xmlns=\"http://www.w3.org/2000/svg\" onload=\"alert(1)\"><script>alert(2)</script>"
                + "<a href=\"javascript:alert(3)\"><rect onclick='x()' width=\"1\" height=\"1\"/></a></svg>";
        String out = HtmlExportProcessor.inlineSvg(evil, "<img src=\"x.svg\">");
        assertNotNull(out);
        assertFalse(out.contains("alert"));
        assertFalse(out.contains("onload"));
        assertFalse(out.contains("onclick"));
        assertFalse(out.contains("<script"));
    }

    @Test
    public void emojiAreEmbeddedAndFallbacksRemoved() {
        String tw = "https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/";
        FakeFetcher f = new FakeFetcher().put(tw + "1f389.svg", SVG);
        String html = "<p>Party <img src=\"" + tw + "1f389.svg\" alt=\"&#x1f389;\" class=\"emoji\" draggable=\"false\""
                + " data-fallbacks=\"https://github.githubassets.com/images/icons/emoji/unicode/1f389.png\""
                + " onerror=\"emojiFallback(this)\"></p>";
        String out = HtmlExportProcessor.embedEmoji(html, f);
        assertTrue(out.contains("src=\"data:image/svg+xml;base64,"));
        assertFalse(out.contains("data-fallbacks"));
        assertFalse(out.contains("onerror"));
        assertTrue(out.contains("class=\"emoji\""));
    }

    @Test
    public void emojiFallbackIsUsedWhenTheFirstAddressFails() {
        String tw = "https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/";
        String gh = "https://github.githubassets.com/images/icons/emoji/unicode/1f426-2b1b.png";
        FakeFetcher f = new FakeFetcher();
        f.content.put(gh, new byte[] {(byte) 0x89, 'P', 'N', 'G', 0, 0, 0, 0});
        String html = "<img src=\"" + tw + "1f426-200d-2b1b.svg\" alt=\"b\" class=\"emoji\""
                + " data-fallbacks=\"" + gh + "\" onerror=\"emojiFallback(this)\">";
        String out = HtmlExportProcessor.embedEmoji(html, f);
        assertTrue(out.contains("src=\"data:image/png;base64,"));
    }

    @Test
    public void emojiThatCannotBeDownloadedAreUnchanged() {
        String html = "<img src=\"https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/1f600.svg\""
                + " alt=\"x\" class=\"emoji\">";
        assertEquals(html, HtmlExportProcessor.embedEmoji(html, new FakeFetcher()));
    }

    @Test
    public void emojiFromOtherHostsAreNotDownloaded() {
        FakeFetcher f = new FakeFetcher().put("https://evil.example/x.svg", SVG);
        String html = "<img src=\"https://evil.example/x.svg\" alt=\"x\" class=\"emoji\">";
        assertEquals(html, HtmlExportProcessor.embedEmoji(html, f));
        assertTrue(f.requested.isEmpty());
    }

    @Test
    public void selfContainedNeedsAllEmbeddingOptions() {
        assertTrue(new HtmlExportProcessor.Options(true, true, true, true, true, false).selfContained());
        assertFalse(new HtmlExportProcessor.Options(true, true, true, false, true, true).selfContained());
    }
}
