/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import java.io.File;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extracts and classifies the links in a Markdown document and resolves the
 * ones that can be checked without network access (internal heading anchors and
 * local files). Web URL reachability is checked separately (off the EDT) by the
 * caller via {@link #isWebLinkReachable(String, int)}.
 * <p>
 * This class is deliberately free of Swing/UI dependencies so the extraction and
 * classification logic can be unit-tested.
 */
public final class LinkValidator {

    /** The kind of target a Markdown link points at. */
    public enum LinkType {
        /** Same-document heading anchor, e.g. {@code #section}. */
        ANCHOR,
        /** A local file path (relative or absolute), optionally with a {@code #fragment}. */
        LOCAL_FILE,
        /** A {@code http://} or {@code https://} web URL. */
        WEB,
        /** Anything else we don't validate (e.g. {@code mailto:}, {@code data:}). */
        OTHER
    }

    /** A single link found in the document. */
    public static final class MarkdownLink {
        /** Visible link text (may be empty). */
        public final String text;
        /** Raw href target as written in the source (percent-encoding preserved). */
        public final String target;
        /** Path portion of the target (target without any {@code #fragment}). */
        public final String path;
        /** Fragment portion (after {@code #}), or null if none. */
        public final String fragment;
        /** Whether the link was an image link ({@code ![...]}). */
        public final boolean image;
        /** Classified link type. */
        public final LinkType type;
        /** Character offset of the target within the document. */
        public final int offset;
        /** 1-based line number of the target. */
        public final int line;

        MarkdownLink(String text, String target, String path, String fragment,
                     boolean image, LinkType type, int offset, int line) {
            this.text = text;
            this.target = target;
            this.path = path;
            this.fragment = fragment;
            this.image = image;
            this.type = type;
            this.offset = offset;
            this.line = line;
        }
    }

    // Inline links and images: optional leading '!', [text](target). The target
    // group stops at the first ')' or whitespace, matching the lenient style used
    // elsewhere in the app.
    private static final Pattern INLINE_LINK = Pattern.compile(
            "(!?)\\[([^\\]]*)\\]\\(\\s*([^)\\s]+)(?:\\s+\"[^\"]*\")?\\s*\\)");

    // Autolinks: <https://example.com>
    private static final Pattern AUTOLINK = Pattern.compile(
            "<((?:https?)://[^>\\s]+)>");

    private LinkValidator() {}

    /**
     * Extracts all inline links, images, and autolinks from the given Markdown.
     *
     * @param markdown the document source
     * @return the links in document order
     */
    public static List<MarkdownLink> extractLinks(String markdown) {
        List<MarkdownLink> links = new ArrayList<>();
        if (markdown == null || markdown.isEmpty()) return links;

        Matcher m = INLINE_LINK.matcher(markdown);
        while (m.find()) {
            boolean image = !m.group(1).isEmpty();
            String text = m.group(2);
            String rawTarget = m.group(3).trim();
            int targetOffset = m.start(3);
            links.add(buildLink(text, rawTarget, image, targetOffset, markdown));
        }

        Matcher a = AUTOLINK.matcher(markdown);
        while (a.find()) {
            String rawTarget = a.group(1).trim();
            int targetOffset = a.start(1);
            links.add(buildLink(rawTarget, rawTarget, false, targetOffset, markdown));
        }
        return links;
    }

    private static MarkdownLink buildLink(String text, String rawTarget, boolean image,
                                          int targetOffset, String markdown) {
        String path = rawTarget;
        String fragment = null;
        int hash = rawTarget.indexOf('#');
        if (hash >= 0) {
            path = rawTarget.substring(0, hash);
            fragment = rawTarget.substring(hash + 1);
        }
        LinkType type = classify(rawTarget, path);
        int line = lineOf(markdown, targetOffset);
        return new MarkdownLink(text, rawTarget, path, fragment, image, type, targetOffset, line);
    }

    /** Classifies a raw href into a {@link LinkType}. */
    static LinkType classify(String rawTarget, String path) {
        String lower = rawTarget.toLowerCase();
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return LinkType.WEB;
        }
        // Pure fragment (no path) => same-document anchor.
        if (path.isEmpty() && rawTarget.startsWith("#")) {
            return LinkType.ANCHOR;
        }
        // Other URI schemes we don't validate: mailto:, tel:, data:, ftp:, etc.
        // Detect a scheme as "letters followed by ':' before any '/'".
        int colon = rawTarget.indexOf(':');
        int slash = rawTarget.indexOf('/');
        if (colon > 0 && (slash < 0 || colon < slash)) {
            String scheme = rawTarget.substring(0, colon);
            if (scheme.matches("[A-Za-z][A-Za-z0-9+.-]*")) {
                return LinkType.OTHER;
            }
        }
        // Protocol-relative URLs (//host/...) are web links we won't resolve locally.
        if (rawTarget.startsWith("//")) {
            return LinkType.OTHER;
        }
        return LinkType.LOCAL_FILE;
    }

    /** Returns the 1-based line number containing the given character offset. */
    static int lineOf(String text, int offset) {
        int line = 1;
        int limit = Math.min(offset, text.length());
        for (int i = 0; i < limit; i++) {
            if (text.charAt(i) == '\n') line++;
        }
        return line;
    }

    /**
     * Generates a heading anchor slug the same way the preview's
     * HeadingAnchorExtension does: lowercase, strip punctuation (keep letters,
     * digits, spaces, hyphens), trim, and replace runs of whitespace with hyphens.
     */
    public static String slug(String headingText) {
        return headingText.toLowerCase()
                .replaceAll("[^\\p{L}\\p{N}\\s-]", "")
                .trim()
                .replaceAll("\\s+", "-");
    }

    /** Collects the set of heading-anchor slugs defined in the given Markdown. */
    public static Set<String> collectHeadingSlugs(String markdown) {
        Set<String> slugs = new HashSet<>();
        if (markdown == null) return slugs;
        Pattern heading = Pattern.compile("(?m)^(#{1,6})\\s+(.+?)\\s*#*\\s*$");
        Matcher m = heading.matcher(markdown);
        while (m.find()) {
            slugs.add(slug(m.group(2).trim()));
        }
        return slugs;
    }

    /**
     * Resolves a local-file link path against a base directory, decoding
     * percent-encoding. Returns the resolved file (not guaranteed to exist).
     *
     * @param baseDir the directory of the document (may be null)
     * @param path    the link's path portion (no fragment)
     * @return the resolved File, or null if the path is empty
     */
    public static File resolveLocalFile(File baseDir, String path) {
        if (path == null || path.isEmpty()) return null;
        String decoded = path;
        try {
            decoded = URLDecoder.decode(path, StandardCharsets.UTF_8);
        } catch (Exception ignore) {
            // use raw path
        }
        File f = new File(decoded);
        if (!f.isAbsolute() && baseDir != null) {
            f = new File(baseDir, decoded);
        }
        return f;
    }

    /**
     * Returns true if the file exists but one or more path components differ in
     * case from the name actually stored on disk (only detectable on
     * case-insensitive file systems; elsewhere a mismatch means "not found").
     * Components whose directory cannot be listed are assumed to match.
     */
    public static boolean hasCaseMismatch(File file) {
        if (file == null) return false;
        File abs = file.getAbsoluteFile().toPath().normalize().toFile();
        while (abs != null && abs.getParentFile() != null) {
            File parent = abs.getParentFile();
            String[] names = parent.list();
            if (names != null) {
                String want = abs.getName();
                boolean exact = false;
                boolean ignoreCase = false;
                for (String n : names) {
                    if (n.equals(want)) { exact = true; break; }
                    if (n.equalsIgnoreCase(want)) ignoreCase = true;
                }
                if (!exact && ignoreCase) return true;
            }
            abs = parent;
        }
        return false;
    }

    /** Returns true if the given path looks like an HTML file by extension. */
    public static boolean isHtmlFile(String path) {
        if (path == null) return false;
        String lower = path.toLowerCase();
        return lower.endsWith(".html") || lower.endsWith(".htm");
    }

    /**
     * Rewrites an {@code .html}/{@code .htm} path to the corresponding
     * {@code .md} path (same base name and directory). Returns the input
     * unchanged if it is not an HTML path.
     */
    public static String htmlToMarkdownPath(String path) {
        if (!isHtmlFile(path)) return path;
        int dot = path.lastIndexOf('.');
        return path.substring(0, dot) + ".md";
    }

    /**
     * Resolves a local-file link, applying an {@code .html → .md} fallback: if
     * the link points at an {@code .html}/{@code .htm} file that does not exist
     * but a sibling {@code .md} file does, the Markdown file is returned instead.
     *
     * @param baseDir the document's directory (may be null)
     * @param path    the link's path portion (no fragment)
     * @return the file to use (existing when possible), or null if the path is empty.
     *         The returned file is not guaranteed to exist if neither candidate was found.
     */
    public static File resolveLocalFileWithHtmlFallback(File baseDir, String path) {
        File direct = resolveLocalFile(baseDir, path);
        if (direct == null) return null;
        if (direct.exists()) return direct;
        if (isHtmlFile(path)) {
            File md = resolveLocalFile(baseDir, htmlToMarkdownPath(path));
            if (md != null && md.exists()) return md;
        }
        return direct; // non-existent; caller reports the original path as missing
    }

    /**
     * Checks whether a same-document anchor resolves to a heading in the given slug set.
     */
    public static boolean anchorResolves(String fragment, Set<String> headingSlugs) {
        if (fragment == null || fragment.isEmpty()) return false;
        return headingSlugs.contains(fragment.toLowerCase());
    }

    /**
     * Reads a Markdown file and returns its heading slug set, for validating a
     * {@code other.md#section} cross-file fragment. Returns an empty set if the
     * file cannot be read.
     */
    public static Set<String> headingSlugsOf(File mdFile) {
        try {
            String content = new String(java.nio.file.Files.readAllBytes(mdFile.toPath()),
                    StandardCharsets.UTF_8);
            return collectHeadingSlugs(content);
        } catch (Exception e) {
            return new HashSet<>();
        }
    }

    /** Returns true if the given path looks like a Markdown file by extension. */
    public static boolean isMarkdownFile(String path) {
        String lower = path.toLowerCase();
        return lower.endsWith(".md") || lower.endsWith(".markdown");
    }

    private static final String BROWSER_UA =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/124.0 Safari/537.36 PurplePlatypus-LinkValidator";

    /**
     * Performs a lightweight reachability check for a web URL. Must be called off
     * the EDT. Tries an HTTP HEAD request, then a ranged GET if HEAD is refused or
     * reports an error. A status below 400 is reachable. 401 and 429 are also
     * treated as reachable: the server exists, it just won't serve this request.
     * Any other 4xx/5xx status, including every 403, is reported as unreachable.
     * Note: a 403 can be a false positive, since CDNs with bot protection
     * (Cloudflare, Akamai) reject non-browser clients even for pages that load
     * fine in a browser. Network/timeout errors return false.
     *
     * @param url            the web URL to check
     * @param timeoutMillis  per-request timeout
     * @return true if the server responded and the page appears to exist
     */
    public static boolean isWebLinkReachable(String url, int timeoutMillis) {
        return checkWebLink(url, timeoutMillis) == WebStatus.OK;
    }

    /** Outcome of a web link check. */
    public enum WebStatus {
        /** The server responded and the page appears to exist. */
        OK,
        /** Unreachable or an error status. */
        UNREACHABLE,
        /** A 403 from Cloudflare; may be a false positive (bot protection). */
        BLOCKED_CLOUDFLARE,
        /** A 403 from Akamai; may be a false positive (bot protection). */
        BLOCKED_AKAMAI
    }

    /**
     * Like {@link #isWebLinkReachable} but reports why a link failed, so a
     * 403 from a bot-blocking CDN can be labeled as a possible false positive.
     */
    public static WebStatus checkWebLink(String url, int timeoutMillis) {
        java.net.http.HttpClient client = java.net.http.HttpClient.newBuilder()
                .connectTimeout(java.time.Duration.ofMillis(timeoutMillis))
                .followRedirects(java.net.http.HttpClient.Redirect.NORMAL)
                .build();
        try {
            java.net.http.HttpResponse<Void> head = client.send(
                    request(url, timeoutMillis).method("HEAD",
                            java.net.http.HttpRequest.BodyPublishers.noBody()).build(),
                    java.net.http.HttpResponse.BodyHandlers.discarding());
            if (statusReachable(head)) return WebStatus.OK;
        } catch (Exception e) {
            // fall through to GET
        }
        try {
            java.net.http.HttpResponse<Void> get = client.send(
                    request(url, timeoutMillis).header("Range", "bytes=0-0").GET().build(),
                    java.net.http.HttpResponse.BodyHandlers.discarding());
            if (statusReachable(get)) return WebStatus.OK;
            return classifyFailure(get);
        } catch (Exception e) {
            return WebStatus.UNREACHABLE;
        }
    }

    private static WebStatus classifyFailure(java.net.http.HttpResponse<?> r) {
        if (r.statusCode() != 403) return WebStatus.UNREACHABLE;
        String server = r.headers().firstValue("server").orElse("").toLowerCase();
        if (server.contains("cloudflare") || r.headers().firstValue("cf-mitigated").isPresent()) {
            return WebStatus.BLOCKED_CLOUDFLARE;
        }
        if (server.startsWith("akamai")) return WebStatus.BLOCKED_AKAMAI;
        return WebStatus.UNREACHABLE;
    }

    private static java.net.http.HttpRequest.Builder request(String url, int timeoutMillis) {
        return java.net.http.HttpRequest.newBuilder()
                .uri(java.net.URI.create(url))
                .timeout(java.time.Duration.ofMillis(timeoutMillis))
                .header("User-Agent", BROWSER_UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                // Some CDNs (e.g. Akamai) return 403 to clients that omit this header.
                .header("Accept-Encoding", "gzip, deflate");
    }

    private static boolean statusReachable(java.net.http.HttpResponse<?> r) {
        int status = r.statusCode();
        // Note: AWS WAF answers non-browser clients with an empty 202 plus
        // "x-amzn-waf-action: challenge". Browsers solve that challenge and reach
        // the page, so a 202 counts as reachable like any other non-error status.
        if (status < 400) return true;
        if (status == 401 || status == 429) return true;
        return false; // including every 403, even Cloudflare/Akamai bot blocks
    }
}
