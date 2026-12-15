package com.glowingcat;

import static org.junit.Assert.*;

import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

/** Pandoc-style {width=...}/{height=...} become sizes that HTML understands. */
public class ImageSizeAttributeTest {

    private static Map<String, String> size(String w, String h) {
        Map<String, String> a = new HashMap<>();
        if (w != null) a.put("width", w);
        if (h != null) a.put("height", h);
        FigureNodeRenderer.AltAttributeProvider.applySize(a);
        return a;
    }

    @Test
    public void pixelsAndPercentStayAttributes() {
        assertEquals("100", size("100", null).get("width"));
        assertEquals("100", size("100px", null).get("width"));
        assertEquals("50%", size("50%", null).get("width"));
        assertNull(size("100", null).get("style"));
    }

    @Test
    public void otherUnitsMoveToStyle() {
        Map<String, String> a = size("2inch", "3cm");
        assertNull(a.get("width"));
        assertNull(a.get("height"));
        assertEquals("width: 2in; height: 3cm;", a.get("style"));
    }

    @Test
    public void invalidValuesAreLeftAlone() {
        assertEquals("wide", size("wide", null).get("width"));
    }

    @Test
    public void markdownRendersSizes() {
        String html = DocumentExporter.renderHtmlBody("x ![a](a.png){width=2in} ![b](b.png){width=40}", null);
        assertTrue(html, html.contains("style=\"width: 2in;\""));
        assertTrue(html, html.contains("width=\"40\""));
    }

    @Test
    public void embeddedSvgKeepsAspectRatioForOneSide() {
        String svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"400\" height=\"200\"></svg>";
        String out = HtmlExportProcessor.inlineSvg(svg, "<img src=\"p.svg\" width=\"100\">");
        assertTrue(out, out.contains("viewBox=\"0 0 400 200\""));
        assertTrue(out, out.contains("width:100px;height:50px"));
        assertFalse(out, out.contains("height=\"200\""));

        out = HtmlExportProcessor.inlineSvg(svg, "<img src=\"p.svg\" style=\"height: 1in;\">");
        assertTrue(out, out.contains("width:auto;height:1in"));
    }

    @Test
    public void embeddedSvgWithoutSizeKeepsItsOwn() {
        String out = HtmlExportProcessor.inlineSvg("<svg width=\"40\" height=\"20\"></svg>", "<img src=\"p.svg\">");
        assertTrue(out, out.contains("width=\"40\""));
        assertTrue(out, out.contains("max-width:100%;height:auto"));
    }

    @Test
    public void embeddedSvgPercentWidthStaysAnAttribute() {
        String out = HtmlExportProcessor.inlineSvg("<svg width=\"400\" height=\"200\"></svg>",
                "<img src=\"p.svg\" width=\"30%\">");
        assertTrue(out, out.contains("width=\"30%\""));
        assertTrue(out, out.contains("style=\"height:auto\""));
        assertFalse(out, out.contains("width:30%"));
    }
}
