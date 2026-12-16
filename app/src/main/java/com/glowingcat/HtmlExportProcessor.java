/*
 * (c) 2026 Glowing Cat Software
 */

/**
 * HtmlExportProcessor.java
 *
 * Transformations that make an exported HTML document self-contained: embedding
 * images, SVG files, and Twemoji emoji, and converting math to MathML and Mermaid
 * diagrams to inline SVG.
 */
package com.glowingcat;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds the body of a self-contained HTML export. All methods work on the HTML
 * body fragment produced by the Markdown renderer, before the page wrapper
 * (styles and scripts) is added.
 */
final class HtmlExportProcessor {

    private HtmlExportProcessor() {}

    /** The choices made in the Export HTML dialog. */
    record Options(boolean embedImages, boolean embedSvg, boolean embedStyles,
                   boolean mathMl, boolean mermaidSvg, boolean convertLinks) {
        /** True when every option that removes an outside dependency is on. */
        boolean selfContained() {
            return embedImages && embedSvg && embedStyles && mathMl && mermaidSvg;
        }
    }

    /** Downloads a URL. Returns the body bytes, or null if the download failed. */
    interface Fetcher {
        byte[] fetch(String url);
    }

    // --- Images and SVG files ---

    private static final Pattern IMG_TAG = Pattern.compile("<img\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern SRC_ATTR = Pattern.compile("\\bsrc=\"([^\"]+)\"");
    private static final Pattern EMOJI_CLASS = Pattern.compile("\\bclass=\"(?:[^\"]*\\s)?emoji(?:\\s[^\"]*)?\"");
    private static final Pattern BITMAP_EXT = Pattern.compile("(?i)\\.(png|jpe?g|gif|webp|bmp|ico|avif)$");

