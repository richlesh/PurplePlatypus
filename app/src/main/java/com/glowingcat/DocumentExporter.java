/*
 * (c) 2026 Glowing Cat Software
 */

/**
 * DocumentExporter.java
 *
 * Converts a Markdown document to the export formats (HTML, PDF, Word, RTF,
 * plain text, TextBundle, TextPack). Has no dependency on the editor window,
 * so both the File > Export menu commands and the command-line exporter
 * ({@link ExportCli}) use it.
 */
package com.glowingcat;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * Export conversions shared by the GUI and the command line.
 */
final class DocumentExporter {

    private DocumentExporter() {}

    /** Output formats, chosen from the output file's extension. */
    enum Format {
        HTML("html", "htm"), PDF("pdf"), DOCX("docx"), RTF("rtf"), TEXT("txt", "text"),
        TEXTBUNDLE("textbundle"), TEXTPACK("textpack");

        final List<String> extensions;

        Format(String... extensions) {
            this.extensions = List.of(extensions);
        }

        /** The format for a file name's extension, or null if the extension isn't an export format. */
        static Format forFileName(String name) {
            int dot = name.lastIndexOf('.');
            if (dot < 0) return null;
            String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
            for (Format f : values()) {
                if (f.extensions.contains(ext)) return f;
            }
            return null;
        }
    }

    /** Folder that relative links in {@code sourceFile} resolve against, or null for an unsaved document. */
    static File baseDir(File sourceFile) {
        return sourceFile != null ? sourceFile.getAbsoluteFile().getParentFile() : null;
    }

    // --- Whole-document exports ---

    /** A finished HTML export: the page, and whether Math/Mermaid conversion (if requested) worked. */
    record HtmlResult(String html, boolean converted) {}

    /** Downloader used by HTML export, with emoji cached in the settings folder. */
    static HtmlExportProcessor.Fetcher defaultFetcher() {
        return HtmlExportProcessor.httpFetcher(
                com.glowingcat.aichat.ConfigPaths.dir("purpleplatypus", ".purpleplatypus").resolve("emoji-cache"));
    }

    /**
     * Builds an HTML export. Downloads images and emoji and may render in a hidden JavaFX
     * window, so call it off the Swing event thread and off the JavaFX thread.
     *
     * @param sourceFile the Markdown file, used to resolve relative paths; may be null
     * @param prefs      fonts and light/dark theme; may be null for defaults
     */
    static HtmlResult exportHtml(String markdown, File sourceFile, HtmlExportProcessor.Options options,
                                 Preferences prefs, HtmlExportProcessor.Fetcher downloader) {
        File baseDir = baseDir(sourceFile);
        // Each web image is downloaded once: to measure it (so small ones aren't figures),
        // then again from memory if it is embedded.
        java.util.Map<String, java.util.Optional<byte[]>> downloads = new java.util.concurrent.ConcurrentHashMap<>();
        HtmlExportProcessor.Fetcher once = url -> downloads
                .computeIfAbsent(url, u -> java.util.Optional.ofNullable(downloader.fetch(u))).orElse(null);
        HtmlExportProcessor.Fetcher fetcher = once;
        String body = ImageCaptions.withWebImages(once::fetch, () -> renderHtmlBody(markdown, baseDir));
        boolean hasMath = markdown.contains("$") || markdown.contains("\\(") || markdown.contains("\\[");
        boolean wantsConversion = (options.mathMl() && hasMath)
                || (options.mermaidSvg() && body.contains("language-mermaid"));

        body = HtmlExportProcessor.embedImages(body, baseDir, options.embedImages(), options.embedSvg(), fetcher);
        body = HtmlExportProcessor.embedEmoji(body, fetcher);
        if (options.embedStyles()) body = embedImportedStylesheets(body, baseDir);
        if (options.convertLinks()) body = convertMdLinksToHtml(body);
        boolean converted = true;
        if (wantsConversion) {
            boolean dark = prefs != null && prefs.isDarkMode();
            String c = HtmlExportProcessor.convertInWebView(body, options.mathMl(), options.mermaidSvg(), dark);
            if (c != null) {
                body = c;
            } else {
                converted = false;
            }
        }
        if (prefs != null && prefs.isBuiltinStyleOmitted()) {
            // Without PurplePlatypus's styles, also drop the default sizing style on embedded SVGs
            body = body.replace(" style=\"" + HtmlExportProcessor.DEFAULT_SVG_STYLE + "\"", "");
        }
        String page = PreviewPanel.getStyledHtml(body, sourceFile, prefs, true, markdown,
                options.mathMl() && converted, options.selfContained() && converted);
        return new HtmlResult(page, converted);
    }

