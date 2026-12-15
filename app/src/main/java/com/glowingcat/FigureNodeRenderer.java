/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import org.commonmark.ext.footnotes.FootnoteReference;
import org.commonmark.node.*;
import org.commonmark.renderer.NodeRenderer;
import org.commonmark.renderer.html.*;

import java.util.*;

/**
 * Custom HTML node renderer that renders a paragraph containing only a single image
 * (with non-empty alt text) as a {@code <figure>} element with a {@code <figcaption>},
 * similar to Pandoc's implicit figure behavior.
 * <p>
 * A paragraph qualifies as a figure if:
 * <ul>
 *   <li>Its only child is an Image node (possibly wrapped in a single link)</li>
 *   <li>The image has non-empty alt text</li>
 *   <li>The image is wider than {@link ImageCaptions#MIN_WIDTH_PX} pixels
 *       (see {@link ImageCaptions#showCaption})</li>
 * </ul>
 * A paragraph holding two or more images (each optionally wrapped in a link) separated only
 * by line breaks or spaces, at least one of which should show a caption, is rendered as a
 * {@code <div class="figure-row">} flex container with one {@code <figure>} per image.
 */
public class FigureNodeRenderer implements NodeRenderer {

    private final HtmlWriter html;
    private final HtmlNodeRendererContext context;
    private final java.util.function.Supplier<java.io.File> baseDir;

    public FigureNodeRenderer(HtmlNodeRendererContext context,
                              java.util.function.Supplier<java.io.File> baseDir) {
        this.context = context;
        this.html = context.getWriter();
        this.baseDir = baseDir;
    }

    @Override
    public Set<Class<? extends Node>> getNodeTypes() {
        return Set.of(Paragraph.class);
    }

    @Override
    public void render(Node node) {
        Paragraph paragraph = (Paragraph) node;

        // Two or more images side by side: a flex row of figures
        List<Node> rowItems = getImageRowItems(paragraph);
        if (rowItems != null) {
            renderFigureRow(rowItems);
            return;
        }

        // Check if this paragraph contains only a single image (or image inside a link)
        Image image = getSoleImage(paragraph);
        if (image != null && ImageCaptions.showCaption(image, baseDir.get())) {
            html.line();
            html.tag("figure");
            // Render the image (and link wrapper if present) normally
            Node child = paragraph.getFirstChild();
            while (child != null) {
                Node next = child.getNext();
                context.render(child);
                child = next;
            }
            writeCaption(image);
            html.tag("/figure");
            html.line();
        } else {
            // Default paragraph rendering
            html.line();
            html.tag("p");
            Node child = paragraph.getFirstChild();
            while (child != null) {
                Node next = child.getNext();
                context.render(child);
                child = next;
            }
            html.tag("/p");
            html.line();
        }
    }

    /** A percentage width such as {@code 32%} or {@code 33.3%}; anything else stays on the image. */
    private static final java.util.regex.Pattern PERCENT =
            java.util.regex.Pattern.compile("\\d{1,3}(\\.\\d+)?%");

    /**
     * Renders each image as its own {@code <figure>} inside a {@code <div class="figure-row">}
     * flex container. Images whose caption should show get a {@code <figcaption>}. A percentage
     * width is applied to the figure (the CSS makes the image fill it), so {@code {width=32%}}
     * still means 32% of the row. Images {@link ImageCaptions#MIN_WIDTH_PX} wide or less are
     * written as plain images, without a figure.
     */
    private void renderFigureRow(List<Node> items) {
        html.line();
        html.tag("div", Map.of("class", "figure-row"));
        for (Node item : items) {
            Image image = imageOf(item);
            // Small images (icons, badges) stay plain <img> tags in the row
            if (ImageCaptions.isSmall(image, baseDir.get())) {
                context.render(item);
                continue;
            }
            String width = ImageCaptions.attribute(image, "width");
            if (width != null && PERCENT.matcher(width.trim()).matches()) {
                html.tag("figure", Map.of("style", "flex-basis: " + width.trim()));
            } else {
                html.tag("figure");
            }
            context.render(item);
            if (ImageCaptions.showCaption(image, baseDir.get())) {
                writeCaption(image);
            }
            html.tag("/figure");
        }
        html.tag("/div");
        html.line();
    }

    /**
     * Returns the images (or links wrapping a single image) of a paragraph that holds two or
     * more of them separated only by line breaks or whitespace, when at least one of them
     * should show a caption. Returns null otherwise.
     */
    private List<Node> getImageRowItems(Paragraph paragraph) {
        List<Node> items = new ArrayList<>();
        boolean anyCaption = false;
        for (Node c = paragraph.getFirstChild(); c != null; c = c.getNext()) {
            if (c instanceof SoftLineBreak || c instanceof HardLineBreak) continue;
            if (c instanceof Text t && t.getLiteral().isBlank()) continue;
            Image image = imageOf(c);
            if (image == null) return null;
            items.add(c);
            if (!anyCaption && ImageCaptions.showCaption(image, baseDir.get())) anyCaption = true;
        }
        return items.size() >= 2 && anyCaption ? items : null;
    }

    /** The image itself, or the only child of a link that wraps just an image; else null. */
    private static Image imageOf(Node node) {
        if (node instanceof Image image) return image;
        if (node instanceof Link && node.getFirstChild() instanceof Image image
                && image.getNext() == null) {
            return image;
        }
        return null;
    }