    /**
     * Embeds images in the HTML body.
     * <ul>
     *   <li>With {@code bitmaps}, local PNG, JPEG, GIF, WebP and BMP files become Base64 data URIs.</li>
     *   <li>With {@code svgs}, SVG images, local or on the web, are inlined as {@code <svg>} markup
     *       with scripts and event handlers removed. A web image counts as SVG when its address
     *       ends in {@code .svg} or has no bitmap extension and the download is SVG (badges
     *       from services such as shields.io often have no extension).</li>
     * </ul>
     * Emoji images, existing data: URIs, and images that can't be found or read are left as they are.
     *
     * @param baseDir folder that relative image paths are resolved against, or null for an unsaved document
     * @param fetcher used to download web SVG images; may be null when {@code svgs} is false
     */
    static String embedImages(String html, File baseDir, boolean bitmaps, boolean svgs, Fetcher fetcher) {
        if (!bitmaps && !svgs) return html;
        Matcher m = IMG_TAG.matcher(html);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String tag = m.group();
            String replacement = tag;
            Matcher sm = SRC_ATTR.matcher(tag);
            if (sm.find() && !EMOJI_CLASS.matcher(tag).find()) {
                String src = unescapeAttr(sm.group(1));
                String lower = src.toLowerCase();
                if (lower.startsWith("http://") || lower.startsWith("https://")) {
                    if (svgs && fetcher != null && !BITMAP_EXT.matcher(urlPath(src)).find()) {
                        byte[] data = fetcher.fetch(src);
                        if (data != null) {
                            String svg = inlineSvg(new String(data, StandardCharsets.UTF_8), tag);
                            if (svg != null) replacement = svg;
                        }
                    }
                } else if (!lower.startsWith("data:")) {
                    File img = resolveLocal(src, baseDir);
                    String mime = img == null ? null : imageMimeType(img.getName());
                    try {
                        if (mime != null && img.isFile()) {
                            if ("image/svg+xml".equals(mime)) {
                                if (svgs) {
                                    String svg = inlineSvg(Files.readString(img.toPath(), StandardCharsets.UTF_8), tag);
                                    replacement = svg != null ? svg
                                            : replaceSrc(tag, sm, dataUri(mime, Files.readAllBytes(img.toPath())));
                                }
                            } else if (bitmaps) {
                                replacement = replaceSrc(tag, sm, dataUri(mime, Files.readAllBytes(img.toPath())));
                            }
                        }
                    } catch (IOException | RuntimeException ex) {
                        // Leave the original link in place
                    }
                }
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** Resolves a local image reference (relative path, absolute path, or file: URI). */
    private static File resolveLocal(String src, File baseDir) {
        try {
            String path;
            if (src.toLowerCase().startsWith("file:")) {
                path = new File(URI.create(src)).getPath();
            } else {
                path = java.net.URLDecoder.decode(src.replace("+", "%2B"), StandardCharsets.UTF_8);
            }
            File img = new File(path);
            if (!img.isAbsolute()) {
                if (baseDir == null) return null;
                img = new File(baseDir, path);
                if (!img.isFile() && baseDir.getName().toLowerCase().endsWith(".textbundle")) {
                    File inAssets = new File(new File(baseDir, "assets"), path);
                    if (inAssets.isFile()) img = inAssets;
                }
            }
            return img;
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static String replaceSrc(String tag, Matcher srcMatch, String newSrc) {
        return tag.substring(0, srcMatch.start(1)) + newSrc + tag.substring(srcMatch.end(1));
    }

    private static String dataUri(String mime, byte[] data) {
        return "data:" + mime + ";base64," + Base64.getEncoder().encodeToString(data);
    }

    /** Path part of a URL, without query or fragment. */
    private static String urlPath(String url) {
        try {
            String p = URI.create(url).getPath();
            return p != null ? p : "";
        } catch (RuntimeException ex) {
            return url.replaceFirst("[?#].*$", "");
        }
    }

    /**
     * Returns the SVG document as inline markup (XML prolog, DOCTYPE and comments removed,
     * scripts and event handlers stripped), carrying over width/height from the {@code <img>}
     * tag and making it responsive otherwise. Returns null if no usable root {@code <svg>}
     * element is found.
     */
    /** The sizing style given to an embedded SVG that has no requested size. */
    static final String DEFAULT_SVG_STYLE = "max-width:100%;height:auto";

    /** Class on SVG images inlined by export; lightbox.js opens elements with it. */
    static final String EMBEDDED_SVG_CLASS = "embedded-svg";

    static String inlineSvg(String svg, String imgTag) {
        String s = sanitizeSvg(svg.replaceFirst("^\\uFEFF", "")
                .replaceAll("(?s)<\\?xml.*?\\?>", "")
                .replaceAll("(?s)<!DOCTYPE.*?(\\[.*?\\])?\\s*>", "")
                .replaceAll("(?s)<!--.*?-->", "")
                .trim());
        Matcher root = Pattern.compile("(?s)^<svg\\b([^>]*)>").matcher(s);
        if (!root.find() || !s.toLowerCase().endsWith("</svg>")) return null;
        String attrs = root.group(1);
        boolean selfClosed = attrs.endsWith("/");
        if (selfClosed) attrs = attrs.substring(0, attrs.length() - 1);
        attrs = applyRequestedSize(attrs, requestedSize(imgTag, "width"), requestedSize(imgTag, "height"));
        Matcher alt = Pattern.compile("\\balt=\"([^\"]*)\"").matcher(imgTag);
        if (alt.find() && !attrs.contains("aria-label=")) {
            attrs += " role=\"img\" aria-label=\"" + alt.group(1) + "\"";
        }
        // Mark it as an image so the lightbox opens it on right-click, as it does for <img>
        Matcher cls = Pattern.compile("\\sclass=\"([^\"]*)\"").matcher(attrs);
        if (cls.find()) {
            attrs = attrs.substring(0, cls.start(1)) + EMBEDDED_SVG_CLASS + " " + cls.group(1) + attrs.substring(cls.end(1));
        } else {
            attrs += " class=\"" + EMBEDDED_SVG_CLASS + "\"";
        }
        return "<svg" + attrs + (selfClosed ? "/>" : ">") + s.substring(root.end());
    }

    private static final Pattern NUMBER_PX = Pattern.compile("\\s*(\\d+(?:\\.\\d+)?)\\s*(?:px)?\\s*");

    /** The size the {@code <img>} asked for, as CSS: from its attribute, or from its style. */
    private static String requestedSize(String imgTag, String name) {
        Matcher a = Pattern.compile("\\s" + name + "=\"([^\"]*)\"").matcher(imgTag);
        if (a.find()) {
            String v = a.group(1).trim();
            return NUMBER_PX.matcher(v).matches() ? NUMBER_PX.matcher(v).replaceAll("$1") + "px" : v;
        }
        Matcher st = Pattern.compile("\\sstyle=\"[^\"]*?(?<![-\\w])" + name + "\\s*:\\s*([^;\"]+)").matcher(imgTag);
        return st.find() ? st.group(1).trim() : null;
    }

    /** Value of an attribute in an attribute list, or null. */
    private static String attrValue(String attrs, String name) {
        Matcher m = Pattern.compile("(?<![-\\w:])" + name + "\\s*=\\s*[\"']([^\"']*)[\"']").matcher(attrs);
        return m.find() ? m.group(1) : null;
    }

    private static String removeAttr(String attrs, String name) {
        return attrs.replaceAll("\\s+" + name + "\\s*=\\s*(\"[^\"]*\"|'[^']*')", "");
    }

    /**
     * Sizes the root {@code <svg>} the way an {@code <img>} with the same width/height would be:
     * a viewBox is added from the SVG's own pixel size so it can scale, a size given for only one
     * side keeps the aspect ratio, and with no size the SVG keeps its own and shrinks to fit.
     */
    static String applyRequestedSize(String attrs, String reqW, String reqH) {
        double ownW = px(attrValue(attrs, "width"));
        double ownH = px(attrValue(attrs, "height"));
        String viewBox = attrValue(attrs, "viewBox");
        if (viewBox == null && ownW > 0 && ownH > 0) {
            viewBox = "0 0 " + fmt(ownW) + " " + fmt(ownH);
            attrs += " viewBox=\"" + viewBox + "\"";
        }
        double ratio = 0;
        if (viewBox != null) {
            String[] vb = viewBox.trim().split("[\\s,]+");
            if (vb.length == 4) {
                try {
                    double w = Double.parseDouble(vb[2]), h = Double.parseDouble(vb[3]);
                    if (w > 0 && h > 0) ratio = w / h;
                } catch (NumberFormatException ex) {
                    // no ratio
                }
            }
        }

        String style;
        if (reqW == null && reqH == null) {
            style = DEFAULT_SVG_STYLE;
        } else {
            attrs = removeAttr(removeAttr(attrs, "width"), "height");
            if (reqW != null && reqW.trim().endsWith("%") && reqH == null) {
                // A percentage stays an attribute, as on <img>: CSS (such as a figure row
                // making the image fill its figure) can then override it
                attrs += " width=\"" + reqW.trim() + "\"";
                String own = attrValue(attrs, "style");
                if (own != null) attrs = removeAttr(attrs, "style");
                return attrs + " style=\"" + (own != null ? own.trim().replaceAll(";\\s*$", "") + ";" : "")
                        + "height:auto\"";
            }
            String w = reqW, h = reqH;
            double wPx = px(reqW), hPx = px(reqH);
            if (w == null) w = ratio > 0 && hPx > 0 ? fmt(hPx * ratio) + "px" : "auto";
            if (h == null) h = ratio > 0 && wPx > 0 ? fmt(wPx / ratio) + "px" : "auto";
            style = "width:" + w + ";height:" + h;
        }
        String own = attrValue(attrs, "style");
        if (own != null) {
            attrs = removeAttr(attrs, "style");
            style = own.trim().replaceAll(";\\s*$", "") + ";" + style;
        }
        return attrs + " style=\"" + style + "\"";
    }

    /** A plain pixel length ({@code 40} or {@code 40px}) as a number, or 0. */
    private static double px(String v) {
        if (v == null) return 0;
        Matcher m = NUMBER_PX.matcher(v);
        return m.matches() ? Double.parseDouble(m.group(1)) : 0;
    }

    private static String fmt(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(Math.round(d * 100) / 100.0);
    }

    /**
     * Removes active content from SVG markup before it is placed in the page: {@code <script>}
     * elements, {@code on...} event handler attributes, and {@code javascript:} links. An
     * {@code <img>} would keep these inert, but inline markup runs in the page.
     */
    static String sanitizeSvg(String svg) {
        return svg.replaceAll("(?is)<script\\b.*?</script\\s*>", "")
                .replaceAll("(?is)<script\\b[^>]*/>", "")
                .replaceAll("(?i)\\s+on[a-z]+\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)", "")
                .replaceAll("(?i)((?:xlink:)?href\\s*=\\s*[\"'])\\s*javascript:[^\"']*", "$1#");
    }

    static String imageMimeType(String fileName) {
        String n = fileName.toLowerCase();
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".gif")) return "image/gif";
        if (n.endsWith(".svg")) return "image/svg+xml";
        if (n.endsWith(".webp")) return "image/webp";
        if (n.endsWith(".bmp")) return "image/bmp";
        return null;
    }

    // --- Emoji ---

    private static final Pattern FALLBACKS_ATTR = Pattern.compile("\\s+data-fallbacks=\"([^\"]*)\"");
    private static final Pattern ONERROR_ATTR = Pattern.compile("\\s+onerror=\"[^\"]*\"");

    /** Hosts that emoji images are downloaded from (Twemoji on jsDelivr, GitHub's emoji). */
    private static final List<String> EMOJI_URL_PREFIXES = List.of(
            "https://cdn.jsdelivr.net/gh/twitter/twemoji@",
            "https://github.githubassets.com/images/icons/emoji/");

    /**
     * Replaces each emoji image's web address with a data URI. The image's own address is
     * tried first, then its {@code data-fallbacks} addresses in order. Emoji whose image
     * can't be downloaded keep their web address and fallbacks.
     */
    static String embedEmoji(String html, Fetcher fetcher) {
        Matcher m = IMG_TAG.matcher(html);
        Map<String, List<String>> candidatesByTag = new LinkedHashMap<>();
        Set<String> urls = new LinkedHashSet<>();
        while (m.find()) {
            String tag = m.group();
            if (!EMOJI_CLASS.matcher(tag).find()) continue;
            List<String> candidates = emojiCandidates(tag);
            if (candidates.isEmpty()) continue;
            candidatesByTag.put(tag, candidates);
            urls.add(candidates.get(0));
        }
        if (candidatesByTag.isEmpty()) return html;

        // Download first choices in parallel; fallbacks are only tried for the few that fail.
        Map<String, byte[]> downloaded = fetchAll(urls, fetcher);

        Map<String, String> replacements = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> e : candidatesByTag.entrySet()) {
            String tag = e.getKey();
            for (String url : e.getValue()) {
                byte[] data = downloaded.containsKey(url) ? downloaded.get(url) : fetcher.fetch(url);
                downloaded.put(url, data);
                if (data == null || data.length == 0) continue;
                String mime = sniffImageMime(url, data);
                if (mime == null) continue;
                Matcher sm = SRC_ATTR.matcher(tag);
                if (!sm.find()) break;
                String t = replaceSrc(tag, sm, dataUri(mime, data));
                t = FALLBACKS_ATTR.matcher(t).replaceAll("");
                t = ONERROR_ATTR.matcher(t).replaceAll("");
                replacements.put(tag, t);
                break;
            }
        }

        m = IMG_TAG.matcher(html);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String r = replacements.get(m.group());
            m.appendReplacement(sb, Matcher.quoteReplacement(r != null ? r : m.group()));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** The emoji image's src followed by its fallbacks, limited to the known emoji hosts. */
    private static List<String> emojiCandidates(String tag) {
        List<String> list = new ArrayList<>();
        Matcher sm = SRC_ATTR.matcher(tag);
        if (sm.find()) list.add(unescapeAttr(sm.group(1)));
        Matcher fm = FALLBACKS_ATTR.matcher(tag);
        if (fm.find()) {
            for (String u : unescapeAttr(fm.group(1)).split("\\|")) {
                if (!u.isBlank()) list.add(u.trim());
            }
        }
        list.removeIf(u -> EMOJI_URL_PREFIXES.stream().noneMatch(u::startsWith));
        return list;
    }

    private static Map<String, byte[]> fetchAll(Set<String> urls, Fetcher fetcher) {
        Map<String, byte[]> out = new LinkedHashMap<>();
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(8, Math.max(1, urls.size())), r -> {
            Thread t = new Thread(r, "EmojiDownload");
            t.setDaemon(true);
            return t;
        });
        try {
            Map<String, Future<byte[]>> futures = new LinkedHashMap<>();
            for (String u : urls) futures.put(u, pool.submit(() -> fetcher.fetch(u)));
            for (Map.Entry<String, Future<byte[]>> e : futures.entrySet()) {
                try {
                    out.put(e.getKey(), e.getValue().get(60, java.util.concurrent.TimeUnit.SECONDS));
                } catch (Exception ex) {
                    out.put(e.getKey(), null);
                }
            }
        } finally {
            pool.shutdownNow();
        }
        return out;
    }

    /** MIME type of a downloaded emoji image, from its content (falling back to its address). */
    private static String sniffImageMime(String url, byte[] data) {
        if (data.length >= 8 && (data[0] & 0xFF) == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G') {
            return "image/png";
        }
        String head = new String(data, 0, Math.min(data.length, 512), StandardCharsets.UTF_8).trim();
        if (head.startsWith("<svg") || head.startsWith("<?xml")) return "image/svg+xml";
        return imageMimeType(urlPath(url));
    }

    // --- Downloading ---

    /** Largest download accepted for one image. */
    private static final int MAX_DOWNLOAD_BYTES = 10 * 1024 * 1024;

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    /**
     * Returns a fetcher that downloads over HTTP(S). If {@code cacheDir} is not null, emoji
     * images are cached there, since an emoji's address never changes its content.
     */
    static Fetcher httpFetcher(Path cacheDir) {
        return url -> {
            Path cached = null;
            boolean cacheable = cacheDir != null && EMOJI_URL_PREFIXES.stream().anyMatch(url::startsWith);
            if (cacheable) {
                cached = cacheDir.resolve(cacheName(url));
                try {
                    if (Files.isRegularFile(cached)) return Files.readAllBytes(cached);
                } catch (IOException ex) {
                    // Download again
                }
            }
            byte[] data = download(url);
            if (data != null && cached != null) {
                try {
                    Files.createDirectories(cacheDir);
                    Files.write(cached, data);
                } catch (IOException ex) {
                    // The cache is optional
                }
            }
            return data;
        };
    }

    private static byte[] download(String url) {
        try {
            URI uri = URI.create(url);
            String scheme = uri.getScheme();
            if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) return null;
            HttpRequest req = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(20))
                    .header("User-Agent", "PurplePlatypus")
                    .GET().build();
            HttpResponse<InputStream> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = resp.body()) {
                if (resp.statusCode() != 200) return null;
                byte[] data = in.readNBytes(MAX_DOWNLOAD_BYTES + 1);
                return data.length > MAX_DOWNLOAD_BYTES ? null : data;
            }
        } catch (IOException | RuntimeException ex) {
            return null;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /** File name for a cached download: the last path part, prefixed by a hash of the whole URL. */
    static String cacheName(String url) {
        String last = urlPath(url);
        last = last.substring(last.lastIndexOf('/') + 1).replaceAll("[^A-Za-z0-9._-]", "_");
        return Integer.toHexString(url.hashCode()) + "-" + last;
    }

    private static String unescapeAttr(String s) {
        return s.replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<")
                .replace("&gt;", ">").replace("&amp;", "&");
    }

    // --- Math and Mermaid conversion in a hidden WebView ---

    /**
     * Converts math to MathML and/or Mermaid diagrams to inline SVG by rendering the body in a
     * hidden JavaFX WebView with the bundled MathJax and Mermaid. Math is found by MathJax with
     * the same delimiters as the preview, and each formula is replaced by MathJax's MathML for
     * it. Each Mermaid code block is replaced by {@code <div class="mermaid">} holding the
     * rendered {@code <svg>}.
     * <p>
     * Must not be called on the JavaFX thread. On macOS it must not be called on the Swing
     * event thread either, because showing the hidden window calls back into it.
     *
     * @return the converted body, or null if JavaFX is unavailable or rendering failed
     */
    static String convertInWebView(String body, boolean mathMl, boolean mermaidSvg, boolean dark) {
        if (!mathMl && !mermaidSvg) return body;
        try {
            try {
                javafx.application.Platform.startup(() -> {});
            } catch (IllegalStateException e) {
                // Already running
            }
            javafx.application.Platform.setImplicitExit(false);
        } catch (Throwable t) {
            return null;
        }

        StringBuilder page = new StringBuilder();
        page.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\">");
        if (mathMl) {
            page.append("<script>MathJax = {")
                .append("tex: { inlineMath: [['\\\\(','\\\\)']], displayMath: [['$$','$$'], ['\\\\[','\\\\]']] },")
                .append("options: { skipHtmlTags: ['script','noscript','style','textarea','pre','code'] },")
                .append("svg: { fontCache: 'none' },")
                .append("startup: { typeset: false }")
                .append("};</script>");
            page.append("<script>").append(com.glowingcat.aichat.WebResources.mathjaxJs()).append("</script>");
        }
        if (mermaidSvg) {
            page.append("<script>").append(com.glowingcat.aichat.WebResources.mermaidJs()).append("</script>");
        }
        page.append("</head><body>").append(body).append("</body></html>");

        String script = "(function(){window.__ppDone=null;window.__ppErr=null;"
                + "var run=async function(){"
                + (mermaidSvg
                    ? "if(window.mermaid){mermaid.initialize({startOnLoad:false,theme:'" + (dark ? "dark" : "default") + "'});"
                      + "document.querySelectorAll('pre code.language-mermaid').forEach(function(el){"
                      + "var pre=el.parentElement;var div=document.createElement('div');"
                      + "div.className='mermaid';div.textContent=el.textContent;div.setAttribute('data-src',el.textContent);"
                      + "pre.parentElement.replaceChild(div,pre);});"
                      + "await mermaid.run({querySelector:'.mermaid',suppressErrors:true});}"
                    : "")
                + (mathMl
                    ? "if(window.MathJax){await MathJax.startup.promise;await MathJax.typesetPromise();"
                      + "Array.from(MathJax.startup.document.math).forEach(function(it){"
                      + "var root=it.typesetRoot;if(!root||!root.parentNode)return;"
                      + "var t=document.createElement('template');t.innerHTML=MathJax.startup.toMML(it.root);"
                      + "var node=t.content.firstElementChild;if(node)root.parentNode.replaceChild(node,root);});}"
                    : "")
                // Mermaid adds an empty tooltip element to the body; it isn't needed in the file
                + "document.querySelectorAll('.mermaidTooltip').forEach(function(e){e.remove();});"
                + "return document.body.innerHTML;};"
                + "run().then(function(h){window.__ppDone=h;},function(e){window.__ppErr=String(e&&e.message||e);});"
                + "})()";

        final String[] result = {null};
        final javafx.stage.Stage[] stageRef = {null};
        final javafx.animation.Timeline[] pollRef = {null};
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);

        javafx.application.Platform.runLater(() -> {
            try {
                javafx.scene.web.WebView webView = new javafx.scene.web.WebView();
                javafx.scene.web.WebEngine engine = webView.getEngine();
                // Mermaid measures text while laying out diagrams, which only works in a
                // shown window, so show it off-screen.
                javafx.stage.Stage stage = new javafx.stage.Stage(javafx.stage.StageStyle.TRANSPARENT);
                stageRef[0] = stage;
                stage.setX(-20000);
                stage.setY(-20000);
                // The window is off-screen; ignoring the mouse keeps a pointer event that
                // arrives while it closes from reaching the WebView (which throws on GTK).
                javafx.scene.layout.StackPane root = new javafx.scene.layout.StackPane(webView);
                root.setMouseTransparent(true);
                stage.setScene(new javafx.scene.Scene(root, 1200, 900));
                stage.show();

                engine.getLoadWorker().stateProperty().addListener((obs, oldState, newState) -> {
                    if (newState == javafx.concurrent.Worker.State.SUCCEEDED) {
                        try {
                            engine.executeScript(script);
                        } catch (Exception ex) {
                            latch.countDown();
                            return;
                        }
                        javafx.animation.Timeline poll = new javafx.animation.Timeline();
                        pollRef[0] = poll;
                        poll.getKeyFrames().add(new javafx.animation.KeyFrame(javafx.util.Duration.millis(200), ev -> {
                            try {
                                Object err = engine.executeScript("window.__ppErr");
                                Object done = engine.executeScript("window.__ppDone");
                                if (done instanceof String s) {
                                    result[0] = s;
                                    poll.stop();
                                    latch.countDown();
                                } else if (err instanceof String) {
                                    poll.stop();
                                    latch.countDown();
                                }
                            } catch (Exception ex) {
                                poll.stop();
                                latch.countDown();
                            }
                        }));
                        poll.setCycleCount(javafx.animation.Animation.INDEFINITE);
                        poll.play();
                    } else if (newState == javafx.concurrent.Worker.State.FAILED) {
                        latch.countDown();
                    }
                });
                engine.loadContent(page.toString());
            } catch (Exception e) {
                latch.countDown();
            }
        });

        try {
            latch.await(90, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            javafx.application.Platform.runLater(() -> {
                if (pollRef[0] != null) pollRef[0].stop();
                if (stageRef[0] != null) stageRef[0].close();
            });
        }
        return result[0];
    }
}