    /**
     * Writes a TextBundle folder: {@code info.json}, {@code text.md}, and local images copied
     * into {@code assets/} (keeping their subfolders) with the image links rewritten to match.
     */
    static void exportTextBundle(String markdown, File sourceFile, Path bundleDir) throws IOException {
        Files.createDirectories(bundleDir);
        String info = "{\n  \"version\": 2,\n  \"type\": \"net.daringfireball.markdown\",\n"
                + "  \"transient\": false,\n  \"creatorIdentifier\": \"com.glowingcat.purpleplatypus\"\n}";
        Files.writeString(bundleDir.resolve("info.json"), info, StandardCharsets.UTF_8);

        File baseDir = baseDir(sourceFile);
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("(!\\[[^\\]]*\\]\\()([^)]+)(\\))")
                .matcher(markdown);
        StringBuilder mdSb = new StringBuilder();
        Path assetsDir = bundleDir.resolve("assets");
        while (matcher.find()) {
            String imgPath = matcher.group(2).replace("%20", " ");
            String replacement = matcher.group(0);
            if (!imgPath.startsWith("http://") && !imgPath.startsWith("https://") && baseDir != null) {
                File srcFile = new File(baseDir, imgPath);
                // Also check assets/ if the source is itself a TextBundle
                if (!srcFile.exists() && baseDir.getName().toLowerCase().endsWith(".textbundle")) {
                    File inAssets = new File(baseDir, "assets/" + imgPath);
                    if (inAssets.exists()) srcFile = inAssets;
                }
                if (srcFile.exists()) {
                    // Strip a leading "assets/" to avoid assets/assets/ nesting
                    String relPath = imgPath.startsWith("assets/") ? imgPath.substring("assets/".length()) : imgPath;
                    Path relativePath = Path.of(relPath);
                    Path destPath = assetsDir.resolve(relativePath);
                    Files.createDirectories(destPath.getParent());
                    Files.copy(srcFile.toPath(), destPath, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    String newUrl = "assets/" + relativePath.toString().replace('\\', '/').replace(" ", "%20");
                    replacement = matcher.group(1) + newUrl + matcher.group(3);
                }
            }
            matcher.appendReplacement(mdSb, java.util.regex.Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(mdSb);
        Files.writeString(bundleDir.resolve("text.md"), mdSb.toString(), StandardCharsets.UTF_8);
    }

    /** Writes a TextPack: a TextBundle zipped into a single file. */
    static void exportTextPack(String markdown, File sourceFile, Path packFile) throws IOException {
        Path tempDir = Files.createTempDirectory("textpack_export_");
        try {
            exportTextBundle(markdown, sourceFile, tempDir);
            zipDirectory(tempDir, packFile);
        } finally {
            deleteRecursive(tempDir);
        }
    }

    /**
     * Writes a Word document. Mermaid diagrams and SVG images are rendered in a hidden JavaFX
     * window, so call it off the Swing event thread and off the JavaFX thread.
     */
    static void exportDocx(String markdown, File sourceFile, File target) throws Exception {
        java.util.List<org.commonmark.Extension> extensions = java.util.Arrays.asList(
                org.commonmark.ext.gfm.tables.TablesExtension.create(),
                org.commonmark.ext.gfm.strikethrough.StrikethroughExtension.create(),
                org.commonmark.ext.task.list.items.TaskListItemsExtension.create(),
                org.commonmark.ext.autolink.AutolinkExtension.create(),
                org.commonmark.ext.footnotes.FootnotesExtension.create(),
                org.commonmark.ext.heading.anchor.HeadingAnchorExtension.create(),
                org.commonmark.ext.image.attributes.ImageAttributesExtension.create(),
                org.commonmark.ext.ins.InsExtension.create(),
                org.commonmark.ext.front.matter.YamlFrontMatterExtension.create());
        org.commonmark.parser.Parser parser = org.commonmark.parser.Parser.builder().extensions(extensions).build();
        DocxExporter exporter = new DocxExporter(sourceFile);
        // Protect $$...$$ blocks (including multi-line ones) from the Markdown parser,
        // then apply the same GFM extras as the preview (emoji shortcodes, ~sub~, ^sup^).
        String prepared = com.glowingcat.aichat.MarkdownExtras.preprocessMarkdown(
                exporter.protectDisplayMath(markdown));
        exporter.export(parser.parse(prepared), target);
    }

    /**
     * Prints the rendered document to a PDF file using JavaFX printing, the way the
     * File > Export > PDF command prints the preview. The page is loaded in a hidden
     * WebView and printed once math and Mermaid diagrams have finished rendering.
     * <p>
     * JavaFX can only print through a printer, so this fails if the system has none.
     * Call it off the Swing event thread and off the JavaFX thread.
     *
     * @throws IOException if JavaFX or a printer is unavailable, or no file was written
     */
    static void exportPdf(String markdown, File sourceFile, Preferences prefs, File target) throws IOException {
        String page = PreviewPanel.getStyledHtml(renderHtmlBody(markdown, baseDir(sourceFile)),
                sourceFile, prefs, false, markdown);
        try {
            try {
                javafx.application.Platform.startup(() -> {});
            } catch (IllegalStateException e) {
                // Already running
            }
            javafx.application.Platform.setImplicitExit(false);
        } catch (Throwable t) {
            throw new IOException("JavaFX is not available (" + t.getMessage() + ")");
        }

        final String[] error = {null};
        final javafx.stage.Stage[] stageRef = {null};
        final javafx.animation.Timeline[] pollRef = {null};
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        final long deadline = System.currentTimeMillis() + 60_000;
        final String readyCheck = "(function(){"
                + "if(window.__ppMath===undefined){window.__ppMath=false;"
                + "if(window.MathJax&&MathJax.startup&&MathJax.startup.promise){"
                + "MathJax.startup.promise.then(function(){window.__ppMath=true;},function(){window.__ppMath=true;});}"
                + "else{window.__ppMath=true;}}"
                + "var diagramsDone=document.querySelectorAll('pre code.language-mermaid').length===0"
                + "&&Array.prototype.every.call(document.querySelectorAll('.mermaid'),function(e){return !!e.querySelector('svg');});"
                + "return window.__ppMath&&diagramsDone;})()";

        javafx.application.Platform.runLater(() -> {
            try {
                javafx.scene.web.WebView webView = new javafx.scene.web.WebView();
                javafx.scene.web.WebEngine engine = webView.getEngine();
                javafx.stage.Stage stage = new javafx.stage.Stage(javafx.stage.StageStyle.TRANSPARENT);
                stageRef[0] = stage;
                stage.setX(-20000);
                stage.setY(-20000);
                // The window is off-screen; ignoring the mouse keeps a pointer event that
                // arrives while it closes from reaching the WebView (which throws on GTK).
                javafx.scene.layout.StackPane root = new javafx.scene.layout.StackPane(webView);
                root.setMouseTransparent(true);
                stage.setScene(new javafx.scene.Scene(root, 900, 1200));
                stage.show();

                Runnable print = () -> {
                    try {
                        javafx.print.PrinterJob job = javafx.print.PrinterJob.createPrinterJob();
                        if (job == null) {
                            error[0] = "no printer is available; PDF export prints to a file through the "
                                    + "system's print service, which needs at least one printer installed";
                        } else {
                            job.getJobSettings().setJobName(target.getName());
                            job.getJobSettings().setOutputFile(target.getAbsolutePath());
                            engine.print(job);
                            if (!job.endJob()) error[0] = "printing failed";
                        }
                    } catch (Exception ex) {
                        error[0] = "printing failed: " + ex.getMessage();
                    }
                    latch.countDown();
                };

                engine.getLoadWorker().stateProperty().addListener((obs, oldState, newState) -> {
                    if (newState == javafx.concurrent.Worker.State.SUCCEEDED) {
                        javafx.animation.Timeline poll = new javafx.animation.Timeline();
                        pollRef[0] = poll;
                        poll.getKeyFrames().add(new javafx.animation.KeyFrame(javafx.util.Duration.millis(250), ev -> {
                            boolean ready;
                            try {
                                ready = Boolean.TRUE.equals(engine.executeScript(readyCheck));
                            } catch (Exception ex) {
                                ready = true;
                            }
                            if (ready || System.currentTimeMillis() > deadline) {
                                poll.stop();
                                // Let the last layout pass finish before printing
                                javafx.animation.PauseTransition settle =
                                        new javafx.animation.PauseTransition(javafx.util.Duration.millis(500));
                                settle.setOnFinished(e2 -> print.run());
                                settle.play();
                            }
                        }));
                        poll.setCycleCount(javafx.animation.Animation.INDEFINITE);
                        poll.play();
                    } else if (newState == javafx.concurrent.Worker.State.FAILED) {
                        error[0] = "the page could not be loaded";
                        latch.countDown();
                    }
                });
                engine.loadContent(page);
            } catch (Exception e) {
                error[0] = e.getMessage();
                latch.countDown();
            }
        });

        try {
            if (!latch.await(120, java.util.concurrent.TimeUnit.SECONDS)) error[0] = "timed out";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            error[0] = "interrupted";
        } finally {
            javafx.application.Platform.runLater(() -> {
                if (pollRef[0] != null) pollRef[0].stop();
                if (stageRef[0] != null) stageRef[0].close();
            });
        }
        if (error[0] != null) throw new IOException("PDF export failed: " + error[0]);
        if (!target.isFile()) throw new IOException("PDF export failed: the print service wrote no file");
    }

    // --- HTML ---

    /**
     * Converts an arbitrary markdown string to an HTML fragment using the same
     * CommonMark extension pipeline and post-processing as the preview/export.
     * Returns the HTML body only (no styling wrapper).
     */
    static String renderHtmlBody(String markdown, File baseDir) {
        // Encode spaces in image/link URLs (same as PreviewPanel)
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

        org.commonmark.Extension tablesExt = org.commonmark.ext.gfm.tables.TablesExtension.create();
        org.commonmark.Extension strikethroughExt = org.commonmark.ext.gfm.strikethrough.StrikethroughExtension.create();
        org.commonmark.Extension taskListExt = org.commonmark.ext.task.list.items.TaskListItemsExtension.create();
        org.commonmark.Extension autolinkExt = org.commonmark.ext.autolink.AutolinkExtension.create();
        org.commonmark.Extension footnotesExt = org.commonmark.ext.footnotes.FootnotesExtension.create();
        org.commonmark.Extension headingAnchorExt = org.commonmark.ext.heading.anchor.HeadingAnchorExtension.create();
        org.commonmark.Extension imageAttrExt = org.commonmark.ext.image.attributes.ImageAttributesExtension.create();
        org.commonmark.Extension insExt = org.commonmark.ext.ins.InsExtension.create();
        org.commonmark.Extension yamlExt = org.commonmark.ext.front.matter.YamlFrontMatterExtension.create();
        java.util.List<org.commonmark.Extension> extensions = java.util.Arrays.asList(
                tablesExt, strikethroughExt, taskListExt, autolinkExt, footnotesExt,
                headingAnchorExt, imageAttrExt, insExt, yamlExt);
        org.commonmark.parser.Parser parser = org.commonmark.parser.Parser.builder().extensions(extensions).build();
        org.commonmark.renderer.html.HtmlRenderer renderer = org.commonmark.renderer.html.HtmlRenderer.builder()
                .extensions(extensions)
                .nodeRendererFactory(new FigureNodeRenderer.Factory(
                        () -> baseDir))
                .attributeProviderFactory(FigureNodeRenderer.AltAttributeProvider.FACTORY)
                .build();
        // Apply GFM extras (emoji shortcodes, ~sub~ / ^sup^) before parsing.
        markdown = com.glowingcat.aichat.MarkdownExtras.preprocessMarkdown(markdown);
        markdown = com.glowingcat.aichat.MarkdownExtras.protectEscapedDollars(markdown);

        org.commonmark.node.Node document = parser.parse(markdown);
        String html = renderer.render(document);

        // Convert GitHub-style alert blockquotes (> [!NOTE] etc.) into styled callout divs.
        html = com.glowingcat.aichat.MarkdownExtras.postProcessHtml(html);

        // $...$ pairs that follow the Pandoc rule become \(...\) for MathJax; other $ stay text
        html = com.glowingcat.aichat.MarkdownExtras.markInlineMath(html);

        // Mark links where the display text matches the href URL
        html = PreviewPanel.markUrlLinks(html);

        // Replace non-BMP characters (emoji) with Twemoji SVG images
        html = com.glowingcat.aichat.EmojiReplacer.replaceEmoji(html);

        // Resolve relative image paths - keep them relative since the exported
        // HTML will be placed alongside the markdown file. Just decode %20 back
        // to spaces for readable paths, but leave them relative.
        // No resolution needed - paths are already correct relative to the file.

        return html;
    }


    /**
     * Replaces {@code @import} rules inside {@code <style>} blocks with the contents of the
     * imported local stylesheet (resolved relative to the document, and nested imports
     * relative to the importing file). An import with a media list is wrapped in
     * {@code @media}. Remote imports and files that cannot be read are left unchanged.
     */
    static String embedImportedStylesheets(String html, File baseDir) {
        if (baseDir == null) return html;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(<style\\b[^>]*>)(.*?)(</style>)",
                        java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.DOTALL)
                .matcher(html);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String css = inlineCssImports(m.group(2), baseDir, 0);
            m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(m.group(1) + css + m.group(3)));
        }
        m.appendTail(sb);
        return sb.toString();
    }