    /**
     * Returns the Image node if the paragraph contains only a single image,
     * optionally wrapped in a link. Returns null otherwise.
     */
    private Image getSoleImage(Paragraph paragraph) {
        Node firstChild = paragraph.getFirstChild();
        if (firstChild == null) return null;

        // Single image directly in paragraph
        if (firstChild instanceof Image && firstChild.getNext() == null) {
            return (Image) firstChild;
        }

        // Image wrapped in a link: <a><img></a>
        if (firstChild instanceof Link && firstChild.getNext() == null) {
            Node linkChild = firstChild.getFirstChild();
            if (linkChild instanceof Image && linkChild.getNext() == null) {
                return (Image) linkChild;
            }
        }

        return null;
    }

    /**
     * Writes the alt text as a {@code <figcaption>}. {@code <br>} tags become line breaks and
     * footnote references ({@code [^1]}) are rendered as footnote links, so the footnote is
     * numbered and listed like any other. Other inline HTML is dropped.
     */
    private void writeCaption(Image image) {
        // Split the alt text's nodes into lines at <br>
        List<List<Node>> lines = new ArrayList<>();
        List<Node> line = new ArrayList<>();
        for (Node c = image.getFirstChild(); c != null; c = c.getNext()) {
            if (ImageCaptions.isBreak(c)) {
                lines.add(line);
                line = new ArrayList<>();
            } else if (c instanceof Text || c instanceof FootnoteReference) {
                line.add(c);
            }
        }
        lines.add(line);
        lines.removeIf(l -> l.stream().allMatch(n -> n instanceof Text t && t.getLiteral().isBlank()));

        html.tag("figcaption");
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) html.tag("br", Map.of(), true);
            List<Node> nodes = lines.get(i);
            for (int j = 0; j < nodes.size(); j++) {
                Node n = nodes.get(j);
                if (n instanceof Text t) {
                    String s = t.getLiteral();
                    if (j == 0) s = s.stripLeading();
                    if (j == nodes.size() - 1) s = s.stripTrailing();
                    html.text(s);
                } else {
                    context.render(n);
                }
            }
        }
        html.tag("/figcaption");
    }

    /**
     * Sets an image's {@code alt} attribute to its alt text with each {@code <br>} replaced by
     * a space. CommonMark drops inline HTML from {@code alt}, which runs the lines together.
     * Register with {@code HtmlRenderer.Builder.attributeProviderFactory(AltAttributeProvider.FACTORY)}.
     */
    public static class AltAttributeProvider implements AttributeProvider {
        public static final AttributeProviderFactory FACTORY = ctx -> new AltAttributeProvider();

        @Override
        public void setAttributes(Node node, String tagName, Map<String, String> attributes) {
            if (node instanceof Image image && "img".equals(tagName)) {
                boolean hasBreak = false;
                for (Node c = image.getFirstChild(); c != null && !hasBreak; c = c.getNext()) {
                    hasBreak = ImageCaptions.isBreak(c);
                }
                if (hasBreak) attributes.put("alt", ImageCaptions.altAttribute(image));
                applySize(attributes);
            }
        }

        private static final java.util.regex.Pattern LENGTH = java.util.regex.Pattern.compile(
                "(?i)\\s*(\\d+(?:\\.\\d+)?|\\.\\d+)\\s*(px|cm|mm|in|inch|pt|pc|em|rem|%)?\\s*");

        /**
         * Makes Pandoc-style {@code {width=...}} / {@code {height=...}} values work in HTML. The
         * {@code width}/{@code height} attributes only understand pixels and percentages, so a
         * value such as {@code 2in} would be read as 2 pixels: those move to the {@code style}
         * attribute instead. Plain numbers and {@code px} stay attributes (without "px"), and
         * percentages stay attributes so figure rows can size the figure instead.
         */
        static void applySize(Map<String, String> attributes) {
            StringBuilder style = new StringBuilder();
            for (String name : new String[] {"width", "height"}) {
                String css = cssLength(attributes.get(name));
                if (css == null) continue;
                if (css.endsWith("px")) {
                    attributes.put(name, css.substring(0, css.length() - 2));
                } else if (css.endsWith("%")) {
                    attributes.put(name, css);
                } else {
                    attributes.remove(name);
                    style.append(name).append(": ").append(css).append("; ");
                }
            }
            if (style.length() > 0) {
                String old = attributes.get("style");
                attributes.put("style", (old == null || old.isBlank() ? "" : old.trim() + "; ") + style.toString().trim());
            }
        }

        /** A Pandoc length as CSS ({@code 100} -> {@code 100px}, {@code 2inch} -> {@code 2in}), or null if invalid. */
        static String cssLength(String value) {
            if (value == null) return null;
            java.util.regex.Matcher m = LENGTH.matcher(value);
            if (!m.matches()) return null;
            String unit = m.group(2) == null ? "px" : m.group(2).toLowerCase(java.util.Locale.ROOT);
            if (unit.equals("inch")) unit = "in";
            return m.group(1) + unit;
        }
    }

    /**
     * Factory for creating FigureNodeRenderer instances.
     */
    public static class Factory implements HtmlNodeRendererFactory {
        private final java.util.function.Supplier<java.io.File> baseDir;

        /** @param baseDir supplies the document's directory, used to read image sizes (may return null) */
        public Factory(java.util.function.Supplier<java.io.File> baseDir) {
            this.baseDir = baseDir;
        }

        @Override
        public NodeRenderer create(HtmlNodeRendererContext context) {
            return new FigureNodeRenderer(context, baseDir);
        }
    }
}
