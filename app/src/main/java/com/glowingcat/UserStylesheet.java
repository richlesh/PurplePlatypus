/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The user's own stylesheet for the preview, HTML export, and PDF export. Its text is put in a
 * {@code <style>} block after the built-in styles, so it can override them (in dark mode the
 * page's {@code body} has the class {@code dark-mode}). Local {@code @import} rules are inlined,
 * because the page's base is the document's folder, not the stylesheet's.
 */
final class UserStylesheet {

    private UserStylesheet() {}

    private static final Map<String, String> CACHE = new ConcurrentHashMap<>();
    private static final Pattern URL = Pattern.compile("url\\(\\s*(['\"]?)([^)'\"\\s]+)\\1\\s*\\)", Pattern.CASE_INSENSITIVE);

    /** True if {@code path} names a readable file. */
    static boolean isUsable(String path) {
        return path != null && !path.isBlank() && new File(path).isFile();
    }

    /**
     * The stylesheet's CSS, or "" if no stylesheet is set or the file can't be read.
     *
     * @param absoluteUrls make relative {@code url(...)} references absolute, for pages that are
     *                     loaded from a string (the preview and PDF export); a saved HTML export
     *                     keeps them as written
     */
    static String css(String path, boolean absoluteUrls) {
        if (!isUsable(path)) return "";
        File file = new File(path).getAbsoluteFile();
        String key = file.getPath() + "|" + file.lastModified() + "|" + file.length() + "|" + absoluteUrls;
        String cached = CACHE.get(key);
        if (cached != null) return cached;
        try {
            String css = Files.readString(file.toPath(), StandardCharsets.UTF_8);
            css = DocumentExporter.inlineCssImports(css, file.getParentFile(), 0);
            if (absoluteUrls) css = absolutizeUrls(css, file.getParentFile());
            // A stylesheet can't end the style element it is in
            css = css.replaceAll("(?i)</style", "<\\\\/style");
            if (CACHE.size() > 20) CACHE.clear();
            CACHE.put(key, css);
            return css;
        } catch (IOException | RuntimeException ex) {
            return "";
        }
    }

    /** {@code url(images/a.png)} to {@code url("file:/.../images/a.png")}, relative to {@code dir}. */
    static String absolutizeUrls(String css, File dir) {
        if (dir == null) return css;
        URI base = dir.toPath().toUri();
        Matcher m = URL.matcher(css);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String ref = m.group(2);
            String replacement = m.group();
            if (!ref.matches("(?i)^[a-z][a-z0-9+.-]*:.*") && !ref.startsWith("//") && !ref.startsWith("#")) {
                try {
                    replacement = "url(\"" + base.resolve(ref) + "\")";
                } catch (IllegalArgumentException ex) {
                    // leave it as written
                }
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