    private static final java.util.regex.Pattern CSS_IMPORT = java.util.regex.Pattern.compile(
            "@import\\s+(?:url\\(\\s*(['\"]?)([^'\")]+)\\1\\s*\\)|(['\"])([^'\"]+)\\3)\\s*([^;]*);",
            java.util.regex.Pattern.CASE_INSENSITIVE);


    static String inlineCssImports(String css, File baseDir, int depth) {
        if (depth > 5) return css;
        java.util.regex.Matcher m = CSS_IMPORT.matcher(css);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String ref = (m.group(2) != null ? m.group(2) : m.group(4)).trim();
            String media = m.group(5).trim();
            String replacement = m.group();
            if (!ref.matches("(?i)^[a-z][a-z0-9+.-]*:.*") && !ref.startsWith("//")) {
                try {
                    File f = new File(java.net.URLDecoder.decode(ref.replace("+", "%2B"), StandardCharsets.UTF_8));
                    if (!f.isAbsolute()) f = new File(baseDir, f.getPath());
                    if (f.isFile()) {
                        String content = Files.readString(f.toPath(), StandardCharsets.UTF_8);
                        content = inlineCssImports(content, f.getParentFile(), depth + 1);
                        replacement = media.isEmpty() ? content : "@media " + media + " {\n" + content + "\n}";
                    }
                } catch (IOException | IllegalArgumentException ex) {
                    // Leave the @import in place
                }
            }
            m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);
        return sb.toString();
    }


    /**
     * Rewrites relative hyperlinks that point to Markdown files ({@code .md} or
     * {@code .markdown}, optionally followed by a {@code #fragment} or {@code ?query})
     * so they point to {@code .html} instead. Links with a URL scheme (http:, mailto:, ...)
     * and same-page anchors are left unchanged.
     */
    static String convertMdLinksToHtml(String html) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(<a\\b[^>]*?\\bhref=\")([^\"]*)(\")", java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(html);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String href = m.group(2);
            String converted = href;
            if (!href.matches("(?i)^[a-z][a-z0-9+.-]*:.*") && !href.startsWith("//") && !href.startsWith("#")) {
                converted = href.replaceFirst("(?i)\\.(md|markdown)(?=([#?].*)?$)", ".html");
            }
            m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(m.group(1) + converted + m.group(3)));
        }
        m.appendTail(sb);
        return sb.toString();
    }


    // --- RTF and plain text ---

    /**
     * Converts markdown text to RTF format with basic formatting support.
     */
    static String toRtf(String markdown) {
        StringBuilder rtf = new StringBuilder();
        rtf.append("{\\rtf1\\ansi\\deff0\n");
        rtf.append("{\\fonttbl{\\f0\\fswiss Arial;}{\\f1\\fmodern Courier New;}}\n");
        rtf.append("{\\colortbl;\\red0\\green0\\blue0;\\red100\\green100\\blue100;}\n");
        rtf.append("\\f0\\fs28\n");

        String[] lines = markdown.split("\n");
        boolean inCodeBlock = false;

        for (String line : lines) {
            if (line.startsWith("```")) {
                inCodeBlock = !inCodeBlock;
                continue;
            }
            if (inCodeBlock) {
                rtf.append("{\\f1\\fs22 ").append(escapeRtf(line)).append("}\\par\n");
                continue;
            }
            if (line.startsWith("# ")) {
                rtf.append("{\\b\\fs48 ").append(escapeRtf(line.substring(2))).append("}\\par\\par\n");
            } else if (line.startsWith("## ")) {
                rtf.append("{\\b\\fs40 ").append(escapeRtf(line.substring(3))).append("}\\par\\par\n");
            } else if (line.startsWith("### ")) {
                rtf.append("{\\b\\fs32 ").append(escapeRtf(line.substring(4))).append("}\\par\\par\n");
            } else if (line.startsWith("#### ")) {
                rtf.append("{\\b\\fs28 ").append(escapeRtf(line.substring(5))).append("}\\par\\par\n");
            } else if (line.startsWith("##### ")) {
                rtf.append("{\\b\\fs24 ").append(escapeRtf(line.substring(6))).append("}\\par\\par\n");
            } else if (line.startsWith("###### ")) {
                rtf.append("{\\b\\fs22 ").append(escapeRtf(line.substring(7))).append("}\\par\\par\n");
            } else if (line.startsWith("---") && line.trim().matches("-{3,}")) {
                rtf.append("\\pard\\brdrb\\brdrs\\brdrw10\\brsp20\\par\\pard\n");
            } else if (line.startsWith("> ")) {
                rtf.append("{\\li720\\cf2 ").append(formatInlineRtf(line.substring(2))).append("}\\par\n");
            } else if (line.matches("^\\s*[-*+]\\s+.*")) {
                String content = line.replaceFirst("^\\s*[-*+]\\s+", "");
                rtf.append("{\\li360\\fi-360\\bullet\\tab ").append(formatInlineRtf(content)).append("}\\par\n");
            } else if (line.matches("^\\s*\\d+\\.\\s+.*")) {
                String content = line.replaceFirst("^\\s*\\d+\\.\\s+", "");
                String num = line.trim().substring(0, line.trim().indexOf('.'));
                rtf.append("{\\li360\\fi-360 ").append(num).append(".\\tab ").append(formatInlineRtf(content)).append("}\\par\n");
            } else if (line.trim().isEmpty()) {
                rtf.append("\\par\n");
            } else {
                rtf.append(formatInlineRtf(line)).append("\\par\n");
            }
        }
        rtf.append("}");
        return rtf.toString();
    }


    private static String formatInlineRtf(String text) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < text.length()) {
            // Bold: **...**
            if (i + 1 < text.length() && text.charAt(i) == '*' && text.charAt(i + 1) == '*') {
                int end = text.indexOf("**", i + 2);
                if (end > i) {
                    sb.append("{\\b ").append(escapeRtf(text.substring(i + 2, end))).append("}");
                    i = end + 2;
                    continue;
                }
            }
            // Italic: *...*
            if (text.charAt(i) == '*') {
                int end = text.indexOf('*', i + 1);
                if (end > i && !(i + 1 < text.length() && text.charAt(i + 1) == '*')) {
                    sb.append("{\\i ").append(escapeRtf(text.substring(i + 1, end))).append("}");
                    i = end + 1;
                    continue;
                }
            }
            // Inline code: `...`
            if (text.charAt(i) == '`') {
                int end = text.indexOf('`', i + 1);
                if (end > i) {
                    sb.append("{\\f1 ").append(escapeRtf(text.substring(i + 1, end))).append("}");
                    i = end + 1;
                    continue;
                }
            }
            // Strikethrough: ~~...~~
            if (i + 1 < text.length() && text.charAt(i) == '~' && text.charAt(i + 1) == '~') {
                int end = text.indexOf("~~", i + 2);
                if (end > i) {
                    sb.append("{\\strike ").append(escapeRtf(text.substring(i + 2, end))).append("}");
                    i = end + 2;
                    continue;
                }
            }
            // Link: [text](url) - just output the text
            if (text.charAt(i) == '[') {
                int bc = text.indexOf(']', i + 1);
                if (bc > i && bc + 1 < text.length() && text.charAt(bc + 1) == '(') {
                    int pc = text.indexOf(')', bc + 2);
                    if (pc > bc) {
                        sb.append("{\\ul ").append(escapeRtf(text.substring(i + 1, bc))).append("}");
                        i = pc + 1;
                        continue;
                    }
                }
            }
            sb.append(escapeRtf(String.valueOf(text.charAt(i))));
            i++;
        }
        return sb.toString();
    }


    private static String escapeRtf(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') sb.append("\\\\");
            else if (c == '{') sb.append("\\{");
            else if (c == '}') sb.append("\\}");
            else if (c > 127) sb.append("\\u").append((int) c).append("?");
            else sb.append(c);
        }
        return sb.toString();
    }


    /**
     * Converts markdown text to plain text by stripping formatting markers.
     */
    static String toPlainText(String markdown) {
        String text = markdown;
        // Remove heading markers
        text = text.replaceAll("(?m)^#{1,6}\\s+", "");
        // Remove bold/italic markers
        text = text.replaceAll("\\*\\*\\*(.+?)\\*\\*\\*", "$1");
        text = text.replaceAll("\\*\\*(.+?)\\*\\*", "$1");
        text = text.replaceAll("\\*(.+?)\\*", "$1");
        text = text.replaceAll("__(.+?)__", "$1");
        text = text.replaceAll("_(.+?)_", "$1");
        // Remove strikethrough
        text = text.replaceAll("~~(.+?)~~", "$1");
        // Remove inline code backticks
        text = text.replaceAll("`([^`]+)`", "$1");
        // Remove links: [text](url) -> text
        text = text.replaceAll("\\[([^\\]]+)\\]\\([^)]+\\)", "$1");
        // Remove images: ![alt](url) -> alt
        text = text.replaceAll("!\\[([^\\]]*?)\\]\\([^)]+\\)", "$1");
        // Remove fenced code block markers
        text = text.replaceAll("(?m)^```.*$", "");
        // Remove horizontal rules
        text = text.replaceAll("(?m)^(---+|\\*\\*\\*+|___+)\\s*$", "");
        // Remove HTML tags
        text = text.replaceAll("<[^>]+>", "");
        // Remove task list markers
        text = text.replaceAll("(?m)^(\\s*)- \\[[xX ]\\] ", "$1");
        // Remove unordered list markers
        text = text.replaceAll("(?m)^(\\s*)[-*+] ", "$1");
        // Remove blockquote markers
        text = text.replaceAll("(?m)^>\\s?", "");
        return text;
    }


    // --- Zip helpers ---

    /**
     * Zips a directory's contents into a ZIP file (for TextPack export).
     *
     * @param sourceDir the directory to zip
     * @param zipFile   the output ZIP file path
     * @throws IOException if an I/O error occurs
     */
    static void zipDirectory(java.nio.file.Path sourceDir, java.nio.file.Path zipFile) throws IOException {
        try (java.util.zip.ZipOutputStream zos = new java.util.zip.ZipOutputStream(
                Files.newOutputStream(zipFile))) {
            Files.walk(sourceDir)
                    .filter(path -> !path.equals(sourceDir))
                    .forEach(path -> {
                        try {
                            String entryName = sourceDir.relativize(path).toString();
                            if (Files.isDirectory(path)) {
                                zos.putNextEntry(new java.util.zip.ZipEntry(entryName + "/"));
                                zos.closeEntry();
                            } else {
                                zos.putNextEntry(new java.util.zip.ZipEntry(entryName));
                                Files.copy(path, zos);
                                zos.closeEntry();
                            }
                        } catch (IOException e) {
                            throw new java.io.UncheckedIOException(e);
                        }
                    });
        } catch (java.io.UncheckedIOException e) {
            throw e.getCause();
        }
    }


    /**
     * Recursively deletes a directory and all its contents.
     *
     * @param dir the directory to delete
     * @throws IOException if an I/O error occurs
     */
    static void deleteRecursive(java.nio.file.Path dir) throws IOException {
        Files.walk(dir)
                .sorted(java.util.Comparator.reverseOrder())
                .forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        // Best effort cleanup
                    }
                });
    }

}
