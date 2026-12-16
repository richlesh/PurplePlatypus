/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;
import com.glowingcat.aichat.WebResources;

import org.commonmark.Extension;
import org.commonmark.ext.autolink.AutolinkExtension;
import org.commonmark.ext.footnotes.FootnotesExtension;
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.ext.heading.anchor.HeadingAnchorExtension;
import org.commonmark.ext.image.attributes.ImageAttributesExtension;
import org.commonmark.ext.ins.InsExtension;
import org.commonmark.ext.task.list.items.TaskListItemsExtension;
import org.commonmark.ext.front.matter.YamlFrontMatterExtension;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.Arrays;
import java.util.List;

/**
 * A panel that renders Markdown as HTML using JavaFX WebView when available,
 * falling back to Swing's JEditorPane on platforms where WebView is not supported
 * (e.g. Windows ARM64).
 */
public class PreviewPanel extends JPanel {

    private final Parser parser;
    private final HtmlRenderer renderer;
    private String lastHtml = "";
    private java.io.File tempHtmlFile;

    // JavaFX WebView (primary renderer)
    private javafx.embed.swing.JFXPanel jfxPanel;
    private javafx.scene.web.WebEngine webEngine;
    private boolean useWebView = false;

    // Swing fallback renderer
    private JEditorPane editorPane;
    private JScrollPane scrollPane;

    // Scroll listener for synchronized scrolling
    private java.util.function.DoubleConsumer scrollListener;

    // Scroll ratio to restore after a WebView content reload (synchronized scrolling)
    private double pendingScrollRatio = -1;
    private java.util.function.DoubleSupplier scrollRatioSupplier;

    // Anchor id to scroll to once the next WebView page load completes.
    private String pendingAnchor = null;

    // Whether the WebView has completed its initial full page load
    private boolean webViewInitialLoadDone = false;
    // The last head/style content used, to detect when a full reload is needed
    private String lastHeadHtml = "";

    // Track which libraries were loaded in the current page to detect when a full reload is needed
    private boolean loadedMathJax = false;
    private boolean loadedHighlightJs = false;
    private boolean loadedMermaid = false;

    // Strong reference to prevent GC of the JavaScript bridge object
    private ScrollBridge scrollBridge;

    public PreviewPanel() {
        super(new BorderLayout());
        setBorder(BorderFactory.createTitledBorder(Messages.get("toolbar.preview.title")));

        List<Extension> extensions = Arrays.asList(
                TablesExtension.create(),
                StrikethroughExtension.create(),
                TaskListItemsExtension.create(),
                AutolinkExtension.create(),
                FootnotesExtension.create(),
                HeadingAnchorExtension.create(),
                ImageAttributesExtension.create(),
                InsExtension.create(),
                YamlFrontMatterExtension.create()
        );
        parser = Parser.builder().extensions(extensions).build();
        renderer = HtmlRenderer.builder()
                .extensions(extensions)
                .nodeRendererFactory(new FigureNodeRenderer.Factory(() -> renderBaseDir))
                .attributeProviderFactory(FigureNodeRenderer.AltAttributeProvider.FACTORY)
                .build();

        // Try to initialize JavaFX WebView; fall back to JEditorPane if it fails
        if (initWebView()) {
            useWebView = true;
        } else {
            initFallback();
        }
    }

    /**
     * Attempts to initialize JavaFX WebView. Returns true on success, false if
     * WebView is unavailable (e.g. Windows ARM64).
     */
    private boolean initWebView() {
        try {
            jfxPanel = new javafx.embed.swing.JFXPanel();
            add(jfxPanel, BorderLayout.CENTER);
            // Make sure a click in the preview moves Swing keyboard focus here, so that
            // Edit > Copy (Cmd/Ctrl+C) knows to copy the preview selection, not the editor's.
            jfxPanel.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override
                public void mousePressed(java.awt.event.MouseEvent e) {
                    jfxPanel.requestFocusInWindow();
                }
            });

