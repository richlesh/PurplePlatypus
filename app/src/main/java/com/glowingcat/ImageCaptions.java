/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import org.commonmark.ext.image.attributes.ImageAttributes;
import org.commonmark.node.Image;
import org.commonmark.node.Node;
import org.commonmark.node.Text;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Decides whether an image gets its alt text shown as a caption: the alt text must
 * be non-empty and the image must be wider than {@link #MIN_WIDTH_PX} pixels.
 * <p>
 * The width comes from the image's {@code {width=...}} attribute when present
 * (px, in, cm, pt; a percentage counts as wide), otherwise from a {@code {height=...}}
 * attribute scaled by the file's aspect ratio, otherwise from the image file itself
 * (raster header or SVG width/height/viewBox). When the width cannot be determined
 * (for example a remote image), the caption is shown.
 */
public final class ImageCaptions {

    /** Images this wide or narrower get no caption. */
    public static final int MIN_WIDTH_PX = 128;

    private ImageCaptions() {}

    /** Natural image sizes keyed by absolute path + modification time. */
    private static final Map<String, double[]> SIZE_CACHE = new ConcurrentHashMap<>();
    private static final double[] UNKNOWN = new double[0];

    /** Returns the image's alt text (its text children), trimmed. */
    public static String altText(Image image) {
        StringBuilder sb = new StringBuilder();
        for (Node c = image.getFirstChild(); c != null; c = c.getNext()) {
            if (c instanceof Text t) sb.append(t.getLiteral());
        }
        return sb.toString().trim();
    }

    private static final java.util.regex.Pattern BR =
            java.util.regex.Pattern.compile("(?i)<br\\s*/?>");

    /** True if the node is an inline {@code <br>}, {@code <br/>} or {@code <br />} tag. */
    static boolean isBreak(Node node) {
        return node instanceof org.commonmark.node.HtmlInline h
                && BR.matcher(h.getLiteral().trim()).matches();
    }

    /**
     * The alt text split at {@code <br>} tags, each line trimmed, empty lines dropped.
     * Other inline HTML is ignored, as in {@link #altText}.
     */
    public static java.util.List<String> captionLines(Image image) {
        java.util.List<String> lines = new java.util.ArrayList<>();
        StringBuilder sb = new StringBuilder();
        for (Node c = image.getFirstChild(); c != null; c = c.getNext()) {
            if (c instanceof Text t) {
                sb.append(t.getLiteral());
            } else if (isBreak(c)) {
                if (!sb.toString().isBlank()) lines.add(sb.toString().trim());
                sb.setLength(0);
            }
        }
        if (!sb.toString().isBlank()) lines.add(sb.toString().trim());
        return lines;
    }

    /** The alt text with each {@code <br>} replaced by a space, for the {@code alt} attribute. */
    public static String altAttribute(Image image) {
        return String.join(" ", captionLines(image));
    }

    /** The image's {@code {...}} attributes, or an empty map. */
    private static Map<String, String> attributes(Image image) {
        for (Node c = image.getFirstChild(); c != null; c = c.getNext()) {
            if (c instanceof ImageAttributes ia) return ia.getAttributes();
        }
        return Map.of();
    }

    /** The value of one {@code {...}} attribute (e.g. "width"), or null. */
    public static String attribute(Image image, String name) {
        return attributes(image).get(name);
    }

    /** True if the image has alt text and is wider than {@link #MIN_WIDTH_PX}. */
    public static boolean showCaption(Image image, File baseDir) {
        if (altText(image).isEmpty()) return false;
        double w = widthPx(image, baseDir);
        return w < 0 || w > MIN_WIDTH_PX;
    }

    /**
     * True if the image is known to display at {@link #MIN_WIDTH_PX} or narrower. Such images
     * are rendered as plain {@code <img>} tags, never inside a {@code <figure>}.
     */
    public static boolean isSmall(Image image, File baseDir) {
        double w = widthPx(image, baseDir);
        return w >= 0 && w <= MIN_WIDTH_PX;
    }

    /** Display width in CSS pixels, or -1 if it can't be determined. */
    static double widthPx(Image image, File baseDir) {
        Map<String, String> attrs = attributes(image);
        String w = attrs.get("width");
        if (w != null) {
            if (w.trim().endsWith("%")) return Double.MAX_VALUE;
            double px = lengthPx(w);
            if (px > 0) return px;
        }
        double[] natural = naturalSize(image.getDestination(), baseDir);
        String h = attrs.get("height");
        if (h != null && natural != null) {
            double hpx = lengthPx(h);
            if (hpx > 0) return hpx * natural[0] / natural[1];
        }
        return natural != null ? natural[0] : -1;
    }

    /**
     * Converts "200", "200px", "2in", "2inch", "5cm", "100pt", "8em" to CSS pixels; -1 if
     * unparseable. {@code em} and {@code rem} count as 16px, the browser default font size.
     */
    static double lengthPx(String value) {
        String v = value.trim().toLowerCase();
        double mult = 1;
        if (v.endsWith("px")) v = v.substring(0, v.length() - 2);
        else if (v.endsWith("inch")) { v = v.substring(0, v.length() - 4); mult = 96; }
        else if (v.endsWith("in")) { v = v.substring(0, v.length() - 2); mult = 96; }
        else if (v.endsWith("rem")) { v = v.substring(0, v.length() - 3); mult = 16; }
        else if (v.endsWith("em")) { v = v.substring(0, v.length() - 2); mult = 16; }
        else if (v.endsWith("pc")) { v = v.substring(0, v.length() - 2); mult = 16; }
        else if (v.endsWith("cm")) { v = v.substring(0, v.length() - 2); mult = 96 / 2.54; }
        else if (v.endsWith("mm")) { v = v.substring(0, v.length() - 2); mult = 96 / 25.4; }
        else if (v.endsWith("pt")) { v = v.substring(0, v.length() - 2); mult = 96.0 / 72; }
        try {
            double n = Double.parseDouble(v.trim());
            return n > 0 ? n * mult : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * Downloader for web images, set only while an export renders (see {@link #withWebImages}).
     * The live preview never downloads, so web images there count as wide.
     */
    private static final ThreadLocal<java.util.function.Function<String, byte[]>> WEB_FETCHER = new ThreadLocal<>();

    /**
     * Runs {@code body} with web images measured by downloading them through {@code fetcher},
     * so small web images (such as SVG badges) aren't put in figures. For exports only.
     */
    public static <T> T withWebImages(java.util.function.Function<String, byte[]> fetcher,
                                      java.util.function.Supplier<T> body) {
        java.util.function.Function<String, byte[]> old = WEB_FETCHER.get();
        WEB_FETCHER.set(fetcher);
        try {
            return body.get();
        } finally {
            if (old == null) WEB_FETCHER.remove(); else WEB_FETCHER.set(old);
        }
    }

    /** Natural size of a downloaded image: SVG from its root tag, bitmaps from their header. */
    private static double[] webImageSize(String url) {
        java.util.function.Function<String, byte[]> fetcher = WEB_FETCHER.get();
        if (fetcher == null) return null;
        double[] size = SIZE_CACHE.computeIfAbsent("web|" + url, k -> {
            byte[] data = fetcher.apply(url);
            if (data == null || data.length == 0) return UNKNOWN;
            String head = new String(data, 0, Math.min(data.length, 4096), StandardCharsets.UTF_8);
            if (head.contains("<svg")) {
                double[] d = svgNaturalSize(new String(data, StandardCharsets.UTF_8));
                return d != null ? d : UNKNOWN;
            }
            try (javax.imageio.stream.ImageInputStream in = javax.imageio.ImageIO.createImageInputStream(
                    new java.io.ByteArrayInputStream(data))) {
                java.util.Iterator<javax.imageio.ImageReader> readers = javax.imageio.ImageIO.getImageReaders(in);
                if (readers.hasNext()) {
                    javax.imageio.ImageReader r = readers.next();
                    try {
                        r.setInput(in);
                        return new double[] {r.getWidth(0), r.getHeight(0)};
                    } finally {
                        r.dispose();
                    }
                }
            } catch (Exception e) {
                // unknown
            }
            return UNKNOWN;
        });
        return size.length == 2 ? size : null;
    }

    /**
     * Natural {width, height} of an image file in CSS pixels, read from its header (SVG from its
     * root tag), or null if the file can't be read or its format is unknown.
     */
    public static double[] fileSize(File file) {
        if (file == null || !file.isFile()) return null;
        double[] size = readSize(file);
        return size.length == 2 ? size : null;
    }

    /** Natural {width, height} of a local image file (or, during export, a web image), or null if unknown. */
    private static double[] naturalSize(String dest, File baseDir) {
        if (dest == null || dest.isEmpty()) return null;
        String lower = dest.toLowerCase();
        if (lower.startsWith("http://") || lower.startsWith("https://")) return webImageSize(dest);
        if (lower.matches("^[a-z][a-z0-9+.-]*:.*") && !lower.startsWith("file:")) return null;
        String path = dest;
        if (lower.startsWith("file:")) {
            try { path = new File(java.net.URI.create(dest)).getPath(); } catch (Exception e) { return null; }
        } else {
            try { path = java.net.URLDecoder.decode(dest.replace("+", "%2B"), StandardCharsets.UTF_8); }
            catch (Exception ignore) { /* use raw */ }
        }
        File f = new File(path);
        if (!f.isAbsolute() && baseDir != null) f = new File(baseDir, path);
        if (!f.isFile()) return null;
        String key = f.getAbsolutePath() + "|" + f.lastModified();
        double[] size = SIZE_CACHE.computeIfAbsent(key, k -> readSize(new File(k.substring(0, k.lastIndexOf('|')))));
        return size.length == 2 ? size : null;
    }

    private static double[] readSize(File f) {
        try {
            if (f.getName().toLowerCase().endsWith(".svg")) {
                String svg = new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                double[] d = svgNaturalSize(svg);
                return d != null ? d : UNKNOWN;
            }
            int[] px = readImagePixelSize(f);
            return px != null ? new double[] {px[0], px[1]} : UNKNOWN;
        } catch (Exception e) {
            return UNKNOWN;
        }
    }

    // ---- Image size readers (also used by DocxExporter) ----

    private static final java.util.regex.Pattern SVG_ROOT_TAG =
            java.util.regex.Pattern.compile("<svg\\b[^>]*>", java.util.regex.Pattern.CASE_INSENSITIVE);

    private static String svgAttr(String tag, String name) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\\s" + name + "\\s*=\\s*([\"'])(.*?)\\1", java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(tag);
        return m.find() ? m.group(2).trim() : null;
    }

    /** Converts an SVG length ("100", "10pt", "2in") to CSS pixels; -1 for missing, percentages, or junk. */
    private static double svgLengthToPx(String v) {
        if (v == null || v.isEmpty() || v.endsWith("%")) return -1;
        double mult = 1;
        String num = v;
        String lower = v.toLowerCase();
        String[] units = {"px", "pt", "pc", "mm", "cm", "in"};
        double[] mults = {1, 96.0 / 72, 16, 96 / 25.4, 96 / 2.54, 96};
        for (int i = 0; i < units.length; i++) {
            if (lower.endsWith(units[i])) {
                mult = mults[i];
                num = v.substring(0, v.length() - 2);
                break;
            }
        }
        try {
            double n = Double.parseDouble(num.trim());
            return n > 0 ? n * mult : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Natural size (CSS px) of an SVG document from its root tag: width/height, else viewBox. */
    static double[] svgNaturalSize(String svgText) {
        java.util.regex.Matcher m = SVG_ROOT_TAG.matcher(svgText);
        if (!m.find()) return null;
        String tag = m.group();
        double w = svgLengthToPx(svgAttr(tag, "width"));
        double h = svgLengthToPx(svgAttr(tag, "height"));
        String vb = svgAttr(tag, "viewBox");
        double vbW = -1, vbH = -1;
        if (vb != null) {
            String[] parts = vb.trim().split("[\\s,]+");
            if (parts.length == 4) {
                try {
                    vbW = Double.parseDouble(parts[2]);
                    vbH = Double.parseDouble(parts[3]);
                } catch (NumberFormatException e) {
                    vbW = vbH = -1;
                }
            }
        }
        if (w > 0 && h > 0) return new double[] {w, h};
        if (vbW > 0 && vbH > 0) {
            if (w > 0) return new double[] {w, w * vbH / vbW};
            if (h > 0) return new double[] {h * vbW / vbH, h};
            return new double[] {vbW, vbH};
        }
        return null;
    }

    /** Reads width and height in pixels without decoding the whole image; null if unreadable. */
    static int[] readImagePixelSize(File file) {
        try (javax.imageio.stream.ImageInputStream in = javax.imageio.ImageIO.createImageInputStream(file)) {
            if (in == null) return null;
            java.util.Iterator<javax.imageio.ImageReader> readers = javax.imageio.ImageIO.getImageReaders(in);
            while (readers.hasNext()) {
                javax.imageio.ImageReader reader = readers.next();
                try {
                    reader.setInput(in);
                    int w = reader.getWidth(0);
                    int h = reader.getHeight(0);
                    if (w > 0 && h > 0) return new int[] {w, h};
                } finally {
                    reader.dispose();
                }
            }
        } catch (Exception e) {
            // fall through
        }
        return null;
    }

}
