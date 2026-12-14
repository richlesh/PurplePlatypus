package com.glowingcat;

import static org.junit.Assert.*;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.List;
import org.commonmark.Extension;
import org.commonmark.ext.image.attributes.ImageAttributesExtension;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.junit.BeforeClass;
import org.junit.Test;

public class FigureNodeRendererTest {

    private static File dir;

    @BeforeClass
    public static void createImages() throws Exception {
        dir = Files.createTempDirectory("figrow").toFile();
        javax.imageio.ImageIO.write(new BufferedImage(300, 100, BufferedImage.TYPE_INT_RGB), "png",
                new File(dir, "big.png"));
        javax.imageio.ImageIO.write(new BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB), "png",
                new File(dir, "small.png"));
    }

    private static String render(String md) {
        List<Extension> ext = List.of(ImageAttributesExtension.create());
        HtmlRenderer r = HtmlRenderer.builder().extensions(ext)
                .nodeRendererFactory(new FigureNodeRenderer.Factory(() -> dir))
                .attributeProviderFactory(FigureNodeRenderer.AltAttributeProvider.FACTORY).build();
        return r.render(Parser.builder().extensions(ext).build().parse(md)).trim();
    }

    @Test
    public void brInAltTextBreaksCaptionLine() {
        String html = render("![Line one<br>Line two<BR />three](big.png)");
        assertTrue(html, html.contains("<figcaption>Line one<br />Line two<br />three</figcaption>"));
        assertTrue(html, html.contains("alt=\"Line one Line two three\""));
    }

    @Test
    public void brInFigureRowCaption() {
        String html = render("![A<br/>a](big.png)\n![B](big.png)");
        assertTrue(html, html.contains("<figcaption>A<br />a</figcaption>"));
        assertTrue(html, html.contains("alt=\"A a\""));
        assertTrue(html, html.contains("alt=\"B\""));
    }

    @Test
    public void captionTextIsStillEscaped() {
        String html = render("![a &lt; b<br>c](big.png)");
        assertTrue(html, html.contains("<figcaption>a &lt; b<br />c</figcaption>"));
    }

    @Test
    public void footnoteInCaptionIsLinkedAndListed() {
        List<Extension> ext = List.of(ImageAttributesExtension.create(),
                org.commonmark.ext.footnotes.FootnotesExtension.create());
        HtmlRenderer r = HtmlRenderer.builder().extensions(ext)
                .nodeRendererFactory(new FigureNodeRenderer.Factory(() -> dir))
                .attributeProviderFactory(FigureNodeRenderer.AltAttributeProvider.FACTORY).build();
        String md = "Intro[^a].\n\n![Caption[^src]<br>line two](big.png)\n\n[^a]: First.\n[^src]: Image source.\n";
        String html = r.render(Parser.builder().extensions(ext).build().parse(md));
        assertTrue(html, html.contains("<figcaption>Caption<sup class=\"footnote-ref\">"
                + "<a href=\"#fn-src\" id=\"fnref-src\" data-footnote-ref>2</a></sup><br />line two</figcaption>"));
        assertTrue(html, html.contains("<li id=\"fn-src\">"));
        assertTrue(html, html.contains("alt=\"Caption line two\""));
    }

    @Test
    public void docxCaptionUsesLineBreaks() throws Exception {
        File md = new File(dir, "doc.md");
        String src = "![First<br>Second](big.png)\n";
        Files.writeString(md.toPath(), src);
        File out = new File(dir, "out.docx");
        new DocxExporter(md).export(Parser.builder().build().parse(src), out);
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(out)) {
            String xml = new String(zip.getInputStream(zip.getEntry("word/document.xml")).readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(xml, xml.matches("(?s).*<w:t>First</w:t><w:br/><w:t>Second</w:t>.*"));
        }
    }

    @Test
    public void imagesOnConsecutiveLinesBecomeFigureRow() {
        String html = render("![Linux](big.png){width=32%}\n![macOS](big.png){width=32%}\n"
                + "![Windows](big.png){width=32%}\n");
        assertTrue(html, html.startsWith("<div class=\"figure-row\">"));
        assertFalse(html, html.contains("<p>"));
        assertEquals(3, html.split("<figure style=\"flex-basis: 32%\">", -1).length - 1);
        assertTrue(html, html.contains("<figcaption>Linux</figcaption>"));
        assertTrue(html, html.contains("<figcaption>macOS</figcaption>"));
        assertTrue(html, html.contains("<figcaption>Windows</figcaption>"));
    }

    @Test
    public void imagesOnOneLineBecomeFigureRow() {
        String html = render("![A](big.png) ![B](big.png)");
        assertTrue(html, html.startsWith("<div class=\"figure-row\"><figure><img"));
        assertTrue(html, html.contains("<figcaption>B</figcaption>"));
    }

    @Test
    public void smallImageInRowHasNoCaption() {
        String html = render("![Big](big.png)\n![Small](small.png)");
        assertTrue(html, html.contains("<figcaption>Big</figcaption>"));
        assertFalse(html, html.contains("<figcaption>Small</figcaption>"));
    }

    @Test
    public void linkedImagesBecomeFigureRow() {
        String html = render("[![A](big.png)](https://a.example)\n[![B](big.png)](https://b.example)");
        assertTrue(html, html.contains("<figure><a href=\"https://a.example\"><img"));
        assertTrue(html, html.contains("<figcaption>B</figcaption>"));
    }

    @Test
    public void nonPercentWidthStaysOnImage() {
        String html = render("![A](big.png){width=200}\n![B](big.png){width=200}");
        assertTrue(html, html.contains("<figure><img src=\"big.png\" alt=\"A\" width=\"200\""));
    }

    @Test
    public void rowWithoutAnyCaptionStaysParagraph() {
        assertTrue(render("![](big.png)\n![](big.png)").startsWith("<p>"));
        assertTrue(render("![A](small.png)\n![B](small.png)").startsWith("<p>"));
    }

    @Test
    public void imagesMixedWithTextStayParagraph() {
        assertTrue(render("![A](big.png) and ![B](big.png)").startsWith("<p>"));
    }

    @Test
    public void singleImageIsStillPlainFigure() {
        assertEquals("<figure><img src=\"big.png\" alt=\"A\" /><figcaption>A</figcaption></figure>",
                render("![A](big.png)"));
    }
}