            javafx.application.Platform.runLater(() -> {
                try {
                    javafx.scene.web.WebView webView = new javafx.scene.web.WebView();
                    webEngine = webView.getEngine();
                    // Intercept external link navigation via JavaScript (see load worker
                    // listener below) to avoid a full page reload that resets scroll position.
                    // As a safety net, the locationProperty listener still catches any navigation
                    // that slips through and cancels it by loading about:blank then restoring content.
                    webEngine.locationProperty().addListener((obs, oldUrl, newUrl) -> {
                        if (newUrl != null && (newUrl.startsWith("http://") || newUrl.startsWith("https://"))) {
                            // Cancel the navigation by executing history.back() which avoids a full reload
                            javafx.application.Platform.runLater(() -> {
                                webEngine.executeScript("history.back();");
                            });
                            com.glowingcat.aichat.BrowserLauncher.open(newUrl);
                        }
                    });
                    // Prevent the WebView from opening new windows (e.g. "Open Image in
                    // new Window" from the context menu), which locks up on Linux ARM64.
                    webView.getEngine().setCreatePopupHandler(features -> null);

                    javafx.scene.Scene scene = new javafx.scene.Scene(webView);
                    jfxPanel.setScene(scene);

                    // Register Java bridge for scroll callbacks from JavaScript
                    webEngine.getLoadWorker().stateProperty().addListener((obs, oldState, newState) -> {
                        if (newState == javafx.concurrent.Worker.State.SUCCEEDED) {
                            netscape.javascript.JSObject win = (netscape.javascript.JSObject) webEngine.executeScript("window");
                            scrollBridge = new ScrollBridge();
                            win.setMember("java", scrollBridge);
                            webViewInitialLoadDone = true;

                            // Render Mermaid diagrams on initial load
                            webEngine.executeScript(
                                "if(window.mermaid){document.querySelectorAll('pre code.language-mermaid').forEach(function(el){"
                                + "var pre=el.parentElement;var div=document.createElement('div');"
                                + "div.className='mermaid';div.textContent=el.textContent;div.setAttribute('data-src',el.textContent);"
                                + "pre.parentElement.replaceChild(div,pre);});"
                                + "mermaid.run();}");

                            // Restore scroll position after content reload (synchronized scrolling)
                            if (pendingScrollRatio >= 0) {
                                double ratio = pendingScrollRatio;
                                pendingScrollRatio = -1;
                                webEngine.executeScript(
                                    "window.scrollTo(0, (document.body.scrollHeight - window.innerHeight) * " + ratio + ");");
                            }

                            // Scroll to a pending anchor requested before this load finished
                            // (e.g. opening another .md file via a link with a #reference).
                            if (pendingAnchor != null) {
                                String a = pendingAnchor.replace("'", "\\'");
                                pendingAnchor = null;
                                webEngine.executeScript(
                                    "var el = document.getElementById('" + a + "'); if(el) el.scrollIntoView();");
                            }
                        }
                    });
                } catch (Throwable t) {
                    // WebView creation failed on the FX thread — switch to fallback
                    SwingUtilities.invokeLater(() -> {
                        remove(jfxPanel);
                        jfxPanel = null;
                        useWebView = false;
                        initFallback();
                        revalidate();
                        repaint();
                    });
                }
            });
            return true;
        } catch (Throwable t) {
            // JFXPanel or Platform init failed entirely
            if (jfxPanel != null) {
                remove(jfxPanel);
                jfxPanel = null;
            }
            return false;
        }
    }

    /**
     * Initializes the Swing JEditorPane fallback renderer.
     */
    private void initFallback() {
        editorPane = new JEditorPane();
        editorPane.setContentType("text/html");
        editorPane.setEditable(false);
        editorPane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        editorPane.addHyperlinkListener(e -> {
            if (e.getEventType() == javax.swing.event.HyperlinkEvent.EventType.ACTIVATED) {
                String desc = e.getDescription();
                if (desc != null && desc.startsWith("#")) {
                    // Internal anchor link — navigate to the heading in the source
                    if (anchorNavigationCallback != null) {
                        anchorNavigationCallback.accept(desc.substring(1));
                    }
                } else if (desc != null && desc.matches("^(?![a-zA-Z][a-zA-Z0-9+.-]*:)(?!//).+")) {
                    // GitHub-style relative Markdown (or .html with .md fallback) link
                    if (mdLinkNavigationCallback != null) {
                        mdLinkNavigationCallback.accept(desc);
                    }
                } else {
                    if (e.getURL() != null) {
                        com.glowingcat.aichat.BrowserLauncher.open(e.getURL().toString());
                    }
                }
            }
        });
        scrollPane = new JScrollPane(editorPane);
        add(scrollPane, BorderLayout.CENTER);

        // Notify the user that preview functionality is reduced
        SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(
                SwingUtilities.getWindowAncestor(this),
                "JavaFX WebView is not supported on this platform.\n"
                + "The preview will use a basic HTML renderer with reduced functionality\n"
                + "(no advanced CSS styling or MathJax support).",
                "Preview — Reduced Functionality",
                JOptionPane.INFORMATION_MESSAGE));
    }

    /**
     * Returns the JavaFX WebEngine used for rendering, or null if using fallback.
     */
    public javafx.scene.web.WebEngine getWebEngine() {
        return webEngine;
    }

    /**
     * Forces the next updatePreview call to do a full page reload instead of an
     * incremental body update. Call this when preferences (fonts, etc.) change
     * or when a new file is opened (base URL changes).
     */
    public void forceFullReload() {
        webViewInitialLoadDone = false;
    }

    /**
     * Cache-busting token appended to local stylesheet, script and image URLs after a
     * Shift-click on Reload; 0 until the first such reload. It stays set so later
     * incremental updates keep using the fresh URLs instead of WebView's cached copies.
     */
    private long resourceVersion = 0;

    /**
     * Forces a full reload that also re-reads linked local .css, .js and image files from
     * disk, by giving their URLs a new query string that WebView hasn't cached.
     */
    public void reloadLinkedResources() {
        resourceVersion = System.currentTimeMillis();
        forceFullReload();
    }

    private static final java.util.regex.Pattern RESOURCE_TAG = java.util.regex.Pattern.compile(
            "(?i)<(?:img|script|link|source|video|audio)\\b[^>]*>");
    private static final java.util.regex.Pattern RESOURCE_ATTR = java.util.regex.Pattern.compile(
            "(?i)(?<![-\\w])((?:src|href)\\s*=\\s*\")([^\"]*)(\")");
    private static final java.util.regex.Pattern STYLE_BLOCK = java.util.regex.Pattern.compile(
            "(?is)(<style\\b[^>]*>)(.*?)(</style>)");
    private static final java.util.regex.Pattern CSS_IMPORT_URL = java.util.regex.Pattern.compile(
            "(?i)(@import\\s+(?:url\\(\\s*)?['\"]?)([^'\")\\s]+)");

    /** Adds the cache-busting token to local resource URLs in tags and {@code @import} rules. */
    static String bustLocalUrls(String html, long version) {
        java.util.regex.Matcher tag = RESOURCE_TAG.matcher(html);
        StringBuilder sb = new StringBuilder();
        while (tag.find()) {
            java.util.regex.Matcher attr = RESOURCE_ATTR.matcher(tag.group());
            StringBuilder t = new StringBuilder();
            while (attr.find()) {
                attr.appendReplacement(t, java.util.regex.Matcher.quoteReplacement(
                        attr.group(1) + bustUrl(attr.group(2), version) + attr.group(3)));
            }
            attr.appendTail(t);
            tag.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(t.toString()));
        }
        tag.appendTail(sb);
        java.util.regex.Matcher style = STYLE_BLOCK.matcher(sb.toString());
        StringBuilder out = new StringBuilder();
        while (style.find()) {
            java.util.regex.Matcher imp = CSS_IMPORT_URL.matcher(style.group(2));
            StringBuilder css = new StringBuilder();
            while (imp.find()) {
                imp.appendReplacement(css, java.util.regex.Matcher.quoteReplacement(
                        imp.group(1) + bustUrl(imp.group(2), version)));
            }
            imp.appendTail(css);
            style.appendReplacement(out, java.util.regex.Matcher.quoteReplacement(
                    style.group(1) + css + style.group(3)));
        }
        style.appendTail(out);
        return out.toString();
    }

    /** Appends {@code ppv=<version>} to a local URL; remote, data: and fragment-only URLs are unchanged. */
    static String bustUrl(String url, long version) {
        if (url.isEmpty() || url.startsWith("#") || url.startsWith("//")) return url;
        if (url.matches("(?i)^[a-z][a-z0-9+.-]*:.*") && !url.regionMatches(true, 0, "file:", 0, 5)) return url;
        int hash = url.indexOf('#');
        String base = hash >= 0 ? url.substring(0, hash) : url;
        String frag = hash >= 0 ? url.substring(hash) : "";
        return base + (base.contains("?") ? "&" : "?") + "ppv=" + version + frag;
    }

    /**
     * Updates the preview with the given markdown text.
     */
    public void updatePreview(String markdown, File currentFile, Preferences preferences) {
        // Pre-process: encode spaces in image/link URLs
        java.util.regex.Pattern mdLinkPattern = java.util.regex.Pattern.compile(
                "(!?\\[[^\\]]*\\]\\()([^)]+)(\\))");
        java.util.regex.Matcher mdMatcher = mdLinkPattern.matcher(markdown);
        StringBuilder mdSb = new StringBuilder();
        while (mdMatcher.find()) {
            String url = mdMatcher.group(2);
            if (!url.startsWith("http://") && !url.startsWith("https://") && url.contains(" ")) {
                url = url.replace(" ", "%20");
            }
            mdMatcher.appendReplacement(mdSb,
                    java.util.regex.Matcher.quoteReplacement(mdMatcher.group(1) + url + mdMatcher.group(3)));
        }
        mdMatcher.appendTail(mdSb);
        markdown = mdSb.toString();

        // Convert grid/Pandoc-style tables to GFM pipe tables
        markdown = convertGridTables(markdown);

        // Convert LaTeX-style math delimiters to dollar-sign delimiters before parsing
        // \(...\) → $...$ (inline math) — single line only
        markdown = markdown.replaceAll("\\\\\\(\\s*(.+?)\\s*\\\\\\)", "\\$$1\\$");
        // \[...\] → $$...$$ (display math) — may span lines
        markdown = markdown.replaceAll("(?s)\\\\\\[(.+?)\\\\\\]", "\\$\\$$1\\$\\$");

        // Apply GFM extras that aren't CommonMark extensions: emoji shortcodes (:tada:) and
        // ~subscript~ / ^superscript^ syntax, before parsing.
        markdown = com.glowingcat.aichat.MarkdownExtras.preprocessMarkdown(markdown);
        String parsedMarkdown = com.glowingcat.aichat.MarkdownExtras.protectEscapedDollars(markdown);

        Node document = parser.parse(parsedMarkdown);
        renderBaseDir = (currentFile != null) ? currentFile.getParentFile() : null;
        String html = renderer.render(document);

        // Convert GitHub-style alert blockquotes (> [!NOTE] etc.) into styled callout divs.
        html = com.glowingcat.aichat.MarkdownExtras.postProcessHtml(html);

        // $...$ pairs that follow the Pandoc rule become \(...\) for MathJax; other $ stay text
        html = com.glowingcat.aichat.MarkdownExtras.markInlineMath(html);

        // Mark links where the display text matches the href URL so that
        // @media print CSS can skip appending the URL after them
        html = markUrlLinks(html);

        // Resolve relative image paths to absolute file:// URLs
        if (currentFile != null && currentFile.getParentFile() != null) {
            File baseDir = currentFile.getParentFile();
            File assetsDir = new File(baseDir, "assets");
            boolean isTextBundle = baseDir.getName().toLowerCase().endsWith(".textbundle");
            java.util.regex.Pattern imgPattern = java.util.regex.Pattern.compile(
                    "(<img[^>]+src=\")([^\"]+)(\"[^>]*>)");
            java.util.regex.Matcher matcher = imgPattern.matcher(html);
            StringBuilder sb = new StringBuilder();
            while (matcher.find()) {
                String originalSrc = matcher.group(2);
                String src = originalSrc;
                if (!src.startsWith("http://") && !src.startsWith("https://")
                        && !src.startsWith("data:") && !src.startsWith("file://")) {
                    String decodedSrc = src.replace("%20", " ");
                    File imgFile = new File(baseDir, decodedSrc);
                    if (!imgFile.exists() && isTextBundle && assetsDir.exists()) {
                        File inAssets = new File(assetsDir, decodedSrc);
                        if (inAssets.exists()) imgFile = inAssets;
                    }
                    src = imgFile.toURI().toString();
                }
                // Keep the author's original (relative) path so "Copy Markdown" from the
                // preview can reproduce it instead of the absolute file:// URL.
                String origAttr = src.equals(originalSrc) ? "" : "\" data-md-src=\"" + originalSrc;
                matcher.appendReplacement(sb,
                        java.util.regex.Matcher.quoteReplacement(matcher.group(1) + src + origAttr + matcher.group(3)));
            }
            matcher.appendTail(sb);
            html = sb.toString();
        }

        // Replace non-BMP characters (emoji) with Twemoji SVG images
        html = com.glowingcat.aichat.EmojiReplacer.replaceEmoji(html);

        // After a Shift-click on Reload, give local resources fresh URLs so they're re-read
        if (resourceVersion > 0) {
            html = bustLocalUrls(html, resourceVersion);
        }

        String styledHtml = getStyledHtml(html, currentFile, preferences, false, markdown);
        lastHtml = styledHtml;

        // Detect which libraries are needed
        boolean needsMathJax = markdown.contains("$");
        boolean needsMermaid = markdown.contains("```mermaid");
        boolean needsHighlightJs = java.util.regex.Pattern.compile("```(?!mermaid)\\w").matcher(markdown).find();

        if (useWebView) {
            final String bodyContent = html;
            final String fullHtml = styledHtml;
            // Check if a full reload is needed because new libraries are required
            final boolean forceReload = (needsMathJax && !loadedMathJax)
                    || (needsHighlightJs && !loadedHighlightJs)
                    || (needsMermaid && !loadedMermaid);
            // Capture scroll ratio on the EDT before switching to the FX thread
            final double scrollRatio = (scrollRatioSupplier != null) ? scrollRatioSupplier.getAsDouble() : -1;
            // Update loaded state
            if (needsMathJax) loadedMathJax = true;
            if (needsHighlightJs) loadedHighlightJs = true;
            if (needsMermaid) loadedMermaid = true;
            javafx.application.Platform.runLater(() -> {
                if (webEngine != null) {
                    // After the initial page load, update only the body via JavaScript
                    // to avoid resetting scroll position (which causes flashing)
                    if (webViewInitialLoadDone && !forceReload) {
                        String escaped = bodyContent
                                .replace("\\", "\\\\")
                                .replace("'", "\\'")
                                .replace("\n", "\\n")
                                .replace("\r", "\\r")
                                .replace("</", "<\\/");
                        webEngine.executeScript("document.body.innerHTML = '" + escaped + "';");
                        webEngine.executeScript("if(window.ppCaptions) ppCaptions();");
                        // Render Mermaid diagrams (before hljs so they don't get highlighted)
                        webEngine.executeScript(
                            "if(window.mermaid){document.querySelectorAll('pre code.language-mermaid').forEach(function(el){"
                            + "var pre=el.parentElement;var div=document.createElement('div');"
                            + "div.className='mermaid';div.textContent=el.textContent;div.setAttribute('data-src',el.textContent);"
                            + "pre.parentElement.replaceChild(div,pre);});"
                            + "mermaid.run();}");
                        // Re-highlight code blocks (skip mermaid)
                        webEngine.executeScript(
                            "if(window.hljs){document.querySelectorAll('pre code').forEach(function(el){hljs.highlightElement(el);});}");
                        // Re-typeset MathJax if present
                        webEngine.executeScript(
                            "if(window.MathJax && MathJax.typesetPromise) MathJax.typesetPromise();");
                    } else {
                        // First load or forced reload: write the full page (head + body)
                        // to establish styles, scripts, and the scroll event listener
                        pendingScrollRatio = scrollRatio;
                        try {
                            if (tempHtmlFile == null) {
                                tempHtmlFile = java.io.File.createTempFile("purpleplatypus_preview", ".html");
                                tempHtmlFile.deleteOnExit();
                            }
                            java.nio.file.Files.writeString(tempHtmlFile.toPath(), fullHtml, java.nio.charset.StandardCharsets.UTF_8);
                            webViewInitialLoadDone = false;
                            webEngine.load(tempHtmlFile.toURI().toString());
                        } catch (Exception ex) {
                            webEngine.loadContent(fullHtml);
                        }
                    }
                }
            });
        } else if (editorPane != null) {
            // Fallback: render in JEditorPane (limited CSS support, no MathJax)
            // Rewrite img tags with explicit pixel width (70% of panel) since
            // JEditorPane doesn't support CSS max-width percentages
            String fallbackHtml = styledHtml;
            int imgWidth = (int) (editorPane.getWidth() * 0.70);
            if (imgWidth > 100) {
                fallbackHtml = fallbackHtml.replaceAll(
                        "(<img\\b[^>]*?)(/?>)",
                        "$1 width=\"" + imgWidth + "\"$2");
            }
            int caretPos = editorPane.getCaretPosition();
            editorPane.setText(fallbackHtml);
            try {
                editorPane.setCaretPosition(Math.min(caretPos, editorPane.getDocument().getLength()));
            } catch (Exception ex) {
                editorPane.setCaretPosition(0);
            }
        }
    }

    /**
     * Builds styled HTML from the given body content.
     * When called for export, includes all libraries (MathJax, highlight.js, mermaid).
     */
    public static String getStyledHtml(String bodyHtml, File currentFile, Preferences preferences, boolean forExport) {
        return getStyledHtml(bodyHtml, currentFile, preferences, forExport, null);
    }

    /**
     * Builds styled HTML from the given body content.
     * When markdown source is provided, conditionally includes libraries based on content.
     * When forExport is true or markdown is null, includes all libraries.
     */
    public static String getStyledHtml(String bodyHtml, File currentFile, Preferences preferences, boolean forExport, String markdown) {
        return getStyledHtml(bodyHtml, currentFile, preferences, forExport, markdown, false, false);
    }

    /**
     * Builds styled HTML, as {@link #getStyledHtml(String, File, Preferences, boolean, String)},
     * with two HTML export options.
     *
     * @param mathConverted the body's math is already MathML, so MathJax is not included
     * @param offline       leave out links to CDN scripts (the bundled copies are embedded instead)
     */
    public static String getStyledHtml(String bodyHtml, File currentFile, Preferences preferences, boolean forExport,
                                String markdown, boolean mathConverted, boolean offline) {
        // Replace keyboard/symbol glyphs (⌘ ⇧ ⌥ ⌃ etc.) with inline SVG so they survive
        // JavaFX WebView's print/PDF pipeline, which does not perform on-screen font fallback.
        bodyHtml = com.glowingcat.aichat.SymbolReplacer.replaceSymbols(bodyHtml);
        String fontFamily = preferences != null ? preferences.getPreviewFontFamily() : "SansSerif";
        int fontSize = preferences != null ? preferences.getPreviewFontSize() : 14;
        String codeFontFamily = preferences != null ? preferences.getPreviewCodeFontFamily() : "Monospaced";
        int codeFontSize = preferences != null ? preferences.getPreviewCodeFontSize() : 13;

        String baseTag = "";
        if (!forExport && currentFile != null && currentFile.getParentFile() != null) {
            try {
                baseTag = "<base href=\"" + currentFile.getParentFile().toURI().toURL() + "\">";
            } catch (Exception ex) {
                // Ignore
            }
        }

        String selColor = preferences != null ? preferences.getSelectionColor() : "#B482FF";

        boolean dark = preferences != null && preferences.isDarkMode();

        // Detect which libraries are needed based on markdown content
        boolean needsMathJax;
        boolean needsHighlightJs;
        boolean needsMermaid;
        if (markdown == null) {
            // When markdown is unavailable, include everything
            needsMathJax = true;
            needsHighlightJs = true;
            needsMermaid = true;
        } else {
            needsMathJax = markdown.contains("$");
            needsMermaid = markdown.contains("```mermaid");
            // Needs highlight.js if there's a fenced code block that isn't mermaid
            needsHighlightJs = java.util.regex.Pattern.compile("```(?!mermaid)\\w").matcher(markdown).find();
        }
        // In exports, decide from the rendered HTML so text that merely mentions ```mermaid
        // doesn't pull in the Mermaid library.
        if (forExport) {
            needsMermaid = bodyHtml.contains("language-mermaid");
        }
        if (mathConverted) {
            needsMathJax = false;
        }
        // The lightbox enlarges images and Mermaid diagrams. Exports only need it when the
        // document has one of those (emoji and keyboard-symbol images don't count).
        boolean needsLightbox = !forExport || needsMermaid || hasContentImages(bodyHtml);

        String title = "";
        if (currentFile != null) {
            title = currentFile.getName();
        }

        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE html><html><head>");
        sb.append("<title>").append(title).append("</title>");
        sb.append("<meta http-equiv=\"content-type\" content=\"text/html; charset=utf-8\">");
        sb.append(baseTag);
        // An export can leave out every PurplePlatypus style, so that only the user's own
        // stylesheet (added last, below) applies
        final boolean ownStyles = preferences == null || !preferences.isBuiltinStyleOmitted();
        if (ownStyles) {
            sb.append("<style>").append(baseCss(fontFamily, fontSize, codeFontFamily, codeFontSize, selColor))
                    .append("</style>");
            sb.append("<style>").append(loadPreviewCss(dark)).append("</style>");
            // Emoji image styles
            sb.append("<style>").append(com.glowingcat.aichat.EmojiReplacer.emojiCss()).append("</style>");
        }
        // Emoji image fallback handler (Twemoji -> GitHub) used by onerror="emojiFallback(this)"
        sb.append("<script>").append(com.glowingcat.aichat.EmojiReplacer.emojiFallbackScript()).append("</script>");
        if (ownStyles) {
            // Keyboard symbol image styles (dark-mode inversion)
            sb.append("<style>").append(com.glowingcat.aichat.SymbolReplacer.symbolCss()).append("</style>");
        }

        if (needsHighlightJs) {
            if (forExport) {
                if (ownStyles) sb.append("<style>").append(WebResources.highlightCss(dark)).append("</style>");
                sb.append("<script>").append(WebResources.highlightJs()).append("</script>");
                if (!offline) {
                    sb.append("<script src=\"https://cdn.jsdelivr.net/gh/highlightjs/cdn-release@11/build/highlight.min.js\"></script>");
                    // The CDN build doesn't know the Codegen and CPUSim64 languages, so add their definitions
                    sb.append("<script>").append(WebResources.highlightExtraLanguagesJs()).append("</script>");
                }
            } else {
                if (ownStyles) sb.append("<style>").append(WebResources.highlightCss(dark)).append("</style>");
                sb.append("<script>").append(WebResources.highlightJs()).append("</script>");
            }
        }
        if (needsMermaid) {
            if (forExport) {
                sb.append("<script src=\"https://cdn.jsdelivr.net/npm/mermaid@11.16.1/dist/mermaid.min.js\"></script>");
            } else {
                sb.append("<script>").append(WebResources.mermaidJs()).append("</script>");
            }
        }
        if (needsMathJax) {
            sb.append("<script>");
            sb.append("MathJax = {");
            sb.append("  tex: { inlineMath: [['\\\\(','\\\\)']], displayMath: [['$$','$$'], ['\\\\[','\\\\]']] },");
            sb.append("  options: { skipHtmlTags: ['script','noscript','style','textarea','pre','code'] },");
            sb.append("  svg: { fontCache: 'global' }");
            sb.append("};");
            sb.append("</script>");
            if (forExport) {
                sb.append("<script src=\"https://cdn.jsdelivr.net/npm/mathjax@3/es5/tex-svg.js\" async></script>");
            } else {
                sb.append("<script>").append(WebResources.mathjaxJs()).append("</script>");
            }
        }

        sb.append("<script>");
        if (needsMermaid) {
            sb.append("if(window.mermaid){mermaid.initialize({startOnLoad: false, theme: '").append(dark ? "dark" : "default").append("'});}");
        }
        sb.append("document.addEventListener('DOMContentLoaded', function(){");
        if (needsMermaid) {
            sb.append("if(window.mermaid){document.querySelectorAll('pre code.language-mermaid').forEach(function(el){");
            sb.append("var pre=el.parentElement;var div=document.createElement('div');");
            sb.append("div.className='mermaid';div.textContent=el.textContent;div.setAttribute('data-src',el.textContent);");
            sb.append("pre.parentElement.replaceChild(div,pre);});");
            sb.append("mermaid.run();}");
        }
        if (needsHighlightJs) {
            sb.append("if(window.hljs){hljs.highlightAll();}");
        }
        sb.append("});");
        sb.append("</script>");

        if (!forExport) {
            sb.append("<script>window.addEventListener('scroll', function() {");
            sb.append("  var ratio = window.scrollY / Math.max(1, document.body.scrollHeight - window.innerHeight);");
            sb.append("  if(window.java) window.java.onScroll(ratio);");
            sb.append("});");
            sb.append("document.addEventListener('click', function(e) {");
            sb.append("  var a = e.target.closest('a');");
            sb.append("  if(!a) return;");
            sb.append("  var raw = a.getAttribute('href');");
            sb.append("  if(a.href && (a.href.startsWith('http://') || a.href.startsWith('https://'))) {");
            sb.append("    e.preventDefault();");
            sb.append("    if(window.java) window.java.openLink(a.href);");
            sb.append("  } else if(raw && raw.startsWith('#')) {");
            sb.append("    e.preventDefault();");
            sb.append("    if(window.java) window.java.navigateToAnchor(raw.substring(1));");
            sb.append("  } else if(raw && !/^[a-zA-Z][a-zA-Z0-9+.-]*:/.test(raw) && !raw.startsWith('//')) {");
            sb.append("    e.preventDefault();");
            sb.append("    if(window.java) window.java.openMarkdownLink(raw);");
            sb.append("  }");
            sb.append("});</script>");
            // Right-click on selected text: Copy Markdown / Copy HTML / Find in Source menu
            sb.append("<script>").append(SELECTION_SCRIPT).append("</script>");
            // Alt-text captions for images wider than 128px
            sb.append("<script>").append(CAPTIONS_SCRIPT).append("</script>");
        }

        // Lightbox for images and Mermaid diagrams (right-click to enlarge)
        // (it is built from its own styles, so it is left out together with them)
        if (needsLightbox && ownStyles) {
            sb.append("<style>").append(WebResources.lightboxCss()).append("</style>");
            sb.append("<script>").append(WebResources.lightboxJs()).append("</script>");
        }

        // The user's own stylesheet comes last so it can override everything above
        String userCss = UserStylesheet.css(preferences != null ? preferences.getPreviewStylesheet() : "", !forExport);
        if (!userCss.isEmpty()) {
            sb.append("<style id=\"pp-user-stylesheet\">").append(userCss).append("</style>");
        }

        sb.append("</head><body dir=\"auto\"").append(dark ? " class=\"dark-mode\"" : "").append(">").append(bodyHtml).append("</body></html>");
        return sb.toString();
    }

    private static final java.util.regex.Pattern CONTENT_IMAGE = java.util.regex.Pattern.compile(
            "(?i)<svg\\b|<img\\b(?![^>]*\\bclass=\"(?:emoji|kbd-symbol)\\b)[^>]*>");

    /**
     * Returns true if the HTML has a real image: an {@code <img>} that isn't an emoji or
     * keyboard-symbol glyph, or an inline {@code <svg>} (from Embed Images).
     */
    static boolean hasContentImages(String html) {
        return html != null && CONTENT_IMAGE.matcher(html).find();
    }

    /**
     * Requests keyboard focus for the preview component so that menu
     * accelerators (e.g. "Go Back") remain available after an internal link
     * jump. Focuses the WebView host panel when using JavaFX, or the fallback
     * renderer otherwise.
     */
    public void requestPreviewFocus() {
        SwingUtilities.invokeLater(() -> {
            if (useWebView && jfxPanel != null) {
                jfxPanel.requestFocusInWindow();
            } else if (editorPane != null) {
                editorPane.requestFocusInWindow();
            }
        });
    }

    /**
     * Scrolls the preview to a given ratio (0.0 = top, 1.0 = bottom).
     * Uses JavaScript for WebView or JScrollPane for the fallback renderer.
     */
    public void scrollToRatio(double ratio) {
        if (useWebView && webEngine != null) {
            javafx.application.Platform.runLater(() -> {
                webEngine.executeScript(
                    "window.scrollTo(0, (document.body.scrollHeight - window.innerHeight) * " + ratio + ");");
            });
        } else if (scrollPane != null) {
            JScrollBar vBar = scrollPane.getVerticalScrollBar();
            int max = vBar.getMaximum() - vBar.getVisibleAmount();
            if (max > 0) {
                vBar.setValue((int) (max * ratio));
            }
        }
    }

    /**
     * Scrolls the preview to the element with the given anchor ID.
     */
    public void scrollToAnchor(String anchor) {
        if (anchor == null || anchor.isEmpty()) return;
        String escaped = anchor.replace("'", "\\'");
        if (useWebView && webEngine != null) {
            javafx.application.Platform.runLater(() -> {
                webEngine.executeScript(
                    "var el = document.getElementById('" + escaped + "'); if(el) el.scrollIntoView({behavior:'smooth'});");
            });
        } else if (scrollPane != null && editorPane != null) {
            // Fallback: try to find the anchor element and scroll to it
            // JEditorPane supports scrollToReference for named anchors
            editorPane.scrollToReference(anchor);
        }
    }

    /**
     * Scrolls the preview to the given anchor id, deferring until the current
     * page load has completed if the WebView is still rendering (e.g. right
     * after opening a different Markdown file via a link with a #reference).
     */
    public void scrollToAnchorWhenReady(String anchor) {
        if (anchor == null || anchor.isEmpty()) return;
        if (useWebView && webEngine != null) {
            if (webViewInitialLoadDone) {
                // Content is already rendered — scroll immediately.
                scrollToAnchor(anchor);
            } else {
                // Defer: the load-worker SUCCEEDED handler will honor this.
                pendingAnchor = anchor;
            }
        } else if (scrollPane != null && editorPane != null) {
            // Fallback renders synchronously; scroll on the next EDT tick.
            final String a = anchor;
            SwingUtilities.invokeLater(() -> editorPane.scrollToReference(a));
        }
    }

    /**
     * Sets a listener that will be called with the scroll ratio (0.0-1.0)
     * when the user scrolls the preview pane.
     */
    public void setScrollListener(java.util.function.DoubleConsumer listener) {
        this.scrollListener = listener;

        // For the fallback JEditorPane, listen to its scroll bar
        if (!useWebView && scrollPane != null) {
            scrollPane.getVerticalScrollBar().addAdjustmentListener(e -> {
                if (scrollListener == null) return;
                JScrollBar vBar = scrollPane.getVerticalScrollBar();
                int max = vBar.getMaximum() - vBar.getVisibleAmount();
                if (max > 0) {
                    scrollListener.accept((double) vBar.getValue() / max);
                }
            });
        }
    }

    /**
     * Sets a supplier that provides the current editor scroll ratio (0.0-1.0).
     * Used to restore the preview scroll position after content reloads.
     */
    public void setScrollRatioSupplier(java.util.function.DoubleSupplier supplier) {
        this.scrollRatioSupplier = supplier;
    }

    /**
     * Searches for and highlights text in the preview WebView using window.find().
     * Scrolls the found text into view.
     *
     * @param text the plain text to search for
     * @return true if found
     */
    public boolean findInPreview(String text) {
        if (!useWebView || webEngine == null) return false;
        // Escape single quotes for JavaScript string
        String escaped = text.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "\\n");
        javafx.application.Platform.runLater(() -> {
            webEngine.executeScript("window.getSelection().removeAllRanges();");
            webEngine.executeScript("window.find('" + escaped + "', false, false, true);");
        });
        return true;
    }

    /**
     * Gets the currently selected text from the preview WebView.
     *
     * @return the selected text, or null if nothing is selected or WebView unavailable
     */
    public String getSelectedText() {
        if (!useWebView || webEngine == null) return null;
        try {
            Object result = webEngine.executeScript("window.getSelection().toString()");
            if (result instanceof String s && !s.isEmpty()) return s;
        } catch (Exception e) {
            // Silently fail
        }
        return null;
    }

    /** Returns true if keyboard focus is currently inside the preview component. */
    public boolean isPreviewFocusOwner() {
        Component owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        return owner != null && SwingUtilities.isDescendingFrom(owner, this);
    }

    /**
     * Copies the current preview selection to the system clipboard as rich text
     * (text/html plus plain text).
     *
     * @return true if a selection existed and was copied
     */
    public boolean copySelectionToClipboard() {
        if (!useWebView || webEngine == null) {
            if (editorPane != null && editorPane.getSelectedText() != null) {
                editorPane.copy();
                return true;
            }
            return false;
        }
        java.util.concurrent.CompletableFuture<Object> future = new java.util.concurrent.CompletableFuture<>();
        javafx.application.Platform.runLater(() -> {
            try {
                future.complete(webEngine.executeScript(com.glowingcat.aichat.RichTextSelection.SELECTION_SCRIPT));
            } catch (Exception ex) {
                future.complete(null);
            }
        });
        try {
            com.glowingcat.aichat.RichTextSelection sel = com.glowingcat.aichat.RichTextSelection
                    .fromScriptResult(future.get(2, java.util.concurrent.TimeUnit.SECONDS));
            if (sel == null) return false;
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(sel, null);
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    /**
     * Sets a callback for "Find in Source" requests from the preview context menu.
     */
    public void setFindInSourceCallback(java.util.function.Consumer<String> callback) {
        this.findInSourceCallback = callback;
    }

    private java.util.function.Consumer<String> findInSourceCallback;

    /**
     * Sets a callback for internal anchor link navigation from the preview.
     */
    public void setAnchorNavigationCallback(java.util.function.Consumer<String> callback) {
        this.anchorNavigationCallback = callback;
    }

    private java.util.function.Consumer<String> anchorNavigationCallback;

    /**
     * Sets a callback for GitHub-style relative Markdown file links (e.g.
     * {@code other.md} or {@code docs/other.md#section}). The callback receives
     * the raw href (path with optional #fragment).
     */
    public void setMdLinkNavigationCallback(java.util.function.Consumer<String> callback) {
        this.mdLinkNavigationCallback = callback;
    }

    private java.util.function.Consumer<String> mdLinkNavigationCallback;

    /**
     * Bridge object exposed to JavaScript as window.java for scroll event callbacks
     * and external link opening.
     */
    public class ScrollBridge {
        public void onScroll(double ratio) {
            if (scrollListener != null) {
                SwingUtilities.invokeLater(() -> scrollListener.accept(ratio));
            }
        }

        /**
         * Called from JavaScript when the user clicks an external link.
         * Opens the URL in the system browser without navigating the WebView.
         */
        public void openLink(String url) {
            com.glowingcat.aichat.BrowserLauncher.open(url);
        }

        /**
         * Called from JavaScript when the user selects "Find in Source" from the context menu.
         */
        public void findInSource(String text) {
            if (findInSourceCallback != null && text != null && !text.isEmpty()) {
                SwingUtilities.invokeLater(() -> findInSourceCallback.accept(text));
            }
        }

        /**
         * Called from preview_selection.js when the user right-clicks selected text.
         * {@code json} describes the selection (see {@link SelectionRequest}).
         */
        public void showSelectionMenu(String json) {
            if (json == null || json.isEmpty()) return;
            SelectionRequest request;
            try {
                request = new com.google.gson.Gson().fromJson(json, SelectionRequest.class);
            } catch (RuntimeException ex) {
                return;
            }
            if (request != null) {
                SwingUtilities.invokeLater(() -> showSelectionPopup(request));
            }
        }

        /**
         * Called from lightbox.js when the user clicks Download. {@code kind} is {@code "url"}
         * (data is the image's URL) or {@code "svg"} (data is a Mermaid diagram's SVG markup).
         */
        public void saveImage(String kind, String data, String suggestedName) {
            com.glowingcat.aichat.LightboxSaver.save(PreviewPanel.this, kind, data, suggestedName);
        }

        /**
         * Called from JavaScript when the user clicks an internal anchor link.
         */
        public void navigateToAnchor(String anchor) {
            if (anchorNavigationCallback != null && anchor != null && !anchor.isEmpty()) {
                SwingUtilities.invokeLater(() -> anchorNavigationCallback.accept(anchor));
            }
        }

        /**
         * Called from JavaScript when the user clicks a relative Markdown file
         * link (GitHub-style, e.g. {@code other.md} or {@code other.md#section}).
         */
        public void openMarkdownLink(String href) {
            if (mdLinkNavigationCallback != null && href != null && !href.isEmpty()) {
                SwingUtilities.invokeLater(() -> mdLinkNavigationCallback.accept(href));
            }
        }
    }

    /**
     * Adds class="url-link" to anchor tags where the link text matches the href URL.
     * This allows @media print CSS to skip appending the URL after such links,
     * since the URL is already visible as the link text.
     */
    static String markUrlLinks(String html) {
        // Match <a href="URL">TEXT</a> and add class if TEXT equals URL
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile(
                "<a\\s+href=\"([^\"]+)\">(.*?)</a>");
        java.util.regex.Matcher matcher = pattern.matcher(html);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            String href = matcher.group(1);
            String text = matcher.group(2);
            if (text.equals(href)) {
                matcher.appendReplacement(sb,
                        java.util.regex.Matcher.quoteReplacement(
                                "<a class=\"url-link\" href=\"" + href + "\">" + text + "</a>"));
            } else {
                matcher.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(matcher.group()));
            }
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    /**
     * Converts grid/Pandoc-style tables to GFM pipe tables for rendering.
     * Handles:
     * - Row separators: +------+------+ (removed)
     * - Header separators: +:=====+======:+ (converted to |:-----|------:|)
     * - Data rows: | cell | cell | (kept as-is)
     */
    private static String convertGridTables(String markdown) {
        String[] lines = markdown.split("\n", -1);
        StringBuilder result = new StringBuilder();
        boolean inTable = false;

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();

            // Detect grid table lines starting with + and containing - or =
            if (line.matches("^\\+[-=:+]+\\+$")) {
                if (!inTable) {
                    inTable = true;
                }
                // Check if this is a header separator (contains = signs)
                if (line.contains("=")) {
                    // Convert +=====+ to |-----|
                    String converted = line.replace('+', '|');
                    // Replace = with - but preserve : for alignment
                    converted = converted.replace('=', '-');
                    result.append(converted).append('\n');
                }
                // Row separators with just - are dropped (not needed in GFM)
                continue;
            }

            // If we were in a table and hit a non-table line, end table mode
            if (inTable && !line.startsWith("|") && !line.matches("^\\+[-=:+]+\\+$")) {
                inTable = false;
            }

            result.append(lines[i]).append('\n');
        }

        // Remove trailing newline if original didn't have one
        if (result.length() > 0 && !markdown.endsWith("\n")) {
            result.setLength(result.length() - 1);
        }

        return result.toString();
    }

    /** Selection details sent by preview_selection.js (deserialized from JSON). */
    private static final class SelectionRequest {
        String text;
        String html;
        String markdownHtml;
        List<String> tokens;
        double x;
        double y;
    }

    /**
     * Shows the Copy Markdown / Copy HTML / Find in Source menu for a preview selection
     * at the click position. Runs on the EDT.
     */
    private void showSelectionPopup(SelectionRequest request) {
        if (jfxPanel == null || !jfxPanel.isShowing()) return;
        String text = request.text == null ? "" : request.text.trim();

        JMenuItem copyMarkdown = new JMenuItem(Messages.get("context.copyMarkdown"));
        copyMarkdown.addActionListener(e -> copyToClipboard(
                PreviewSelectionConverter.toMarkdown(request.markdownHtml, request.tokens)));

        JMenuItem copyHtml = new JMenuItem(Messages.get("context.copyHtml"));
        copyHtml.addActionListener(e -> copyToClipboard(request.html));

        JMenuItem findInSource = new JMenuItem(Messages.get("context.findInSource"));
        findInSource.setEnabled(findInSourceCallback != null && !text.isEmpty());
        findInSource.addActionListener(e -> findInSourceCallback.accept(text));

        JPopupMenu menu = new JPopupMenu();
        // Heavyweight so the menu reliably paints above the embedded JavaFX content
        menu.setLightWeightPopupEnabled(false);
        menu.add(copyMarkdown);
        menu.add(copyHtml);
        menu.addSeparator();
        menu.add(findInSource);
        menu.show(jfxPanel, (int) Math.round(request.x), (int) Math.round(request.y));
    }

    private static void copyToClipboard(String content) {
        if (content == null || content.isEmpty()) return;
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new java.awt.datatransfer.StringSelection(content), null);
        } catch (IllegalStateException ex) {
            // Clipboard temporarily unavailable — ignore
        }
    }

    private static final String BASE_CSS = loadTextResource("/base.css");
    private static final java.util.regex.Pattern CSS_COLOR = java.util.regex.Pattern.compile("#[0-9a-fA-F]{3,8}");

    /**
     * The text of {@code base.css} with the font and selection settings filled in. Font names
     * lose any character that could end the CSS string or the style element.
     */
    static String baseCss(String fontFamily, int fontSize, String codeFontFamily, int codeFontSize,
                          String selectionColor) {
        String selection = selectionColor != null && CSS_COLOR.matcher(selectionColor).matches()
                ? selectionColor : "#B482FF";
        return BASE_CSS
                .replace("${fontFamily}", cssFontName(fontFamily))
                .replace("${fontSize}", String.valueOf(fontSize))
                .replace("${codeFontFamily}", cssFontName(codeFontFamily))
                .replace("${codeFontSize}", String.valueOf(codeFontSize))
                .replace("${selectionColor}", selection);
    }

    private static String cssFontName(String name) {
        return name == null ? "" : name.replaceAll("[\\\\'\"<>\\r\\n;{}]", "");
    }

    private static String loadPreviewCss(boolean dark) {
        return loadTextResource(dark ? "/preview_dark.css" : "/preview.css");
    }

    /** Script handling right-click on selected preview text (see preview_selection.js). */
    private static final String SELECTION_SCRIPT = loadTextResource("/preview_selection.js");
    /** Directory of the document being rendered; read by FigureNodeRenderer for image sizes. */
    private volatile File renderBaseDir;

    private static final String CAPTIONS_SCRIPT = loadTextResource("/preview_captions.js");

    private static String loadTextResource(String path) {
        try (var is = PreviewPanel.class.getResourceAsStream(path)) {
            if (is != null) {
                return new String(is.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            // Fall through
        }
        return "";
    }
}
